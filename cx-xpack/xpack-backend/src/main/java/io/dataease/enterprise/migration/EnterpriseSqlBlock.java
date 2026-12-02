package io.dataease.enterprise.migration;

import io.dataease.initSql.SqlBlock;

interface EnterpriseSqlBlock extends SqlBlock {
    @Override
    default String getVersionGroup() {
        return "2";
    }
}
