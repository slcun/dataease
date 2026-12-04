package io.dataease.system.manage;

import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.i18n.Translator;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.utils.IDUtils;
import io.dataease.utils.ServletUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/internal/access-policy")
public class InternalAccessPolicyServer {
    public static final Set<Long> PERSONAL_MENUS = Set.of(1L, 2L, 3L, 4L, 30L, 100L);
    public static final long DELEGATION_MENU = 9019L;
    private static final int DELEGATE = InternalAccessPolicy.bit(AuthEnum.AUTH);
    private final InternalManagementAccess access;
    private final InternalPermissionManage permissions;
    private final InternalAccessPolicy policy;
    private final JdbcTemplate jdbc;

    public InternalAccessPolicyServer(InternalManagementAccess access, InternalPermissionManage permissions,
                                      InternalAccessPolicy policy, JdbcTemplate jdbc) {
        this.access = access;
        this.permissions = permissions;
        this.policy = policy;
        this.jdbc = jdbc;
    }

    @GetMapping("/subjects")
    public List<Subject> subjects() {
        Long actor = requirePolicyUser();
        boolean admin = access.canManageSystem();
        var rows = new java.util.ArrayList<>(jdbc.query(
                "select id, name from sys_user where delete_flag = false order by name, id",
                (rs, n) -> new Subject("user", rs.getString(1), rs.getString(2))));
        rows.addAll(jdbc.query("select id, name from sys_role where delete_flag = false order by name, id",
                (rs, n) -> new Subject("role", rs.getString(1), rs.getString(2))));
        if (admin) return rows;
        Set<Long> roles = permissions.roleIds(actor);
        return rows.stream().filter(item -> eligible(actor, roles, item.kind(), Long.valueOf(item.id()))).toList();
    }

    @GetMapping("/capabilities")
    public Capabilities capabilities() {
        requirePolicyUser();
        return new Capabilities(access.canManageSystem());
    }

    @GetMapping("/resources/{type}")
    public List<InternalAccessPolicy.Resource> resources(@PathVariable("type") BusiResourceEnum type) {
        Long actor = requirePolicyUser();
        var resources = policy.resources(resourceType(type));
        if (access.canManageSystem()) return resources;
        return resources.stream().filter(node -> (permissions.resourceRights(actor, type, Long.valueOf(node.id()))
                & DELEGATE) != 0).toList();
    }

    @GetMapping("/resource/{type}/{id}")
    public List<InternalAccessPolicy.Grant> grants(@PathVariable("type") BusiResourceEnum type,
                                                   @PathVariable("id") Long id) {
        requireResourceAuthority(resourceType(type), id);
        return policy.grants(type, id);
    }

    @PostMapping("/resource/{type}/{id}")
    @Transactional
    public void save(@PathVariable("type") BusiResourceEnum type, @PathVariable("id") Long id,
                     @RequestBody InternalAccessPolicy.Grant grant) {
        resourceType(type);
        // Serialize grant changes so a concurrent revocation cannot race an onward grant.
        jdbc.queryForObject("select id from core_menu where id = 9003 for update", Long.class);
        int actorRights = requireResourceAuthority(type, id);
        Long actor = V3UserUtil.getUid();
        if (grant == null) throw invalid();
        Long subjectId = subjectId(grant.subjectId());
        if (grant.rights() < 0 || (grant.rights() & ~configurableRights(type)) != 0) throw invalid();
        if (!access.canManageSystem()) {
            if (!eligible(actor, permissions.roleIds(actor), grant.subjectKind(), subjectId)) throw forbidden();
            int before = policy.grants(type, id).stream()
                    .filter(entry -> entry.subjectKind().equals(grant.subjectKind())
                            && entry.subjectId().equals(grant.subjectId()))
                    .mapToInt(InternalAccessPolicy.Grant::rights).reduce(0, (a, b) -> a | b);
            if (((before | grant.rights()) & ~actorRights) != 0) throw forbidden();
        }
        lockSubject(grant.subjectKind(), subjectId);
        jdbc.update("delete from cx_access_grant where target_type = ? and target_id = ? and subject_kind = ? and subject_id = ?",
                type.getFlag(), id, grant.subjectKind(), subjectId);
        if ("role".equals(grant.subjectKind())) {
            jdbc.update("delete from sys_resource_permission where resource_type = ? and resource_id = ? and role_id = ?",
                    type.getFlag(), id, subjectId);
        }
        if (grant.rights() != 0) insert(grant.subjectKind(), subjectId, type, id, grant.rights());
    }

    @GetMapping("/menus/{uid}")
    public MenuAssignment menus(@PathVariable("uid") Long uid) {
        return menuAssignment("user", uid);
    }

    @GetMapping("/role-menus/{roleId}")
    public MenuAssignment roleMenus(@PathVariable("roleId") Long roleId) {
        return menuAssignment("role", roleId);
    }

