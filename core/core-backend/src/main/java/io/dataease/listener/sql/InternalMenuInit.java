package io.dataease.listener.sql;

import io.dataease.initSql.Version;
import io.dataease.menu.dao.auto.entity.CoreMenu;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

/** 内部功能菜单入口：用户、角色、资源授权、操作日志，挂在系统设置分组下。 */
@Component
public class InternalMenuInit implements CoreSqlBlock {

    private final EntityManager em;
    private final TransactionTemplate tx;

    public InternalMenuInit(EntityManager em, PlatformTransactionManager manager) {
        this.em = em;
        this.tx = new TransactionTemplate(manager);
    }

    @Override
    public Version getVersion() {
        return new Version("2.75");
    }

    @Override
    public void execute() {
        tx.executeWithoutResult(status -> {
            create(9001L, "sysuser", "menu/system/sysuser", "sysuser", 1, "icon_member_filled");
            create(9002L, "user", "menu/system/member", "member", 2, "icon_member-add_outlined");
            create(9003L, "auth", "menu/system/resource-auth", "resource-auth", 3, "auth");
            create(9004L, "toolbox-log", "menu/system/log", "log", 4, "toolbox-log");
            create(9005L, "platform", "menu/setting/platform", "platform", 5, "platform");
            em.flush();
        });
    }

    private void create(long id, String name, String component, String path, int sort, String icon) {
        CoreMenu menu = em.find(CoreMenu.class, id);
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
        em.persist(menu);
    }
}
