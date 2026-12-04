package io.dataease.enterprise.migration;

import io.dataease.enterprise.migration.dao.auto.entity.CoreMenu;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.engine.jdbc.Size;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 插件内部迁移支撑：建表、建索引与系统菜单写入。
 * create/index 的方言逻辑复制自 core 的 AiConfigurationInit（package-private，
 * 无法跨模块调用），使用当前 Hibernate 方言生成列类型，含 DM 达梦索引判断分支。
 * 该能力支持 ddl-auto 关闭的部署；表先于索引与种子数据建立。
 */
@Component
public class InternalMigrationSupport {

    private final JdbcTemplate jdbc;
    private final EntityManagerFactory factory;
    private final EntityManager entityManager;
    private final TransactionTemplate tx;

    public InternalMigrationSupport(JdbcTemplate jdbc, EntityManagerFactory factory,
                                    EntityManager entityManager, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.factory = factory;
        this.entityManager = entityManager;
        this.tx = tx;
    }

    public void createTable(Class<?> entity) {
        String table = entity.getAnnotation(Table.class).name();
        if (tableExists(table)) return;
        var session = factory.unwrap(SessionFactoryImplementor.class);
        var dialect = session.getJdbcServices().getDialect();
        var types = session.getTypeConfiguration().getDdlTypeRegistry();
        List<String> columns = new ArrayList<>();
        for (Class<?> type = entity; type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                Column column = field.getAnnotation(Column.class);
                if (column == null) continue;
                int code = field.getType() == Long.class ? Types.BIGINT : field.getType() == Integer.class ? Types.INTEGER
                        : field.getType() == Boolean.class ? Types.BOOLEAN : field.isAnnotationPresent(Lob.class) ? Types.CLOB
                        : field.isAnnotationPresent(JdbcTypeCode.class) ? field.getAnnotation(JdbcTypeCode.class).value()
                        : Types.VARCHAR;
                String sqlType = (code == Types.VARCHAR || code == Types.LONGVARCHAR)
                        ? types.getTypeName(code, Size.length(column.length()))
                        : types.getTypeName(code, dialect);
                columns.add(column.name() + " " + sqlType
                        + (field.isAnnotationPresent(Id.class) ? " primary key" : !column.nullable() ? " not null" : ""));
            }
        }
        jdbc.execute("create table " + table + " (" + String.join(",", columns) + ")");
    }

    public void createIndex(String table, String name, String column, boolean unique) {
        boolean exists = Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>) c -> {
            if (factory.unwrap(SessionFactoryImplementor.class).getJdbcServices().getDialect()
                    instanceof org.hibernate.dialect.DmDialect) {
                return dmIndexExists(c, table, name, column, unique);
            }
            for (String spelling : List.of(table, table.toUpperCase(Locale.ROOT))) {
                try (ResultSet indexes = c.getMetaData().getIndexInfo(c.getCatalog(), c.getSchema(), spelling, false, false)) {
                    while (indexes.next()) if (name.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) return true;
                }
            }
            return false;
        }));
        if (!exists) jdbc.execute("create " + (unique ? "unique " : "") + "index " + name + " on " + table + " (" + column + ")");
    }

    private boolean tableExists(String name) {
        return Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>) c -> {
            try (ResultSet tables = c.getMetaData().getTables(c.getCatalog(), c.getSchema(), null, new String[]{"TABLE"})) {
                while (tables.next()) if (name.equalsIgnoreCase(tables.getString("TABLE_NAME"))) return true;
            }
            return false;
        }));
    }

    private boolean dmIndexExists(Connection connection, String table, String name, String column,
                                  boolean unique) throws SQLException {
        // 达梦唯一约束的支撑索引可能使用系统名称，不能只匹配 JDBC INDEX_NAME。
        String schema = connection.getSchema();
        if (schema == null || schema.isBlank()) {
            throw new SQLException("Cannot determine current DM schema when checking index " + name);
        }
        String sql = "select count(*) from ("
                + "select i.index_name from all_indexes i join all_ind_columns c "
                + "on c.index_owner = i.owner and c.index_name = i.index_name "
                + "where i.table_owner = ? and i.table_name = ? "
                + (unique ? "and i.uniqueness = 'UNIQUE' " : "")
                + "group by i.index_name having count(*) = 1 and max(c.column_name) = ? "
                + "union all "
                + "select a.constraint_name from all_constraints a join all_cons_columns c "
                + "on c.owner = a.owner and c.constraint_name = a.constraint_name "
                + "where a.owner = ? and a.table_name = ? and a.constraint_type in ('U', 'P') "
                + "and a.status = 'ENABLED' "
                + "group by a.constraint_name having count(*) = 1 and max(c.column_name) = ?"
                + ") existing_indexes";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int offset : new int[]{0, 3}) {
                statement.setString(offset + 1, schema);
                statement.setString(offset + 2, table.toUpperCase(Locale.ROOT));
                statement.setString(offset + 3, column.toUpperCase(Locale.ROOT));
            }
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getLong(1) > 0;
            }
        }
    }

    /**
     * 写入或校验内部系统菜单。ID 已被同名同组件的菜单占用时更新图标；被其它菜单
     * 占用则终止迁移，保留原记录。
     */
    public void upsertSystemMenu(long id, String name, String component, String path, int sort, String icon) {
        upsertMenu(id, 15L, name, component, path, sort, icon);
    }

    public void upsertMenu(long id, long parent, String name, String component, String path, int sort, String icon) {
        upsertMenu(id, parent, name, component, path, sort, icon, false);
    }

    public void upsertHiddenPage(long id, String name, String component, String path) {
        upsertMenu(id, 0L, name, component, path, 0, null, true);
    }

    public void recoverSystemMenu(long oldId, long newId, String name, String component, String path,
                                  int sort, String icon) {
        CoreMenu old = entityManager.find(CoreMenu.class, oldId);
        long id = old != null && Objects.equals(old.getName(), name)
                && Objects.equals(old.getComponent(), component) ? oldId : newId;
        upsertSystemMenu(id, name, component, path, sort, icon);
    }

    private void upsertMenu(long id, long parent, String name, String component, String path, int sort,
                            String icon, boolean hiddenPage) {
        CoreMenu menu = entityManager.find(CoreMenu.class, id);
        if (menu != null) {
            if (!Objects.equals(menu.getName(), name) || !Objects.equals(menu.getComponent(), component)) {
                throw new IllegalStateException("内部菜单 ID 已被占用: " + id);
            }
            menu.setIcon(icon);
            if (hiddenPage) configureHiddenPage(menu, path);
            return;
        }
        menu = new CoreMenu();
        menu.setId(id);
        menu.setPid(parent);
        menu.setType(2);
        menu.setName(name);
        menu.setComponent(component);
        menu.setPath(path);
        menu.setMenuSort(sort);
        menu.setIcon(icon);
        menu.setAuth(true);
        menu.setHidden(false);
        menu.setInLayout(true);
        if (hiddenPage) configureHiddenPage(menu, path);
        entityManager.persist(menu);
    }

    private void configureHiddenPage(CoreMenu menu, String path) {
        menu.setPid(0L);
        menu.setPath(path);
        menu.setHidden(true);
        menu.setInLayout(false);
        menu.setAuth(false);
    }
}
