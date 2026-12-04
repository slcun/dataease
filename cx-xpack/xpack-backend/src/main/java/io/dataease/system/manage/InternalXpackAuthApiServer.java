package io.dataease.system.manage;

import io.dataease.api.permissions.auth.api.AuthApi;
import io.dataease.api.permissions.auth.dto.*;
import io.dataease.api.permissions.auth.vo.*;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.permission.util.V3UserUtil;
import jakarta.annotation.Resource;
import io.dataease.utils.ServletUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * AuthApi 适配层：让上游官方权限配置页面（UserConfig/ResourceConfig）在 CX 下运行。
 * 把官方的 weight/ext/origin 契约映射到 cx-xpack 现有的 cx_access_grant 权限模型。
 *
 * <p>已知限制：ext 映射到分项导出权限位，oid 固定为默认组织 1；
 * 内置用户/角色通过 originFlag.root 标记为隐式完整授权并在保存侧拒绝修改。</p>
 */
@RestController
@RequestMapping("/auth")
public class InternalXpackAuthApiServer implements AuthApi {

    private static final long DEFAULT_OID = 1L;

    @Resource
    private InternalAccessPolicy policy;
    @Resource
    private InternalManagementAccess access;
    @Resource
    private InternalAccessPolicyServer policyServer;
    @Resource
    private JdbcTemplate jdbc;

    // ---------------- 资源树 ----------------

    @Override
    public List<ResourceVO> busiResource(BusiResourceRequest request) {
        requireAccess();
        String flag = request == null ? null : request.getFlag();
        if ("menu".equalsIgnoreCase(flag)) return menuResources();
        BusiResourceEnum type = resourceType(flag);
        if (type == null) return List.of();
        List<InternalAccessPolicy.Resource> rows = policy.resources(type);
        Map<String, ResourceVO> byId = new LinkedHashMap<>();
        for (InternalAccessPolicy.Resource r : rows) {
            ResourceVO vo = new ResourceVO();
            vo.setId(parseId(r.id()));
            vo.setName(r.name());
            vo.setLeaf(!r.folder());
            vo.setOid(DEFAULT_OID);
            vo.setExtraFlag(0);
            vo.setDisabled(false);
            byId.put(r.id(), vo);
        }
        List<ResourceVO> roots = new ArrayList<>();
        for (InternalAccessPolicy.Resource r : rows) {
            ResourceVO vo = byId.get(r.id());
            String pid = r.parentId();
            if (pid != null && byId.containsKey(pid) && !pid.equals(r.id())) {
                ResourceVO parent = byId.get(pid);
                if (parent.getChildren() == null) parent.setChildren(new ArrayList<>());
                parent.getChildren().add(vo);
            } else {
                roots.add(vo);
            }
        }
        return roots;
    }

    private List<ResourceVO> menuResources() {
        List<ResourceVO> result = new ArrayList<>();
        jdbc.query("select id, name from core_menu where pid = 0 and id in (1,2,3,4,30,100) order by menu_sort",
                (rs, n) -> {
                    ResourceVO vo = new ResourceVO();
                    vo.setId(rs.getLong(1));
                    vo.setName(rs.getString(2));
                    vo.setLeaf(true);
                    vo.setOid(DEFAULT_OID);
                    result.add(vo);
                    return vo;
                });
        return result;
    }

    // ---------------- 主体树 ----------------

