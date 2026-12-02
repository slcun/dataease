package io.dataease.enterprise.migration.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Comment;

/**
 * 上游 core_menu 表的插件自持映射，字段与 core 的 CoreMenu 保持一致，
 * 仅供 upsertSystemMenu 读写；业务菜单查询仍由 core 负责。
 */
@Getter
@Setter
@Entity(name = "InternalCoreMenu")
@Table(name = "core_menu")
@Comment("路由菜单")
public class CoreMenu {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("父ID")
    @Column(name = "pid", nullable = false)
    private Long pid;

    @Comment("类型")
    @Column(name = "type")
    private Integer type;

    @Comment("名称")
    @Column(name = "name", length = 45)
    private String name;

    @Comment("组件")
    @Column(name = "component", length = 45)
    private String component;

    @Comment("排序")
    @Column(name = "menu_sort")
    private Integer menuSort;

    @Comment("图标")
    @Column(name = "icon", length = 45)
    private String icon;

    @Comment("路径")
    @Column(name = "path", length = 45)
    private String path;

    @Comment("隐藏")
    @ColumnDefault("false")
    @Column(name = "hidden", nullable = false)
    private Boolean hidden = false;

    @Comment("是否内部")
    @ColumnDefault("true")
    @Column(name = "in_layout", nullable = false)
    private Boolean inLayout = false;

    @Comment("参与授权")
    @ColumnDefault("false")
    @Column(name = "auth", nullable = false)
    private Boolean auth = false;

    @Transient
    private boolean isPlugin;
}
