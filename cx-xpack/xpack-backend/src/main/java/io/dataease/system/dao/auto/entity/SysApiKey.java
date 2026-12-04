package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** 系统 API Key：accessKey 用于标识，accessSecret 用于 JWT 与 AES 签名。 */
@Getter
@Setter
@Entity
@Table(name = "sys_api_key")
public class SysApiKey {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "uid", nullable = false)
    private Long uid;

    @Column(name = "access_key", nullable = false, length = 128)
    private String accessKey;

    @Column(name = "access_secret", nullable = false, length = 128)
    private String accessSecret;

    @Column(name = "enable", nullable = false)
    private Boolean enable = true;

    @Column(name = "create_time", nullable = false)
    private Long createTime;
}
