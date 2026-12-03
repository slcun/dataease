package io.dataease.xpack.server;

import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.utils.ServletUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/relation")
@Transactional(readOnly = true)
public class InternalLineageServer {
    private static final String SOURCES = """
            select distinct s.id, s.name, 'datasource' as kind
            from core_dataset_table t join core_datasource s on s.id = t.datasource_id
            where t.dataset_group_id = ?
            order by s.name, s.id
            """;
    private static final String DATASETS = """
            select distinct d.id, d.name, 'dataset' as kind
            from core_dataset_table t join core_dataset_group d on d.id = t.dataset_group_id
            where t.datasource_id = ? and d.node_type = 'dataset'
            order by d.name, d.id
            """;
    private static final String VISUALIZATIONS = """
            select distinct v.id, v.name, v.type as kind
            from core_chart_view c join data_visualization_info v on v.id = c.scene_id
            where c.table_id = ? and v.type in ('dashboard', 'dataV')
                and v.node_type <> 'folder' and v.delete_flag = false
            order by v.name, v.id
            """;

    private final JdbcTemplate jdbc;
    private final InternalPermissionManage permissions;
    private final SysUserRoleRepository userRoles;

    public InternalLineageServer(JdbcTemplate jdbc, InternalPermissionManage permissions,
                                 SysUserRoleRepository userRoles) {
        this.jdbc = jdbc;
        this.permissions = permissions;
        this.userRoles = userRoles;
    }

    @PostMapping("/datasource/{id}")
    public Tree datasource(@PathVariable("id") Long id) {
        var access = access();
        var current = root(id, "datasource", "select id, name, 'datasource' as kind from core_datasource where id = ?", access);
        var datasets = nodes(DATASETS, id, access).stream()
                .map(dataset -> dataset.withChildren(nodes(VISUALIZATIONS, Long.valueOf(dataset.id()), access))).toList();
        return new Tree(current, datasets);
    }

    @PostMapping("/dataset/{id}")
    public DatasetTree dataset(@PathVariable("id") Long id) {
        var access = access();
        var current = root(id, "dataset", """
                select id, name, 'dataset' as kind from core_dataset_group where id = ? and node_type = 'dataset'
                """, access);
        return new DatasetTree(current, nodes(SOURCES, id, access), nodes(VISUALIZATIONS, id, access));
    }

    @PostMapping("/dv/{id}")
    public Tree visualization(@PathVariable("id") Long id) {
        var access = access();
        var current = nodes("""
                select id, name, type as kind from data_visualization_info
                where id = ? and type in ('dashboard', 'dataV') and node_type <> 'folder' and delete_flag = false
                """, id, access).stream().findFirst().orElseThrow(this::denied);
        var datasets = nodes("""
                select distinct d.id, d.name, 'dataset' as kind
                from core_chart_view c join core_dataset_group d on d.id = c.table_id
                where c.scene_id = ? and d.node_type = 'dataset'
                order by d.name, d.id
                """, id, access);
        Map<Node, List<Node>> branches = new LinkedHashMap<>();
        for (Node dataset : datasets) {
            for (Node source : nodes(SOURCES, Long.valueOf(dataset.id()), access)) {
                branches.computeIfAbsent(source, ignored -> new ArrayList<>()).add(dataset);
            }
        }
        return new Tree(current, branches.entrySet().stream()
                .map(entry -> entry.getKey().withChildren(List.copyOf(entry.getValue()))).toList());
    }

    private Node root(Long id, String kind, String sql, Access access) {
        if (!access.canRead(id, kind)) throw denied();
        return nodes(sql, id, access).stream().findFirst().orElseThrow(this::denied);
    }

    private List<Node> nodes(String sql, Long id, Access access) {
        return jdbc.query(sql, (rs, row) -> new Node(rs.getString("id"), rs.getString("name"),
                        rs.getString("kind"), List.of()), id).stream()
                .filter(node -> access.canRead(Long.valueOf(node.id()), node.type())).toList();
    }

    private Access access() {
        Long uid = V3UserUtil.getUid();
        if (!permissions.isActiveUser(uid) || V3UserUtil.getLink() != null || ServletUtils.isEmbeddedRequest()) {
            throw denied();
        }
        if (uid == 1L || permissions.isDatasetAdministrator(uid)) return new Access(true, Set.of());
        var roleIds = userRoles.findByUserId(uid).stream().map(role -> role.getRoleId()).distinct().toList();
        if (roleIds.isEmpty()) return new Access(false, Set.of());
        String params = String.join(",", java.util.Collections.nCopies(roleIds.size(), "?"));
        Set<Grant> allowed = jdbc.query("select resource_id, resource_type from sys_resource_permission where role_id in (" + params + ")",
                (rs, row) -> new Grant(rs.getLong(1), rs.getInt(2)), roleIds.toArray()).stream().collect(Collectors.toSet());
        return new Access(false, allowed);
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    private record Grant(Long id, int type) { }

    private record Access(boolean administrator, Set<Grant> grants) {
        boolean canRead(Long id, String kind) {
            var type = switch (kind) {
                case "datasource" -> BusiResourceEnum.DATASOURCE;
                case "dataset" -> BusiResourceEnum.DATASET;
                case "dashboard" -> BusiResourceEnum.PANEL;
                case "dataV" -> BusiResourceEnum.SCREEN;
                default -> throw new IllegalArgumentException("Unsupported lineage resource");
            };
            return administrator || grants.contains(new Grant(id, type.getFlag()));
        }
    }

    public record Node(String id, String name, String type, List<Node> subRelation) {
        Node withChildren(List<Node> children) { return new Node(id, name, type, children); }
    }

    public record Tree(Node current, List<Node> list) { }
    public record DatasetTree(Node current, List<Node> dsList, List<Node> dvList) { }
}