    private MenuAssignment menuAssignment(String kind, Long id) {
        access.requireAdministrator();
        Set<Long> saved = policy.menuIds(kind, id);
        var options = jdbc.query("select id, name from core_menu where pid = 0 order by menu_sort",
                (rs, n) -> new MenuOption(rs.getString(1), Translator.get("i18n_menu." + rs.getString(2))));
        var visible = options.stream().filter(item -> PERSONAL_MENUS.contains(Long.valueOf(item.id()))).toList();
        var selected = visible.stream().map(MenuOption::id)
                .filter(menuId -> saved.isEmpty() || saved.contains(Long.valueOf(menuId))).toList();
        return new MenuAssignment(visible, selected, ("user".equals(kind) && id == 1L)
                || ("role".equals(kind) && InternalBuiltInRoles.contains(id)));
    }

    @PostMapping("/menus/{uid}")
    @Transactional
    public void saveMenus(@PathVariable("uid") Long uid, @RequestBody Set<Long> ids) {
        saveMenuAssignment("user", uid, ids);
    }

    @PostMapping("/role-menus/{roleId}")
    @Transactional
    public void saveRoleMenus(@PathVariable("roleId") Long roleId, @RequestBody Set<Long> ids) {
        saveMenuAssignment("role", roleId, ids);
    }

    private void saveMenuAssignment(String kind, Long subject, Set<Long> ids) {
        access.requireAdministrator();
        if (ids == null || ids.stream().anyMatch(id -> id == null || !PERSONAL_MENUS.contains(id))
                || ("user".equals(kind) && subject == 1L)
                || ("role".equals(kind) && InternalBuiltInRoles.contains(subject))) throw invalid();
        jdbc.queryForObject("select id from core_menu where id = 9003 for update", Long.class);
        lockSubject(kind, subject);
        jdbc.update("delete from cx_access_grant where target_type = 0 and subject_kind = ? and subject_id = ?", kind, subject);
        int read = InternalAccessPolicy.bit(AuthEnum.READ);
        insert(kind, subject, BusiResourceEnum.MENU, 0L, read);
        for (Long id : ids) insert(kind, subject, BusiResourceEnum.MENU, id, read);
    }

    private Long requirePolicyUser() {
        Long uid = V3UserUtil.getUid();
        if (V3UserUtil.getLink() != null || V3UserUtil.getProxy().isProxy()
                || ServletUtils.isEmbeddedRequest() || !permissions.isActiveUser(uid)) throw forbidden();
        if (!access.canManageSystem() && !policy.canDelegateAny(uid, permissions.roleIds(uid))) throw forbidden();
        return uid;
    }

    private int requireResourceAuthority(BusiResourceEnum type, Long id) {
        Long actor = requirePolicyUser();
        if (!policy.exists(type, id)) throw invalid();
        if (access.canManageSystem()) return InternalAccessPolicy.ALL;
        int rights = permissions.resourceRights(actor, type, id);
        if ((rights & DELEGATE) == 0) throw forbidden();
        return rights;
    }

    private boolean eligible(Long actor, Set<Long> roles, String kind, Long target) {
        if ("user".equals(kind)) {
            return !actor.equals(target) && !permissions.isDatasetAdministrator(target);
        }
        return "role".equals(kind) && target != InternalBuiltInRoles.ADMINISTRATOR && !roles.contains(target);
    }

    private static int configurableRights(BusiResourceEnum type) {
        int base = InternalAccessPolicy.bit(AuthEnum.READ) | InternalAccessPolicy.bit(AuthEnum.MANAGE) | DELEGATE;
        int exports = InternalAccessPolicy.bit(AuthEnum.EXPORT)
                | InternalAccessPolicy.bit(AuthEnum.EXPORT_VIEW)
                | InternalAccessPolicy.bit(AuthEnum.EXPORT_DETAIL);
        return switch (type) {
            case PANEL, SCREEN -> base | exports;
            case DATASOURCE -> base | InternalAccessPolicy.bit(AuthEnum.USER);
            case DATASET -> base | exports;
            default -> base;
        };
    }

    private DEException forbidden() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    private void lockSubject(String kind, Long id) {
        String table = switch (kind == null ? "" : kind) {
            case "user" -> "sys_user";
            case "role" -> "sys_role";
            default -> throw invalid();
        };
        if (jdbc.queryForList("select id from " + table + " where id = ? and delete_flag = false for update",
                Long.class, id).isEmpty()) throw invalid();
    }

    private void insert(String kind, Long subjectId, BusiResourceEnum type, long id, int rights) {
        jdbc.update("insert into cx_access_grant(id,subject_kind,subject_id,target_type,target_id,rights) values (?,?,?,?,?,?)",
                IDUtils.snowID(), kind, subjectId, type.getFlag(), id, rights);
    }

    private BusiResourceEnum resourceType(BusiResourceEnum type) {
        if (!Set.of(BusiResourceEnum.PANEL, BusiResourceEnum.SCREEN, BusiResourceEnum.DATASET,
                BusiResourceEnum.DATASOURCE, BusiResourceEnum.SPREADSHEET).contains(type)) throw invalid();
        return type;
    }

    private Long subjectId(String id) {
        try {
            if (id == null || !id.matches("[1-9][0-9]{0,18}")) throw invalid();
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    public record Subject(String kind, String id, String name) { }
    public record MenuOption(String id, String name) { }
    public record MenuAssignment(List<MenuOption> options, List<String> selected, boolean readOnly) { }
    public record Capabilities(boolean administrator) { }
}
