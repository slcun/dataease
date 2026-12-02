package io.dataease.enterprise.migration;

import io.dataease.enterprise.spi.EnterpriseMigrationSupport;
import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalMenuInit implements EnterpriseSqlBlock {
    private final EnterpriseMigrationSupport migrations;

    public InternalMenuInit(EnterpriseMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        return new Version("2.75");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.upsertSystemMenu(9001L, "sysuser", "menu/system/sysuser", "sysuser", 1, "icon_member_filled");
        migrations.upsertSystemMenu(9002L, "user", "menu/system/member", "member", 2, "icon_member-add_outlined");
        migrations.upsertSystemMenu(9003L, "auth", "menu/system/resource-auth", "resource-auth", 3, "auth");
        migrations.upsertSystemMenu(9004L, "toolbox-log", "menu/system/log", "log", 4, "toolbox-log");
        migrations.upsertSystemMenu(9005L, "platform", "menu/setting/platform", "platform", 5, "platform");
    }
}
