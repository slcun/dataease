package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * 系统变量可选值。文本变量的可选值逐行存储；数值与日期变量的范围写 begin/end。
 * 列名避开 BEGIN/END 等方言关键字。
 */
@Getter
@Setter
@Entity
@Table(name = "sys_variable_value")
public class SysVariableValue {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "sys_variable_id", nullable = false)
    private Long sysVariableId;

    @Column(name = "value", length = 255)
    private String value;

    @Column(name = "value_desc", length = 255)
    private String valueDesc;

    @Column(name = "begin_time", length = 32)
    private String begin;

    @Column(name = "end_time", length = 32)
    private String end;
}
