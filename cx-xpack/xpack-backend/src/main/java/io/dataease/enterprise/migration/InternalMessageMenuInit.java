package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalMessageMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;

    public InternalMessageMenuInit(InternalMigrationSupport menus) {
        this.menus = menus;
    }

    @Override
    public Version getVersion() {
        return new Version("2.89");
    }

    @Override
    @Transactional
    public void execute() {
        menus.upsertHiddenPage(9017L, "msg", "Layout", "/msg");
        menus.upsertMenu(9018L, 9017L, "msg-fill", "/menu/data/data-filling/fill/MsgFillTable",
                "msg-fill", 1, "msg-fill");
    }
}
