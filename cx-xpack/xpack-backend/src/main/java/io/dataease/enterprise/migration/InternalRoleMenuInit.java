package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Component;

@Component
public class InternalRoleMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;

    public InternalRoleMenuInit(InternalMigrationSupport menus) {
        this.menus = menus;
    }

    @Override
    public Version getVersion() {
        return new Version("2.92");
    }

    @Override
    @Transactional
    public void execute() {
        menus.upsertSystemMenu(9020L, "cx-role-menu", "menu/system/resource-auth",
                "role-menu-permissions", 7, "auth");
    }
}
