package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.system.manage.InternalAccessPolicyServer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalDelegationMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;

    public InternalDelegationMenuInit(InternalMigrationSupport menus) {
        this.menus = menus;
    }

    @Override
    public Version getVersion() {
        return new Version("2.90");
    }

    @Override
    @Transactional
    public void execute() {
        menus.upsertMenu(InternalAccessPolicyServer.DELEGATION_MENU, 0L, "auth",
                "menu/system/resource-auth", "/resource-authorization", 6, "auth");
    }
}
