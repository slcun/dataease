package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Comment;

@Getter
@Setter
@Entity
@Table(name = "sys_user_role")
@Comment("用户角色关联")
public class SysUserRole {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("用户ID")
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Comment("角色ID")
    @Column(name = "role_id", nullable = false)
    private Long roleId;
}