    @Override
    public List<SubjectNode> subjectTree(SubjectRequest request) {
        requireAccess();
        int type = request == null ? 0 : request.getType();
        List<SubjectNode> result = new ArrayList<>();
        if (type == 2) {
            // 单组织：只返回一个默认组织根节点
            SubjectNode org = new SubjectNode(DEFAULT_OID, 0L, "默认组织", 2);
            org.setAttrs(Map.of("typeCode", 9));
            result.add(org);
            return result;
        }
        if (type == 1) {
            jdbc.query("select id, name from sys_role where delete_flag = false order by name, id", (rs, n) -> {
                long id = rs.getLong(1);
                SubjectNode node = new SubjectNode(id, DEFAULT_OID, rs.getString(2), 1);
                Map<String, Object> attrs = new HashMap<>();
                if (id == 1L) { attrs.put("root", true); attrs.put("typeCode", 9); }
                else if (id == 2L) { attrs.put("root", true); attrs.put("typeCode", 7); }
                else if (id == 3L) { attrs.put("root", true); attrs.put("typeCode", 0); }
                else { attrs.put("typeCode", 0); }
                node.setAttrs(attrs);
                result.add(node);
                return node;
            });
        } else {
            jdbc.query("select id, name, account from sys_user where delete_flag = false order by name, id", (rs, n) -> {
                long id = rs.getLong(1);
                SubjectNode node = new SubjectNode(id, DEFAULT_OID, rs.getString(2), 0);
                Map<String, Object> attrs = new HashMap<>();
                attrs.put("account", rs.getString(3));
                if (id == 1L) { attrs.put("root", true); attrs.put("typeCode", 9); }
                node.setAttrs(attrs);
                result.add(node);
                return node;
            });
        }
        return result;
    }

    // ---------------- 权限查询 ----------------

    @Override
    public PermissionVO subjectPermission(BasePermissionRequest request) {
        return permissionOf(request, true);
    }

    @Override
    public PermissionVO resourcePermission(BasePermissionRequest request) {
        return permissionOf(request, false);
    }

    private PermissionVO permissionOf(BasePermissionRequest request, boolean bySubject) {
        requireAccess();
        if (request == null || request.getId() == null) return emptyPermission();
        BusiResourceEnum type = "menu".equalsIgnoreCase(request.getFlag())
                ? BusiResourceEnum.MENU : resourceType(request.getFlag());
        if (type == null) return emptyPermission();

        List<PermissionItem> items = new ArrayList<>();
        List<PermissionOrigin> origins = new ArrayList<>();

        if (bySubject) {
            // 主体维度：列出该主体在各资源上的直接授权
            String kind = request.getType() != null && request.getType() == 1 ? "role" : "user";
            String subjectId = String.valueOf(request.getId());
            if (type == BusiResourceEnum.MENU) {
                for (Long menuId : selectedMenus(kind, request.getId())) {
                    items.add(permissionItem(menuId, InternalAccessPolicy.bit(AuthEnum.READ)));
                }
            } else {
                for (InternalAccessPolicy.Resource r : policy.resources(type)) {
                    int rights = directRights(type, Long.valueOf(r.id()), kind, subjectId);
                    if (rights != 0) items.add(permissionItem(Long.valueOf(r.id()), rights));
                }
            }
        } else {
            // 资源维度：列出该资源上各主体的授权，origin 表示主体来源
            long resourceId = request.getId();
            for (InternalAccessPolicy.Grant g : policy.grants(type, resourceId)) {
                PermissionItem item = permissionItem(resourceId, g.rights());
                boolean isRole = "role".equals(g.subjectKind());
                PermissionOrigin origin = origins.stream()
                        .filter(o -> o.getType() == (isRole ? 1 : 0)
                                && o.getId().equals(Long.valueOf(g.subjectId())))
                        .findFirst().orElse(null);
                if (origin == null) {
                    String name = subjectName(g.subjectKind(), g.subjectId());
                    origin = new PermissionOrigin(Long.valueOf(g.subjectId()), name, isRole ? 1 : 0, new ArrayList<>());
                    origin.setOriginFlag(originFlag(g.subjectKind(), g.subjectId()));
                    origins.add(origin);
                }
                origin.getPermissions().add(item);
            }
        }

        PermissionVO vo = new PermissionVO();
        vo.setPermissions(items);
        vo.setPermissionOrigins(origins);
        return vo;
    }

    @Override
    public List<ResourceItemVO> busiTargetPermissionAll(BasePermissionRequest request) {
        // 简版：返回当前资源类型的全部资源（含账号占位），供前端资源维度主体下拉使用。
        requireAccess();
        if (request == null || request.getFlag() == null) return List.of();
        BusiResourceEnum type = resourceType(request.getFlag());
        if (type == null) return List.of();
        List<ResourceItemVO> result = new ArrayList<>();
        for (InternalAccessPolicy.Resource r : policy.resources(type)) {
            ResourceItemVO vo = new ResourceItemVO();
            vo.setId(Long.valueOf(r.id()));
            vo.setName(r.name());
            result.add(vo);
        }
        return result;
    }

