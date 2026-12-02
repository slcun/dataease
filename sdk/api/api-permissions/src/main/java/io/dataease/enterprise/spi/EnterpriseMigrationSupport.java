package io.dataease.enterprise.spi;

public interface EnterpriseMigrationSupport {
    void createTable(Class<?> entity);

    void createIndex(String table, String name, String column, boolean unique);

    void upsertSystemMenu(long id, String name, String component, String path, int sort, String icon);
}
