package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.system.dao.auto.entity.SysApiKey;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 系统 API Key 表。 */
@Component
public class InternalApiKeyInit implements EnterpriseSqlBlock {

    private final InternalMigrationSupport migrations;

    public InternalApiKeyInit(InternalMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        return new Version("2.82");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.createTable(SysApiKey.class);
        migrations.createIndex("sys_api_key", "idx_sys_api_key_uid", "uid", false);
        migrations.createIndex("sys_api_key", "idx_sys_api_key_access", "access_key", true);
    }
}
