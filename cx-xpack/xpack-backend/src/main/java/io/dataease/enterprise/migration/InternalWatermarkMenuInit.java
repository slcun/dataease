package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalWatermarkMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;
    private final JdbcTemplate jdbc;

    public InternalWatermarkMenuInit(InternalMigrationSupport menus, JdbcTemplate jdbc) {
        this.menus = menus;
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.86");
    }

    @Override
    @Transactional
    public void execute() {
        menus.upsertSystemMenu(9015L, "watermark", "menu/system/watermark", "watermark", 11, "watermark");
        if (jdbc.queryForList("select id from visualization_watermark where id = ?", "system_default").isEmpty()) {
            String defaults = """
                    {"enable":false,"excelEnable":false,"enablePanelCustom":false,
                     "type":"userName","content":"${username}","watermark_color":"#999999",
                     "watermark_x_space":100,"watermark_y_space":100,"watermark_fontsize":20}
                    """;
            jdbc.update("insert into visualization_watermark (id, version, setting_content, create_by) values (?, ?, ?, ?)",
                    "system_default", "1.0", defaults, "admin");
        }
    }
}
