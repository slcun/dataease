package io.dataease.system.manage;

import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class InternalAccessPolicy {
    public static final int ALL = bit(AuthEnum.READ) | bit(AuthEnum.EXPORT) | bit(AuthEnum.EXPORT_VIEW)
            | bit(AuthEnum.EXPORT_DETAIL) | bit(AuthEnum.MANAGE) | bit(AuthEnum.AUTH);
    private final JdbcTemplate jdbc;

    public InternalAccessPolicy(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static int bit(AuthEnum right) {
        return 1 << right.getWeight();
    }

    public List<Resource> resources(BusiResourceEnum type) {
        return resources(type, null);
    }

    private List<Resource> resources(BusiResourceEnum type, Long id) {
        String sql = switch (type) {
            case PANEL, SCREEN -> "select id, pid, name, node_type from data_visualization_info where delete_flag = false and type = ?";
            case DATASET -> "select id, pid, name, node_type from core_dataset_group";
            case DATASOURCE -> "select id, pid, name, type from core_datasource";
            case SPREADSHEET -> "select id, pid, name, node_type from cx_spreadsheet";
            default -> throw new IllegalArgumentException("Unsupported resource type");
        };
        var args = new ArrayList<>();
        if (type == BusiResourceEnum.SPREADSHEET && id == null) sql += " where id > 0";
        if (type == BusiResourceEnum.PANEL) args.add("dashboard");
        if (type == BusiResourceEnum.SCREEN) args.add("dataV");
        if (id != null) {
            sql += type == BusiResourceEnum.PANEL || type == BusiResourceEnum.SCREEN ? " and id = ?" : " where id = ?";
            args.add(id);
        }
        return jdbc.query(sql + " order by name, id", (rs, row) -> new Resource(
                rs.getString(1), rs.getString(2), rs.getString(3), "folder".equalsIgnoreCase(rs.getString(4))), args.toArray());
    }

    public Set<Long> menuIds(Long uid) {
        return menuIds("user", uid);
    }

    public Set<Long> menuIds(String kind, Long subjectId) {
        return Set.copyOf(jdbc.queryForList("select target_id from cx_access_grant "
                + "where subject_kind = ? and subject_id = ? and target_type = 0", Long.class, kind, subjectId));
    }

    public Set<Long> allowedMenus(Long uid, Set<Long> roles, Set<Long> available) {
        Set<Long> allowed = new HashSet<>(available);
        Set<Long> personal = menuIds(uid);
        if (personal.contains(0L)) allowed.retainAll(personal);
        Set<Long> byRole = new HashSet<>();
        boolean roleConfigured = false;
        for (Long role : roles) {
            if (InternalBuiltInRoles.contains(role)) continue;
            Set<Long> saved = menuIds("role", role);
            if (saved.contains(0L)) {
                roleConfigured = true;
                byRole.addAll(saved);
            }
        }
        if (roleConfigured) allowed.retainAll(byRole);
        return allowed;
    }

    public boolean canDelegateAny(Long uid, Set<Long> roles) {
        return jdbc.query("select subject_kind,subject_id,rights from cx_access_grant where target_type <> 0",
                        (rs, row) -> new Grant(rs.getString(1), rs.getString(2), rs.getInt(3))).stream()
                .anyMatch(grant -> ((grant.rights() & (bit(AuthEnum.AUTH) | bit(AuthEnum.MANAGE))) != 0)
                        && (("user".equals(grant.subjectKind()) && uid.toString().equals(grant.subjectId()))
                        || ("role".equals(grant.subjectKind()) && roles.contains(Long.valueOf(grant.subjectId())))));
    }

    public boolean exists(BusiResourceEnum type, Long id) {
        return id != null && id > 0 && !resources(type, id).isEmpty();
    }

    public boolean isFolder(BusiResourceEnum type, Long id) {
        return id != null && id > 0 && resources(type, id).stream().anyMatch(Resource::folder);
    }

    public int rights(Long uid, Set<Long> roles, BusiResourceEnum type, Long id) {
        var ancestors = ancestors(type, id);
        if (ancestors.isEmpty()) return 0;
        int rights = 0;
        for (Long target : ancestors) {
            for (Grant grant : grants(type, target)) {
                if (("user".equals(grant.subjectKind()) && uid.toString().equals(grant.subjectId()))
                        || ("role".equals(grant.subjectKind()) && roles.contains(Long.valueOf(grant.subjectId())))) {
                    rights |= grant.rights();
                }
            }
        }
        if ((rights & bit(AuthEnum.MANAGE)) != 0) return ALL;
        return rights == 0 ? 0 : rights | bit(AuthEnum.READ);
    }

    public List<Grant> grants(BusiResourceEnum type, Long id) {
        var result = new ArrayList<>(jdbc.query("select subject_kind, subject_id, rights from cx_access_grant "
                        + "where target_type = ? and target_id = ?", (rs, row) ->
                        new Grant(rs.getString(1), rs.getString(2), rs.getInt(3)), type.getFlag(), id));
        if (type != BusiResourceEnum.MENU) {
            result.addAll(jdbc.query("select role_id from sys_resource_permission where resource_type = ? and resource_id = ?",
                    (rs, row) -> new Grant("role", rs.getString(1), bit(AuthEnum.READ)), type.getFlag(), id));
        }
        return result;
    }

    private Set<Long> ancestors(BusiResourceEnum type, Long id) {
        if (!Set.of(BusiResourceEnum.PANEL, BusiResourceEnum.SCREEN,
                BusiResourceEnum.DATASET, BusiResourceEnum.DATASOURCE, BusiResourceEnum.SPREADSHEET).contains(type)) return Set.of();
        Set<Long> result = new HashSet<>();
        Long target = id;
        while (target != null && target > 0 && !result.contains(target) && result.size() < 100) {
            var matches = resources(type, target);
            if (matches.isEmpty()) break;
            var node = matches.getFirst();
            if (!result.isEmpty() && !node.folder()) break;
            result.add(target);
            target = node.parentId() == null ? null : Long.valueOf(node.parentId());
        }
        return result;
    }

    public record Resource(String id, String parentId, String name, boolean folder) { }
    public record Grant(String subjectKind, String subjectId, int rights) { }
}
