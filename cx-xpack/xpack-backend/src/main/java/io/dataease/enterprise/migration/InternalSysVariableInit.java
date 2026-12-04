package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.system.dao.auto.entity.SysVariable;
import io.dataease.system.dao.auto.entity.SysVariableUserValue;
import io.dataease.system.dao.auto.entity.SysVariableValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 系统变量表与「系统设置 → 系统变量」菜单入口。 */
@Component
public class InternalSysVariableInit implements EnterpriseSqlBlock {

    private final InternalMigrationSupport migrations;

    public InternalSysVariableInit(InternalMigrationSupport migrations) {
        this.migrations = migrations;
    }

    @Override
    public Version getVersion() {
        // 2.81 曾与素材库重复。使用独立版本补齐已升级实例。
        return new Version("2.85");
    }

    @Override
    @Transactional
    public void execute() {
        migrations.createTable(SysVariable.class);
        migrations.createTable(SysVariableValue.class);
        migrations.createTable(SysVariableUserValue.class);
        migrations.createIndex("sys_variable_value", "idx_sys_variable_value_var", "sys_variable_id", false);
        migrations.createIndex("sys_variable_user_value", "idx_sys_variable_user_uid", "user_id", false);
        migrations.createIndex("sys_variable_user_value", "idx_sys_variable_user_var", "variable_id", false);
        migrations.recoverSystemMenu(9010L, 9014L, "sys_variable", "menu/setting/variable", "variable", 9, "variable");
    }
}
