package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.i18n.DynamicI18nUtils;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

@Component
public class InternalRoleMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;

    public InternalRoleMenuInit(InternalMigrationSupport menus) {
        this.menus = menus;
    }

    @PostConstruct
    void registerMessages() {
        DynamicI18nUtils.addOrUpdate("classpath:i18n/cx_role_menu");
    }

    @Override
    public Version getVersion() {
        return new Version("2.92");
    }

    @Override
    public void execute() {
        menus.upsertSystemMenu(9020L, "cx-role-menu", "menu/system/resource-auth",
                "role-menu-permissions", 7, "auth");
    }
}
