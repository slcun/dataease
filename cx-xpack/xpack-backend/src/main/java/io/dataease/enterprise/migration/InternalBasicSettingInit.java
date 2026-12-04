package io.dataease.enterprise.migration;

import io.dataease.constant.XpackSettingConstants;
import io.dataease.initSql.Version;
import io.dataease.utils.IDUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 补齐 X-Pack 系统参数在 core_sys_setting 中的种子行。
 * 上游 core 只初始化社区版参数；登录、第三方平台、日志保留、告警、电子表格等
 * 参数由企业版提供。缺失时后端虽有兜底值，但页面不会显示这些配置项。
 */
@Component
public class InternalBasicSettingInit implements EnterpriseSqlBlock {
    private final JdbcTemplate jdbc;

    public InternalBasicSettingInit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Version getVersion() {
        return new Version("2.80");
    }

    @Override
    @Transactional
    public void execute() {
        Map<String, String> defaults = new LinkedHashMap<>();
        // 日志清理、阈值告警、填报和电子表格尚未接入对应的运行逻辑，先保留配置。
        // 嵌入导出模式会被上游读取，但 CX 只读嵌入会话目前不授予导出权限。
        defaults.put(XpackSettingConstants.LOG_LIVE_TIME, "30");
        defaults.put(XpackSettingConstants.THRESHOLD_LOG_LIVE_TIME, "30");
        defaults.put(XpackSettingConstants.DATA_FILLING_LOG_LIVE_TIME, "30");
        defaults.put(XpackSettingConstants.EMBEDDED_EXPORT_MODE, "sync");
        defaults.put(XpackSettingConstants.THRESHOLD_LIMIT, "5");
        defaults.put(XpackSettingConstants.SPREADSHEET_QUERY_LIMIT,
                Long.toString(XpackSettingConstants.DEFAULT_SPREADSHEET_QUERY_LIMIT));
        // 登录页默认方式仍由上游 defaultLogin() 返回固定值；CX 本地登录尚未读取
        // 初始密码、密码有效期、密码策略和失败次数限制。这里仅提供配置存储。
        defaults.put(XpackSettingConstants.DIP, "false");
        defaults.put(XpackSettingConstants.PVP, "0");
        defaults.put("basic.pwdStrategy", "false");
        defaults.put(XpackSettingConstants.DEFAULT_LOGIN, "0");
        defaults.put(XpackSettingConstants.LOGIN_LIMIT, "false");
        defaults.put(XpackSettingConstants.LOGIN_LIMIT_RATE, "5");
        defaults.put(XpackSettingConstants.LOGIN_LIMIT_TIME, "5");
        // CX 钉钉首次开户读取这三项设置。默认关闭自动开户，已有绑定账号继续登录。
        defaults.put(XpackSettingConstants.AUTO_CREATE_USER, "false");
        defaults.put(XpackSettingConstants.PLATFORM_OID, "");
        defaults.put(XpackSettingConstants.PLATFORM_RID, "");

        int sort = 17;
        for (Map.Entry<String, String> entry : defaults.entrySet()) {
            String key = entry.getKey();
            if (jdbc.queryForObject("select count(*) from core_sys_setting where pkey = ?", Long.class, key) == 0L) {
                jdbc.update("insert into core_sys_setting(id,pkey,pval,type,sort) values (?,?,?,?,?)",
                        IDUtils.snowID(), key, entry.getValue(), "text", sort);
            }
            sort++;
        }
    }
}
