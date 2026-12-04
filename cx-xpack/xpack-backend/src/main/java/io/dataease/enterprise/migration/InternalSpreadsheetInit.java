package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalSpreadsheetInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport schema;
    private final JdbcTemplate jdbc;

    public InternalSpreadsheetInit(InternalMigrationSupport schema, JdbcTemplate jdbc) {
        this.schema = schema;
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.88");
    }

    @Override
    @Transactional
    public void execute() {
        schema.createTable(Sheet.class);
        schema.createIndex("cx_spreadsheet", "idx_cx_spreadsheet_pid", "pid", false);
        if (jdbc.queryForList("select id from cx_spreadsheet where id = 0").isEmpty()) {
            jdbc.update("insert into cx_spreadsheet(id,pid,name,node_type,revision,created_by,created_at,updated_by,updated_at)"
                    + " values (0,-1,'root','folder',0,1,0,1,0)");
        }
        schema.upsertMenu(100L, 0L, "spreadsheet", "menu/spreadsheet", "/spreadsheet", 5, "icon_spreadsheet");
        schema.upsertHiddenPage(9016L, "spreadsheet-editor", "/menu/spreadsheet/editor", "/spreadsheet-editor");
    }

    @Table(name = "cx_spreadsheet")
    static class Sheet {
        @Id @Column(name = "id") Long id;
        @Column(name = "pid", nullable = false) Long pid;
        @Column(name = "name", length = 128, nullable = false) String name;
        @Column(name = "node_type", length = 8, nullable = false) String nodeType;
        @Column(name = "revision", nullable = false) Integer revision;
        @Column(name = "created_by", nullable = false) Long createdBy;
        @Column(name = "created_at", nullable = false) Long createdAt;
        @Column(name = "updated_by", nullable = false) Long updatedBy;
        @Column(name = "updated_at", nullable = false) Long updatedAt;
        @Column(name = "remark", length = 1000) String remark;
        @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(name = "draft_data") String draftData;
        @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(name = "published_data") String publishedData;
        @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(name = "draft_params") String draftParams;
        @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(name = "published_params") String publishedParams;
        @Column(name = "params_dirty") Boolean paramsDirty;
        @Column(name = "published_revision") Integer publishedRevision;
    }
}