    // ---------------- 保存 ----------------

    @Override
    @Transactional
    public void saveSubjectPermission(SubjectPermissionEditor editor) {
        requireAccess();
        if (editor == null || editor.getId() == null) return;
        String kind = editor.getType() != null && editor.getType() == 1 ? "role" : "user";
        long subjectId = editor.getId();
        if (isBuiltin(kind, subjectId)) return;
        String flag = editor.getFlag();
        lockGrantWrites();
        if ("menu".equalsIgnoreCase(flag)) {
            Set<Long> selected = selectedMenus(kind, subjectId);
            for (PermissionItem item : nullable(editor.getPermissions())) {
                if (item.getWeight() == 0) selected.remove(item.getId());
                else selected.add(item.getId());
            }
            if ("role".equals(kind)) policyServer.saveRoleMenus(subjectId, selected);
            else policyServer.saveMenus(subjectId, selected);
            return;
        }
        for (PermissionItem item : nullable(editor.getPermissions())) {
            int rights = weightToRights(resourceType(flag), item.getWeight(), item.getExt());
            saveGrant(kind, subjectId, flag, item.getId(), rights);
        }
    }

    @Override
    @Transactional
    public void saveResourcePermission(ResourcePermissionEditor editor) {
        requireAccess();
        if (editor == null) return;
        lockGrantWrites();
        String kind = editor.getType() != null && editor.getType() == 1 ? "role" : "user";
        String flag = editor.getFlag();
        // 资源维度：permissions 描述各主体的权限，resourceList 描述资源
        List<Long> resourceIds = new ArrayList<>();
        for (ResourceItemDTO r : nullable(editor.getResourceList())) {
            if (r.getId() != null) resourceIds.add(r.getId());
        }
        for (BasePermissionItem item : nullable(editor.getPermissions())) {
            int rights = weightToRights(resourceType(flag), item.getWeight(), item.getExt());
            // 主体 ID 在 resource 维度由 item.id 表示；资源由 resourceList 指定
            for (Long resourceId : resourceIds) saveGrant(kind, item.getId(), flag, resourceId, rights);
        }
    }

    private void saveGrant(String kind, long subjectId, String flag, Long resourceId, int rights) {
        if (resourceId == null || resourceId <= 0) return;
        if (isBuiltin(kind, subjectId)) return;
        BusiResourceEnum type = resourceType(flag);
        if (type == null) return;
        policyServer.save(type, resourceId, new InternalAccessPolicy.Grant(kind, Long.toString(subjectId), rights));
    }

    private void requireAccess() {
        if (V3UserUtil.getLink() != null || V3UserUtil.getProxy().isProxy()
                || ServletUtils.isEmbeddedRequest()) throw InternalManagementAccess.forbidden();
        access.requireAdministrator();
    }

    private void lockGrantWrites() {
        jdbc.queryForObject("select id from core_menu where id = 9003 for update", Long.class);
    }

    private Set<Long> selectedMenus(String kind, long subjectId) {
        Set<Long> saved = policy.menuIds(kind, subjectId);
        Set<Long> selected = new HashSet<>(InternalAccessPolicyServer.PERSONAL_MENUS);
        if (!saved.isEmpty()) selected.retainAll(saved);
        return selected;
    }

    private PermissionVO emptyPermission() {
        PermissionVO vo = new PermissionVO();
        vo.setPermissions(List.of());
        vo.setPermissionOrigins(List.of());
        return vo;
    }

    private PermissionItem permissionItem(Long id, int rights) {
        PermissionItem item = new PermissionItem();
        item.setId(id);
        item.setOid(DEFAULT_OID);
        item.setWeight(rightsToWeight(rights));
        item.setExt(has(rights, AuthEnum.EXPORT)
                + 10 * has(rights, AuthEnum.EXPORT_VIEW)
                + 100 * has(rights, AuthEnum.EXPORT_DETAIL));
        return item;
    }

