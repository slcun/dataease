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
public class InternalMaterialInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport schema;
    private final JdbcTemplate jdbc;

    public InternalMaterialInit(InternalMigrationSupport schema, JdbcTemplate jdbc) {
        this.schema = schema;
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        // 2.81 曾与系统变量重复。重新检查已存在的表和菜单，补齐被跳过的迁移。
        return new Version("2.84");
    }

    @Override
    @Transactional
    public void execute() {
        schema.createTable(Category.class);
        schema.createTable(Asset.class);
        schema.createIndex("cx_material_asset", "idx_cx_material_category", "category_id", false);
        if (jdbc.queryForList("select id from cx_material_category where id = 0").isEmpty()) {
            jdbc.update("insert into cx_material_category (id, name) values (0, ?)", "Uncategorized");
        }
        schema.recoverSystemMenu(9010L, 9013L, "material", "menu/system/material", "material", 9, "img");
    }

    @Table(name = "cx_material_category")
    static class Category {
        @Id @Column(name = "id") Long id;
        @Column(name = "name", nullable = false) String name;
    }

    @Table(name = "cx_material_asset")
    static class Asset {
        @Id @Column(name = "id") Long id;
        @Column(name = "name", nullable = false) String name;
        @Column(name = "format", length = 8, nullable = false) String format;
        @Column(name = "byte_size", nullable = false) Long byteSize;
        @Column(name = "category_id", nullable = false) Long categoryId;
        @Column(name = "retired", nullable = false) Boolean retired;
        @JdbcTypeCode(SqlTypes.LONG32VARBINARY)
        @Column(name = "image_bytes", nullable = false) byte[] imageBytes;
    }
}
