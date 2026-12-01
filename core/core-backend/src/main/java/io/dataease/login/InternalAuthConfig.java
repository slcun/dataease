package io.dataease.login;

import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 内部登录 JWT 密钥来源：优先数据库（迁移生成），其次启动参数。 */
@Component("internalAuthConfig")
public class InternalAuthConfig {

    public static final String SECRET_KEY = "internal.auth.tokenSecret";

    private final JdbcTemplate jdbc;
    private final Environment environment;

    public InternalAuthConfig(JdbcTemplate jdbc, Environment environment) {
        this.jdbc = jdbc;
        this.environment = environment;
    }

    public String tokenSecret() {
        String configured = environment.getProperty("internal.auth.token-secret");
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        try {
            String stored = jdbc.queryForObject(
                    "select pval from core_sys_setting where pkey = ?", String.class, SECRET_KEY);
            if (stored != null && !stored.isBlank()) {
                return stored;
            }
        } catch (Exception ignored) {
            // 迁移尚未执行时回退到下面的 fail-fast 检查。
        }
        throw new IllegalStateException("缺少内部登录 JWT 密钥，请配置 internal.auth.token-secret 或检查迁移 " +
                "InternalUserInit(2.70) 是否成功写入 core_sys_setting");
    }
}
