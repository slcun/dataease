package io.dataease.listener.sql;

import io.dataease.initSql.Version;
import io.dataease.login.InternalAuthConfig;
import io.dataease.login.InternalPasswordUtils;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.utils.IDUtils;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** 内部用户体系初始迁移：建表、唯一索引、admin 种子与 JWT 密钥。 */
@Component
public class InternalUserInit implements CoreSqlBlock {

    private final AiConfigurationInit schema;
    private final JdbcTemplate jdbc;
    private final Environment environment;

    public InternalUserInit(JdbcTemplate jdbc, EntityManagerFactory factory,
                            jakarta.persistence.EntityManager em,
                            org.springframework.transaction.PlatformTransactionManager manager,
                            Environment environment) {
        this.jdbc = jdbc;
        this.environment = environment;
        this.schema = new AiConfigurationInit(jdbc, factory, em, manager);
    }

    @Override
    public Version getVersion() {
        return new Version("2.70");
    }

    @Override
    public void execute() {
        schema.create(SysUser.class);
        schema.index("sys_user", "uk_sys_user_account", "account", true);
        schema.index("sys_user", "idx_sys_user_dingtalk", "dingtalk_userid", false);
        seedSetting(InternalAuthConfig.SECRET_KEY, UUID.randomUUID().toString() + UUID.randomUUID());
        if (jdbc.queryForObject("select count(*) from sys_user where account = 'admin'", Long.class) == 0L) {
            jdbc.update("insert into sys_user(id,account,name,pwd_hash,enable,language,oid,create_time,delete_flag) "
                            + "values (?,?,?,?,?,?,?,?,?)",
                    IDUtils.snowID(), "admin", "管理员",
                    InternalPasswordUtils.hash(adminPassword()), true, "zh-CN", 1L,
                    System.currentTimeMillis(), false);
        }
    }

    private void seedSetting(String key, String value) {
        if (jdbc.queryForObject("select count(*) from core_sys_setting where pkey = ?", Long.class, key) == 0L) {
            jdbc.update("insert into core_sys_setting(id,pkey,pval,type,sort) values (?,?,?,?,?)",
                    IDUtils.snowID(), key, value, "string", 0);
        }
    }

    private String adminPassword() {
        String pwd = environment.getProperty("internal.admin-password");
        if (pwd == null || pwd.isBlank()) pwd = environment.getProperty("internal.default-pwd");
        if (pwd == null || pwd.isBlank()) pwd = environment.getProperty("dataease.default-pwd");
        if (pwd == null || pwd.isBlank()) {
            pwd = UUID.randomUUID().toString();
            seedSetting("internal.admin.initialPassword", pwd);
        }
        return pwd;
    }
}
