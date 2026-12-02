package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.utils.IDUtils;
import io.dataease.enterprise.spi.EnterpriseMigrationSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 内部角色与资源授权表，预置一个管理员角色并绑定 admin。 */
@Component
public class InternalPermissionInit implements EnterpriseSqlBlock {

    private final EnterpriseMigrationSupport schema;
    private final JdbcTemplate jdbc;

    public InternalPermissionInit(JdbcTemplate jdbc, EnterpriseMigrationSupport schema) {
        this.jdbc = jdbc;
        this.schema = schema;
    }

    @Override
    public Version getVersion() {
        return new Version("2.72");
    }

    @Override
    public void execute() {
        schema.createTable(SysRole.class);
        schema.createTable(SysUserRole.class);
        schema.createTable(SysResourcePermission.class);
        schema.createIndex("sys_user_role", "idx_sys_user_role_user", "user_id", false);
        schema.createIndex("sys_user_role", "idx_sys_user_role_role", "role_id", false);
        schema.createIndex("sys_resource_permission", "idx_sys_resource_permission_resource", "resource_id", false);
        schema.createIndex("sys_resource_permission", "idx_sys_resource_permission_role", "role_id", false);
        if (jdbc.queryForObject("select count(*) from sys_role where id = 1", Long.class) == 0L) {
            jdbc.update("insert into sys_role(id,name,type_code,create_time,delete_flag) values (?,?,?,?,?)",
                    1L, "管理员", 0, System.currentTimeMillis(), false);
        }
        Long adminId = jdbc.queryForObject("select id from sys_user where account = 'admin'", Long.class);
        if (adminId != null && jdbc.queryForObject(
                "select count(*) from sys_user_role where user_id = ? and role_id = 1", Long.class, adminId) == 0L) {
            jdbc.update("insert into sys_user_role(id,user_id,role_id) values (?,?,?)",
                    IDUtils.snowID(), adminId, 1L);
        }
    }
}