    private int directRights(BusiResourceEnum type, long resourceId, String kind, String subjectId) {
        return jdbc.query("select rights from cx_access_grant where target_type = ? and target_id = ? and subject_kind = ? and subject_id = ?",
                rs -> rs.next() ? rs.getInt(1) : 0, type.getFlag(), resourceId, kind, subjectId);
    }

    private int rightsToWeight(int rights) {
        if (has(rights, AuthEnum.AUTH) != 0) return AuthEnum.AUTH.getWeight();
        if (has(rights, AuthEnum.MANAGE) != 0) return AuthEnum.MANAGE.getWeight();
        if (has(rights, AuthEnum.EXPORT) + has(rights, AuthEnum.EXPORT_VIEW)
                + has(rights, AuthEnum.EXPORT_DETAIL) != 0) return AuthEnum.EXPORT.getWeight();
        if (has(rights, AuthEnum.USER) != 0) return AuthEnum.USER.getWeight();
        return rights == 0 ? 0 : AuthEnum.READ.getWeight();
    }

    private static int has(int rights, AuthEnum permission) {
        return (rights & InternalAccessPolicy.bit(permission)) == 0 ? 0 : 1;
    }

    private int weightToRights(BusiResourceEnum type, int weight, int ext) {
        if (weight == 0 || type == null) return 0;
        int rights = InternalAccessPolicy.bit(AuthEnum.READ);
        if (weight >= AuthEnum.MANAGE.getWeight()) rights |= InternalAccessPolicy.bit(AuthEnum.MANAGE);
        if (weight == AuthEnum.AUTH.getWeight()) rights |= InternalAccessPolicy.bit(AuthEnum.AUTH);
        if (type == BusiResourceEnum.DATASOURCE && weight >= AuthEnum.USER.getWeight()) {
            rights |= InternalAccessPolicy.bit(AuthEnum.USER);
        }
        if (type == BusiResourceEnum.PANEL || type == BusiResourceEnum.SCREEN) {
            if (ext / 10 % 10 == 1) rights |= InternalAccessPolicy.bit(AuthEnum.EXPORT_VIEW);
            if (ext / 100 % 10 == 1) rights |= InternalAccessPolicy.bit(AuthEnum.EXPORT_DETAIL);
        }
        if ((type == BusiResourceEnum.PANEL || type == BusiResourceEnum.SCREEN || type == BusiResourceEnum.DATASET)
                && ext % 10 == 1) rights |= InternalAccessPolicy.bit(AuthEnum.EXPORT);
        return rights;
    }

    private PermissionOriginFlag originFlag(String kind, String id) {
        boolean builtin = isBuiltin(kind, id == null ? 0 : Long.parseLong(id));
        int typeCode = 0;
        if ("role".equals(kind)) {
            if ("1".equals(id)) typeCode = 9;
            else if ("2".equals(id)) typeCode = 7;
        } else if ("1".equals(id)) typeCode = 9;
        return new PermissionOriginFlag(builtin, typeCode, null);
    }

    private String subjectName(String kind, String id) {
        String sql = "user".equals(kind) ? "select name from sys_user where id = ?" : "select name from sys_role where id = ?";
        try {
            return jdbc.queryForObject(sql, String.class, id);
        } catch (Exception ignored) {
            return id;
        }
    }

    private boolean isBuiltin(String kind, long id) {
        return ("user".equals(kind) && id == 1L) || ("role".equals(kind) && id >= 1L && id <= 3L);
    }

    private BusiResourceEnum resourceType(String flag) {
        if (flag == null) return null;
        return switch (flag.toLowerCase()) {
            case "panel" -> BusiResourceEnum.PANEL;
            case "screen" -> BusiResourceEnum.SCREEN;
            case "dataset" -> BusiResourceEnum.DATASET;
            case "datasource" -> BusiResourceEnum.DATASOURCE;
            case "spreadsheet" -> BusiResourceEnum.SPREADSHEET;
            default -> null;
        };
    }

    private static Long parseId(String value) {
        try { return value == null ? null : Long.valueOf(value); }
        catch (NumberFormatException ignored) { return null; }
    }

    private static <T> List<T> nullable(List<T> list) {
        return list == null ? List.of() : list;
    }
}
