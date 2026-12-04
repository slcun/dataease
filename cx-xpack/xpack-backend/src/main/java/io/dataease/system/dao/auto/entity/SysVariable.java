package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** 系统变量定义，与 SDK 的 SysVariableDto 字段对应。 */
@Getter
@Setter
@Entity
@Table(name = "sys_variable")
public class SysVariable {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    /** text / num / time */
    @Column(name = "type", nullable = false, length = 16)
    private String type;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "min_val")
    private Long min;

    @Column(name = "max_val")
    private Long max;

    @Column(name = "start_time", length = 32)
    private String startTime;

    @Column(name = "end_time", length = 32)
    private String endTime;

    @Column(name = "root", nullable = false)
    private Boolean root = false;

    @Column(name = "disabled", nullable = false)
    private Boolean disabled = false;
}
