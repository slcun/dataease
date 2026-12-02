package io.dataease.enterprise.migration;

import io.dataease.initSql.Version;
import io.dataease.utils.IDUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 钉钉登录配置种子：默认关闭，由管理员在设置页填写 appKey/appSecret 后开启。 */
@Component
public class InternalDingtalkInit implements EnterpriseSqlBlock {

    private static final String KEY = "internal.dingtalk.settings";

    private final JdbcTemplate jdbc;

    public InternalDingtalkInit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.71");
    }

    @Override
    public void execute() {
        if (jdbc.queryForObject("select count(*) from core_sys_setting where pkey = ?", Long.class, KEY) == 0L) {
            jdbc.update("insert into core_sys_setting(id,pkey,pval,type,sort) values (?,?,?,?,?)",
                    IDUtils.snowID(), KEY,
                    "{\"enable\":false,\"valid\":false,\"appKey\":\"\",\"appSecret\":\"\",\"callBack\":\"\"}",
                    "json", 0);
        }
    }
}
