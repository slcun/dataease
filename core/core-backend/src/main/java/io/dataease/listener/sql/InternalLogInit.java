package io.dataease.listener.sql;

import io.dataease.initSql.Version;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 内部操作日志表迁移。 */
@Component
public class InternalLogInit implements CoreSqlBlock {

    private final AiConfigurationInit schema;

    public InternalLogInit(JdbcTemplate jdbc, EntityManagerFactory factory,
                           jakarta.persistence.EntityManager em,
                           org.springframework.transaction.PlatformTransactionManager manager) {
        this.schema = new AiConfigurationInit(jdbc, factory, em, manager);
    }

    @Override
    public Version getVersion() {
        return new Version("2.73");
    }

    @Override
    public void execute() {
        schema.create(SysOperationLog.class);
        schema.index("sys_operation_log", "idx_sys_operation_log_time", "time", false);
    }
}
