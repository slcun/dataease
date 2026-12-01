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
@Table(name = "sys_role")
@Comment("内部角色")
public class SysRole {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("角色名称")
    @Column(name = "name", nullable = false, length = 128)
    private String name;

    @Comment("角色类型")
    @Column(name = "type_code")
    private Integer typeCode;

    @Comment("说明")
    @Column(name = "description", length = 255)
    private String description;

    @Comment("创建时间")
    @Column(name = "create_time")
    private Long createTime;

    @Comment("删除标记")
    @ColumnDefault("false")
    @Column(name = "delete_flag", nullable = false)
    private Boolean deleteFlag = false;
}
