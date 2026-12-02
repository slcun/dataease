package io.dataease.enterprise.migration;


import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport migrations;

    public InternalMenuInit(InternalMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        return new Version("2.75");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.upsertSystemMenu(9001L, "sysuser", "menu/system/sysuser", "sysuser", 1, "peoples");
        migrations.upsertSystemMenu(9002L, "user", "menu/system/member", "member", 2, "org");
        migrations.upsertSystemMenu(9003L, "auth", "menu/system/resource-auth", "resource-auth", 3, "auth");
        migrations.upsertSystemMenu(9004L, "toolbox-log", "menu/system/log", "log", 4, "log");
        migrations.upsertSystemMenu(9005L, "platform", "menu/setting/platform", "platform", 5, "platform");
    }
}
