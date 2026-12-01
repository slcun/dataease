package io.dataease.listener.sql;

import io.dataease.initSql.Version;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.utils.IDUtils;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 内部角色与资源授权表，预置一个管理员角色并绑定 admin。 */
@Component
public class InternalPermissionInit implements CoreSqlBlock {

    private final AiConfigurationInit schema;
    private final JdbcTemplate jdbc;

    public InternalPermissionInit(JdbcTemplate jdbc, EntityManagerFactory factory,
                                  jakarta.persistence.EntityManager em,
                                  org.springframework.transaction.PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.schema = new AiConfigurationInit(jdbc, factory, em, manager);
    }

    @Override
    public Version getVersion() {
        return new Version("2.72");
    }

    @Override
    public void execute() {
        schema.create(SysRole.class);
        schema.create(SysUserRole.class);
        schema.create(SysResourcePermission.class);
        schema.index("sys_user_role", "idx_sys_user_role_user", "user_id", false);
        schema.index("sys_user_role", "idx_sys_user_role_role", "role_id", false);
        schema.index("sys_resource_permission", "idx_sys_resource_permission_resource", "resource_id", false);
        schema.index("sys_resource_permission", "idx_sys_resource_permission_role", "role_id", false);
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
