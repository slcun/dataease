package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InternalApiDocMenuInit implements EnterpriseSqlBlock {
    private final InternalMigrationSupport menus;

    public InternalApiDocMenuInit(InternalMigrationSupport menus) {
        this.menus = menus;
    }

    @Override
    public Version getVersion() {
        return new Version("2.83");
    }

    @Override
    @Transactional
    public void execute() {
        // The API Key page opens this standalone route. The existing page checks the login session.
        menus.upsertHiddenPage(9012L, "apidoc", "menu/apidoc", "/apidoc");
    }
}
