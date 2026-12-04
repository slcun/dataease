package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalRoleMenuRemoval implements EnterpriseSqlBlock {
    private final JdbcTemplate jdbc;

    public InternalRoleMenuRemoval(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.93");
    }

    @Override
    @Transactional
    public void execute() {
        jdbc.update("delete from core_menu where id = ? and name = ? and component = ? and path = ?",
                9020L, "cx-role-menu", "menu/system/resource-auth", "role-menu-permissions");
    }
}
