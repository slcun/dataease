package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.stereotype.Component;

@Component
public class InternalAccessPolicyInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport schema;

    public InternalAccessPolicyInit(InternalMigrationSupport schema) {
        this.schema = schema;
    }

    @Override
    public Version getVersion() {
        return new Version("2.87");
    }

    @Override
    public void execute() {
        schema.createTable(Grant.class);
        schema.createIndex("cx_access_grant", "idx_cx_access_target", "target_id", false);
        schema.createIndex("cx_access_grant", "idx_cx_access_subject", "subject_id", false);
    }

    @Table(name = "cx_access_grant")
    static class Grant {
        @Id @Column(name = "id") Long id;
        @Column(name = "subject_kind", length = 8, nullable = false) String subjectKind;
        @Column(name = "subject_id", nullable = false) Long subjectId;
        @Column(name = "target_type", nullable = false) Integer targetType;
        @Column(name = "target_id", nullable = false) Long targetId;
        @Column(name = "rights", nullable = false) Integer rights;
    }
}
