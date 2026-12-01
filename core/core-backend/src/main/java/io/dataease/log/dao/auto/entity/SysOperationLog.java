package io.dataease.log.dao.auto.entity;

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
@Table(name = "sys_operation_log")
@Comment("内部操作日志")
public class SysOperationLog {

    @Id
    @Comment("主键")
    @Column(name = "id", nullable = false)
    private Long id;

    @Comment("操作人ID")
    @Column(name = "uid")
    private Long uid;

    @Comment("操作人名称")
    @Column(name = "name", length = 128)
    private String name;

    @Comment("操作类型，取 LogOT 权重")
    @Column(name = "operation", nullable = false)
    private Integer operation;

    @Comment("操作详情")
    @Column(name = "op_detail", length = 2000)
    private String opDetail;

    @Comment("客户端IP")
    @Column(name = "ip", length = 64)
    private String ip;

    @Comment("是否成功")
    @Column(name = "success", nullable = false)
    private Boolean success = true;

    @Comment("失败信息")
    @Column(name = "msg", length = 2000)
    private String msg;

    @Comment("操作时间")
    @Column(name = "time", nullable = false)
    private Long time;
}
