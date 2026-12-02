package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.system.manage.InternalBuiltInRoles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalBuiltInRolesInit implements EnterpriseSqlBlock {
    private final JdbcTemplate jdbc;

    public InternalBuiltInRolesInit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.76");
    }

    @Override
    @Transactional
    public void execute() {
        jdbc.update("update sys_role set type_code = 9 where id = ?", InternalBuiltInRoles.ADMINISTRATOR);
        seed(InternalBuiltInRoles.ANALYST, "数据分析师", 7);
        seed(InternalBuiltInRoles.MEMBER, "普通用户", 0);
    }

    private void seed(long id, String name, int typeCode) {
        if (jdbc.queryForObject("select count(*) from sys_role where id = ?", Long.class, id) == 0L) {
            jdbc.update("insert into sys_role(id,name,type_code,create_time,delete_flag) values (?,?,?,?,?)",
                    id, name, typeCode, System.currentTimeMillis(), false);
        }
    }
}
