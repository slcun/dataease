package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalSettingsMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport migrations;

    public InternalSettingsMenuInit(InternalMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        return new Version("2.78");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.upsertSystemMenu(9001L, "sysuser", "menu/system/sysuser", "sysuser", 1, "peoples");
        migrations.upsertSystemMenu(9002L, "user", "menu/system/member", "member", 2, "org");
        migrations.upsertSystemMenu(9004L, "toolbox-log", "menu/system/log", "log", 4, "log");
        migrations.upsertSystemMenu(9007L, "appearance", "menu/setting/appearance", "appearance", 6, "appearance");
        migrations.upsertSystemMenu(9008L, "embedded", "menu/setting/embedded", "embedded", 7, "embedded");
        migrations.upsertSystemMenu(9009L, "plugin", "menu/setting/plugin", "plugin", 8, "plugin");
    }
}
