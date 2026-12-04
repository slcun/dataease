package io.dataease.xpack.server;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.spreadsheet.SpreadsheetApi;
import io.dataease.api.spreadsheet.dto.SpreadsheetCreator;
import io.dataease.api.spreadsheet.dto.SpreadsheetEditor;
import io.dataease.api.spreadsheet.dto.SpreadsheetOuterParamsDTO;
import io.dataease.api.spreadsheet.vo.SpreadsheetTreeVO;
import io.dataease.api.spreadsheet.vo.SpreadsheetVO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.model.BusiNodeRequest;
import io.dataease.model.ResourceDeleteRequest;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.utils.IDUtils;
import io.dataease.utils.ServletUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@RestController
@RequestMapping("/spreadsheet")
@Transactional(readOnly = true)
public class InternalSpreadsheetServer implements SpreadsheetApi {
    private static final String META = """
            id,pid,name,node_type,revision,created_by,created_at,updated_by,updated_at,remark,published_revision,
            case when published_revision is null then 0 when published_revision = revision and coalesce(params_dirty, false) = false then 1 else 2 end as status
            """;
    private static final int MAX_WORKBOOK_CHARS = 8_000_000;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final InternalPermissionManage permissions;

    public InternalSpreadsheetServer(JdbcTemplate jdbc, ObjectMapper mapper, InternalPermissionManage permissions) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.permissions = permissions;
    }

    @Override
    @Transactional
    public SpreadsheetVO createFolder(SpreadsheetCreator request) {
        return createNode(request.getPid(), request.getName(), "folder", null);
    }

    @Override
    @Transactional
    public SpreadsheetVO create(SpreadsheetEditor request) {
        String data = workbook(request.getSheetData() == null ? "{}" : request.getSheetData());
        return createNode(request.getPid(), request.getName(), "sheet", data);
    }

    private SpreadsheetVO createNode(Long parent, String name, String kind, String data) {
        long actor = actor();
        lock();
        long pid = destination(parent);
        String label = label(name);
        requireAvailableName(pid, label, null);
        long id = IDUtils.snowID();
        long now = System.currentTimeMillis();
        jdbc.update("insert into cx_spreadsheet(id,pid,name,node_type,revision,created_by,created_at,updated_by,updated_at,draft_data)"
                + " values (?,?,?,?,1,?,?,?,?,?)", id, pid, label, kind, actor, now, actor, now, data);
        return vo(node(id), data);
    }

    @Override
    @Transactional
    public SpreadsheetVO update(SpreadsheetEditor request) {
        long actor = actor();
        lock();
        Node node = managed(request.getId());
        requireSheet(node);
        if (request.getVersion() != null && request.getVersion() != node.version()) throw conflict();
        String data = workbook(request.getSheetData());
        String label = request.getName() == null ? node.name() : label(request.getName());
        requireAvailableName(node.parent(), label, node.id());
        String remark = request.getRemark() == null ? node.remark() : request.getRemark();
        if (remark != null && remark.length() > 1000) throw invalid();
        jdbc.update("update cx_spreadsheet set name=?, draft_data=?, remark=?, revision=revision+1, "
                        + "updated_by=?, updated_at=? where id=?",
                label, data, remark, actor, System.currentTimeMillis(), node.id());
        return vo(node(node.id()), data);
    }

    @Override
    public SpreadsheetVO get(Long id) {
        Node target = published(id);
        SpreadsheetVO result = vo(target, read(id, "published_data"));
        result.setRemark(null);
        return result;
    }

    @Override
    public SpreadsheetVO findById(SpreadsheetEditor request) {
        Long id = request.getId();
        if (id != null && id > 0 && allowed(id, AuthEnum.MANAGE)) {
            Node target = node(id);
            requireSheet(target);
            if (target.status() == 0) return vo(target, read(id, "draft_data"));
        }
        return get(id);
    }

    @Override
    public SpreadsheetVO findEditById(SpreadsheetEditor request) {
        Node target = managed(request.getId());
        requireSheet(target);
        return vo(target, read(target.id(), "draft_data"));
    }

    @Override
    public List<SpreadsheetTreeVO> tree(BusiNodeRequest request) {
        Long actor = actor();
        boolean administrator = permissions.isDatasetAdministrator(actor) || actor == 1L;
        Map<Long, List<Node>> byParent = new HashMap<>();
        jdbc.query("select " + META + " from cx_spreadsheet where id <> 0 order by name,id", this::map)
                .forEach(node -> byParent.computeIfAbsent(node.parent(), ignored -> new ArrayList<>()).add(node));
        var root = new WeightedTree(administrator ? 9 : 0);
        root.setId(0L);
        root.setName("root");
        root.setNodeType("folder");
        root.setLeaf(false);
        root.setLevel(0);
        Integer weight = request == null ? null : request.getWeight();
        boolean foldersOnly = request != null && Boolean.FALSE.equals(request.getLeaf());
        root.setChildren(children(0L, byParent, administrator, foldersOnly, weight, 1));
        return List.of(root);
    }

    private List<SpreadsheetTreeVO> children(long parent, Map<Long, List<Node>> tree, boolean admin,
                                             boolean foldersOnly, Integer minimum, int depth) {
        if (depth > 64) return List.of();
        List<SpreadsheetTreeVO> result = new ArrayList<>();
        for (Node node : tree.getOrDefault(parent, List.of())) {
            boolean folder = node.folder();
            if (foldersOnly && !folder) continue;
            boolean manage = admin || allowed(node.id(), AuthEnum.MANAGE);
            boolean read = manage || ((node.folder() || node.status() != 0) && allowed(node.id(), AuthEnum.READ));
            var children = folder ? children(node.id(), tree, admin, foldersOnly, minimum, depth + 1)
                    : List.<SpreadsheetTreeVO>of();
            int weight = manage ? 9 : read ? 1 : 0;
            // 已发布表格可在普通目录中置灰。草稿和按权限筛选的目录仍按访问权限过滤。
            boolean visible = read || (!folder && node.status() != 0);
            if ((!visible || (minimum != null && weight < minimum)) && children.isEmpty()) continue;
            var item = new WeightedTree(weight);
            item.setId(node.id());
            item.setPid(node.parent());
            item.setName(node.name());
            item.setLeaf(!folder);
            item.setNodeType(node.kind());
            item.setLevel(depth);
            item.setStatus(node.status());
            item.setCreateTime(node.createdAt());
            item.setChildren(children);
            result.add(item);
        }
        return result;
    }

    @Override
    @Transactional
    public void move(SpreadsheetEditor request) {
        lock();
        Node target = managed(request.getId());
        long pid = destination(request.getPid());
        for (Node parent : ancestors(pid)) if (parent.id() == target.id()) throw invalid();
        requireAvailableName(pid, target.name(), target.id());
        jdbc.update("update cx_spreadsheet set pid=?, updated_by=?, updated_at=? where id=?",
                pid, actor(), System.currentTimeMillis(), target.id());
    }

    @Override
    @Transactional
    public void rename(SpreadsheetEditor request) {
        lock();
        Node target = managed(request.getId());
        String name = label(request.getName());
        requireAvailableName(target.parent(), name, target.id());
        jdbc.update("update cx_spreadsheet set name=?, updated_by=?, updated_at=? where id=?",
                name, actor(), System.currentTimeMillis(), target.id());
    }

    @Override
    @Transactional
    public void delete(ResourceDeleteRequest request) {
        lock();
        Node target = managed(request.getId());
        // Refuse to implicitly delete child documents from a folder.
        if (!jdbc.queryForList("select id from cx_spreadsheet where pid=?", Long.class, target.id()).isEmpty()) {
            throw DEException.of(ErrorCategory.CONFLICT, "请先移动或删除文件夹内的资源");
        }
        jdbc.update("delete from cx_access_grant where target_type=? and target_id=?",
                BusiResourceEnum.SPREADSHEET.getFlag(), target.id());
        jdbc.update("delete from cx_spreadsheet where id=?", target.id());
    }

    @Override
    public boolean nameCheck(SpreadsheetEditor request) {
        if (request.getId() != null) managed(request.getId());
        long pid = request.getPid() == null && request.getId() != null
                ? node(request.getId()).parent() : destination(request.getPid());
        return duplicate(pid, label(request.getName()), request.getId());
    }

    @Override
    @Transactional
    public SpreadsheetVO updateStatus(SpreadsheetEditor request) {
        lock();
        Node target = managed(request.getId());
        requireSheet(target);
        if (Objects.equals(request.getStatus(), 1)) {
            jdbc.update("update cx_spreadsheet set published_data=draft_data, published_params=draft_params, "
                    + "published_revision=revision,params_dirty=false where id=?", target.id());
        } else if (Objects.equals(request.getStatus(), 0)) {
            jdbc.update("update cx_spreadsheet set published_data=null,published_params=null,published_revision=null where id=?", target.id());
        } else {
            throw invalid();
        }
        return vo(node(target.id()), read(target.id(), "draft_data"));
    }

    @Override
    @Transactional
    public SpreadsheetVO recoverToPublished(SpreadsheetEditor request) {
        lock();
        Node target = managed(request.getId());
        requireSheet(target);
        if (target.status() == 0) throw conflict();
        jdbc.update("update cx_spreadsheet set draft_data=published_data,draft_params=published_params, "
                + "revision=revision+1,updated_by=?,updated_at=? where id=?", actor(), System.currentTimeMillis(), target.id());
        jdbc.update("update cx_spreadsheet set published_revision=revision,params_dirty=false where id=?", target.id());
        return vo(node(target.id()), read(target.id(), "draft_data"));
    }

    @Override
    public SpreadsheetOuterParamsDTO getOuterParams(Long id) {
        published(id);
        return params(id, "published_params");
    }

    @Override
    public SpreadsheetOuterParamsDTO getOuterParamsSnapshot(Long id) {
        requireSheet(managed(id));
        return params(id, "draft_params");
    }

    @Override
    @Transactional
    public SpreadsheetOuterParamsDTO saveOuterParams(SpreadsheetOuterParamsDTO request) {
        lock();
        requireSheet(managed(request.getSpreadsheetId()));
        try {
            String json = mapper.writeValueAsString(request);
            if (json.length() > 262144) throw invalid();
            jdbc.update("update cx_spreadsheet set draft_params=?,params_dirty=true,updated_by=?,updated_at=? where id=?",
                    json, actor(), System.currentTimeMillis(), request.getSpreadsheetId());
        } catch (JsonProcessingException e) {
            throw invalid();
        }
        return request;
    }

    private SpreadsheetOuterParamsDTO params(Long id, String column) {
        String value = read(id, column);
        if (value == null) {
            var result = new SpreadsheetOuterParamsDTO();
            result.setSpreadsheetId(id);
            result.setChecked(false);
            result.setOuterParamsInfoArray(List.of());
            return result;
        }
        try {
            return mapper.readValue(value, SpreadsheetOuterParamsDTO.class);
        } catch (JsonProcessingException e) {
            throw invalid();
        }
    }

    private String read(Long id, String column) {
        return jdbc.queryForObject("select " + column + " from cx_spreadsheet where id=?", String.class, id);
    }

    private long destination(Long value) {
        long pid = value == null ? 0L : value;
        if (pid == 0L) {
            long uid = actor();
            if (uid != 1L && !permissions.isDatasetAdministrator(uid)) throw denied();
        } else if (!managed(pid).folder()) {
            throw invalid();
        }
        return pid;
    }

    private List<Node> ancestors(long id) {
        List<Node> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        while (id != 0L) {
            if (!visited.add(id) || visited.size() >= 64) throw invalid();
            Node parent = node(id);
            result.add(parent);
            id = parent.parent();
        }
        return result;
    }

    private Node managed(Long id) {
        if (id == null || id <= 0L || !allowed(id, AuthEnum.MANAGE)) throw denied();
        return node(id);
    }

    private Node published(Long id) {
        if (id == null || id <= 0L || !allowed(id, AuthEnum.READ)) throw denied();
        Node target = node(id);
        requireSheet(target);
        if (target.status() == 0) throw denied();
        return target;
    }

    private boolean allowed(Long id, AuthEnum right) {
        long uid = actor();
        return uid == 1L || permissions.isDatasetAdministrator(uid)
                || permissions.check(new BusiPerCheckDTO(id, BusiResourceEnum.SPREADSHEET, right));
    }

    private long actor() {
        Long uid = V3UserUtil.getUid();
        if (!permissions.isActiveUser(uid) || V3UserUtil.getLink() != null
                || V3UserUtil.getProxy().isProxy() || ServletUtils.isEmbeddedRequest()) throw denied();
        return uid;
    }

    private void lock() {
        actor();
        jdbc.queryForObject("select id from cx_spreadsheet where id=0 for update", Long.class);
    }

    private Node node(Long id) {
        return jdbc.query("select " + META + " from cx_spreadsheet where id=?", this::map, id)
                .stream().findFirst().orElseThrow(this::denied);
    }

    private Node map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Node(rs.getLong("id"), rs.getLong("pid"), rs.getString("name"), rs.getString("node_type"),
                rs.getInt("revision"), rs.getInt("status"), rs.getLong("created_by"), rs.getLong("created_at"),
                rs.getLong("updated_by"), rs.getLong("updated_at"), rs.getString("remark"));
    }

    private SpreadsheetVO vo(Node node, String data) {
        var result = new SpreadsheetVO();
        result.setId(node.id());
        result.setPid(node.parent());
        result.setName(node.name());
        result.setNodeType(node.kind());
        result.setOrgId(1L);
        result.setLevel(ancestors(node.parent()).size() + 1);
        result.setSheetData(data);
        result.setVersion(node.version());
        result.setStatus(node.status());
        result.setCreateBy(Long.toString(node.createdBy()));
        result.setCreateTime(node.createdAt());
        result.setUpdateBy(Long.toString(node.updatedBy()));
        result.setUpdateTime(node.updatedAt());
        result.setRemark(node.remark());
        result.setFavorite(false);
        return result;
    }

    private void requireSheet(Node node) {
        if (node.folder()) throw invalid();
    }

    private String workbook(String data) {
        if (data == null || data.length() > MAX_WORKBOOK_CHARS) throw invalid();
        try {
            JsonNode parsed = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(data);
            if (parsed == null || !parsed.isObject()) throw invalid();
            return data;
        } catch (JsonProcessingException e) {
            throw invalid();
        }
    }

    private String label(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 128
                || value.chars().anyMatch(Character::isISOControl)) throw invalid();
        return value.strip();
    }

    private boolean duplicate(long parent, String name, Long exclude) {
        return jdbc.queryForList("select id from cx_spreadsheet where pid=? and lower(name)=lower(?)",
                Long.class, parent, name).stream().anyMatch(id -> !id.equals(exclude));
    }

    private void requireAvailableName(long parent, String name, Long exclude) {
        if (duplicate(parent, name, exclude)) {
            throw DEException.of(ErrorCategory.CONFLICT, "当前目录下已有同名资源");
        }
    }

    private DEException denied() { return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden"); }
    private DEException invalid() { return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter"); }
    private DEException conflict() { return DEException.of(ErrorCategory.CONFLICT, "i18n_error_version_conflict"); }

    private record Node(long id, long parent, String name, String kind, int version, int status,
                        long createdBy, long createdAt, long updatedBy, long updatedAt, String remark) {
        boolean folder() { return "folder".equals(kind); }
    }

    public static final class WeightedTree extends SpreadsheetTreeVO {
        private final int weight;
        WeightedTree(int weight) { this.weight = weight; }
        public int getWeight() { return weight; }
    }
}
