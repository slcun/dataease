package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 把已存在的 9003「权限配置」菜单从自研简化页面切换到上游官方页面组件。
 * upsertSystemMenu 对已存在菜单只更新 icon，不更新 component/path，因此这里直接更新记录。
 */
@Component
public class InternalAuthMenuInit implements EnterpriseSqlBlock {

    private final JdbcTemplate jdbc;

    public InternalAuthMenuInit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.91");
    }

    @Override
    @Transactional
    public void execute() {
        jdbc.update("update core_menu set name = ?, component = ?, path = ? where id = ?",
                "auth", "menu/system/auth", "auth", 9003L);
    }
}
