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
@Table(name = "sys_resource_permission")
@Comment("内部资源可见性授权")
public class SysResourcePermission {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("角色ID")
    @Column(name = "role_id", nullable = false)
    private Long roleId;

    @Comment("资源ID")
    @Column(name = "resource_id", nullable = false)
    private Long resourceId;

    @Comment("资源类型，取 BusiResourceEnum 权重")
    @Column(name = "resource_type", nullable = false)
    private Integer resourceType;
}
