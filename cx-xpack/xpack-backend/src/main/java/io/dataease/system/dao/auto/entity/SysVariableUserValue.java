package io.dataease.system.dao.auto.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** 用户变量配置：为每个用户保存每个变量的取值。 */
@Getter
@Setter
@Entity
@Table(name = "sys_variable_user_value")
public class SysVariableUserValue {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "variable_id", nullable = false)
    private Long variableId;

    /** 数值/日期变量的单值 */
    @Column(name = "variable_value", length = 255)
    private String variableValue;

    /** 文本变量选中的可选值 ID，逗号分隔 */
    @Column(name = "variable_value_ids", length = 4096)
    private String variableValueIds;

    /** 文本变量单选时的可选值 ID */
    @Column(name = "variable_value_id")
    private Long variableValueId;
}
