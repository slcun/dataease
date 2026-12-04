package io.dataease.system.manage;

import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.i18n.Translator;
import io.dataease.utils.IDUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/internal/access-policy")
public class InternalAccessPolicyServer {
    public static final Set<Long> PERSONAL_MENUS = Set.of(1L, 2L, 3L, 4L, 30L, 100L);
    private static final int CONFIGURABLE_RIGHTS = InternalAccessPolicy.bit(AuthEnum.READ)
            | InternalAccessPolicy.bit(AuthEnum.MANAGE);
    private final InternalManagementAccess access;
    private final InternalAccessPolicy policy;
    private final JdbcTemplate jdbc;

    public InternalAccessPolicyServer(InternalManagementAccess access, InternalAccessPolicy policy, JdbcTemplate jdbc) {
        this.access = access;
        this.policy = policy;
        this.jdbc = jdbc;
    }

    @GetMapping("/subjects")
    public List<Subject> subjects() {
        access.requireAdministrator();
        var rows = new java.util.ArrayList<>(jdbc.query(
                "select id, name from sys_user where delete_flag = false order by name, id",
                (rs, n) -> new Subject("user", rs.getString(1), rs.getString(2))));
        rows.addAll(jdbc.query("select id, name from sys_role where delete_flag = false order by name, id",
                (rs, n) -> new Subject("role", rs.getString(1), rs.getString(2))));
        return rows;
    }

    @GetMapping("/resources/{type}")
    public List<InternalAccessPolicy.Resource> resources(@PathVariable("type") BusiResourceEnum type) {
        access.requireAdministrator();
        return policy.resources(resourceType(type));
    }

    @GetMapping("/resource/{type}/{id}")
    public List<InternalAccessPolicy.Grant> grants(@PathVariable("type") BusiResourceEnum type,
                                                   @PathVariable("id") Long id) {
        access.requireAdministrator();
        return policy.grants(resourceType(type), id);
    }

    @PostMapping("/resource/{type}/{id}")
    @Transactional
    public void save(@PathVariable("type") BusiResourceEnum type, @PathVariable("id") Long id,
                     @RequestBody InternalAccessPolicy.Grant grant) {
        access.requireAdministrator();
        resourceType(type);
        Long subjectId = subjectId(grant.subjectId());
        lockSubject(grant.subjectKind(), subjectId);
        if (grant.rights() < 0 || (grant.rights() & ~CONFIGURABLE_RIGHTS) != 0
                || policy.resources(type).stream().noneMatch(node -> node.id().equals(id.toString()))) throw invalid();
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
        access.requireAdministrator();
        Set<Long> saved = policy.menuIds(uid);
        var options = jdbc.query("select id, name from core_menu where pid = 0 order by menu_sort",
                (rs, n) -> new MenuOption(rs.getString(1), Translator.get("i18n_menu." + rs.getString(2))));
        var visible = options.stream().filter(item -> PERSONAL_MENUS.contains(Long.valueOf(item.id()))).toList();
        var selected = visible.stream().map(MenuOption::id)
                .filter(id -> !saved.contains(0L) || saved.contains(Long.valueOf(id))).toList();
        return new MenuAssignment(visible, selected);
    }

    @PostMapping("/menus/{uid}")
    @Transactional
    public void saveMenus(@PathVariable("uid") Long uid, @RequestBody Set<Long> ids) {
        access.requireAdministrator();
        if (uid == 1L || ids.stream().anyMatch(id -> id == null || !PERSONAL_MENUS.contains(id))) throw invalid();
        lockSubject("user", uid);
        jdbc.update("delete from cx_access_grant where target_type = 0 and subject_kind = 'user' and subject_id = ?", uid);
        int read = InternalAccessPolicy.bit(AuthEnum.READ);
        insert("user", uid, BusiResourceEnum.MENU, 0L, read);
        for (Long id : ids) insert("user", uid, BusiResourceEnum.MENU, id, read);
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
    public record MenuAssignment(List<MenuOption> options, List<String> selected) { }
}
