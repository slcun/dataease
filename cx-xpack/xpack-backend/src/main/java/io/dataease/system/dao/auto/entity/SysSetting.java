package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Comment;

/**
 * 内部设置存储，映射上游 core_sys_setting 表。字段与 core 的 CoreSysSetting
 * 保持一致：pval 为 MEDIUMTEXT 长度，主键为手工 snowID（不配 @GeneratedValue），
 * 与已注入该表的种子数据共存。
 */
@Getter
@Setter
@Comment("系统设置表")
@Entity
@Table(name = "core_sys_setting")
public class SysSetting {

    @Id
    @Comment("ID")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("键")
    @Column(name = "pkey", nullable = false)
    private String pkey;

    @Comment("值")
    @Column(name = "pval", nullable = false, length = 16777216)
    private String pval;

    @Comment("类型")
    @Column(name = "type", nullable = false)
    private String type;

    @Comment("顺序")
    @Column(name = "sort", nullable = false)
    private Integer sort;
}
