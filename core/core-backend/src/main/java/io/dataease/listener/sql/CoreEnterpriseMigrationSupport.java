package io.dataease.listener.sql;

import io.dataease.enterprise.spi.EnterpriseMigrationSupport;
import io.dataease.menu.dao.auto.entity.CoreMenu;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class CoreEnterpriseMigrationSupport implements EnterpriseMigrationSupport {
    private final AiConfigurationInit schema;
    private final EntityManager entityManager;

    public CoreEnterpriseMigrationSupport(AiConfigurationInit schema, EntityManager entityManager) {
        this.schema = schema;
        this.entityManager = entityManager;
    }

    @Override
    public void createTable(Class<?> entity) {
        schema.create(entity);
    }

    @Override
    public void createIndex(String table, String name, String column, boolean unique) {
        schema.index(table, name, column, unique);
    }

    @Override
    public void upsertSystemMenu(long id, String name, String component, String path, int sort, String icon) {
        CoreMenu menu = entityManager.find(CoreMenu.class, id);
        if (menu != null) {
            if (!Objects.equals(menu.getName(), name) || !Objects.equals(menu.getComponent(), component)) {
                throw new IllegalStateException("内部菜单 ID 已被占用: " + id);
            }
            if (menu.getIcon() == null || menu.getIcon().isBlank()) {
                menu.setIcon(icon);
            }
            return;
        }
        menu = new CoreMenu();
        menu.setId(id);
        menu.setPid(15L);
        menu.setType(2);
        menu.setName(name);
        menu.setComponent(component);
        menu.setPath(path);
        menu.setMenuSort(sort);
        menu.setIcon(icon);
        menu.setAuth(true);
        menu.setHidden(false);
        menu.setInLayout(true);
        entityManager.persist(menu);
    }
}
