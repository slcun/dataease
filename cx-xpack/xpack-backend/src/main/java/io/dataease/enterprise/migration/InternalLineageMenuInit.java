package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalLineageMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport migrations;

    public InternalLineageMenuInit(InternalMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        return new Version("2.77");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.upsertMenu(9006L, 30L, "association", "menu/system/association", "association", 3, "association");
    }
}
