package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import io.dataease.enterprise.spi.EnterpriseMigrationSupport;
import org.springframework.stereotype.Component;

/** 内部操作日志表迁移。 */
@Component
public class InternalLogInit implements EnterpriseSqlBlock {

    private final EnterpriseMigrationSupport schema;

    public InternalLogInit(EnterpriseMigrationSupport schema) {
        this.schema = schema;
    }

    @Override
    public Version getVersion() {
        return new Version("2.73");
    }

    @Override
    public void execute() {
        schema.createTable(SysOperationLog.class);
        schema.createIndex("sys_operation_log", "idx_sys_operation_log_time", "time", false);
    }
}
