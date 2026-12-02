package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Comment;

@Getter
@Setter
@Entity
@Table(name = "sys_user")
@Comment("内部用户")
public class SysUser {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("账号")
    @Column(name = "account", nullable = false, length = 128)
    private String account;

    @Comment("名称")
    @Column(name = "name", length = 128)
    private String name;

    @Comment("邮箱")
    @Column(name = "email", length = 255)
    private String email;

    @Comment("电话前缀")
    @Column(name = "phone_prefix", length = 32)
    private String phonePrefix;

    @Comment("电话")
    @Column(name = "phone", length = 64)
    private String phone;

    @Comment("密码散列，格式 pbkdf2$iterations$salt$hash")
    @Column(name = "pwd_hash", length = 255)
    private String pwdHash;

    @Comment("钉钉 userid，用于第三方登录映射")
    @Column(name = "dingtalk_userid", length = 128)
    private String dingtalkUserid;

    @Comment("启用")
    @ColumnDefault("true")
    @Column(name = "enable", nullable = false)
    private Boolean enable = true;

    @Comment("语言")
    @Column(name = "language", length = 32)
    private String language;

    @Comment("组织ID")
    @Column(name = "oid", nullable = false)
    private Long oid;

    @Comment("创建人")
    @Column(name = "create_by")
    private Long createBy;

    @Comment("创建时间")
    @Column(name = "create_time")
    private Long createTime;

    @Comment("更新时间")
    @Column(name = "update_time")
    private Long updateTime;

    @Comment("删除标记")
    @ColumnDefault("false")
    @Column(name = "delete_flag", nullable = false)
    private Boolean deleteFlag = false;
}
