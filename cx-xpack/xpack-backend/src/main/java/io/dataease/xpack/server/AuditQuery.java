package io.dataease.xpack.server;

import lombok.Data;

/** AI 审计执行记录的列表查询条件。空字段表示不过滤。 */
@Data
public class AuditQuery {

    private String status;

    private String feature;

    private Long actorId;

    /** 匹配 executionId / taskId / modelIdentifier */
    private String keyword;

    /** startedAt 下界（含） */
    private Long startTime;

    /** startedAt 上界（含） */
    private Long endTime;
}
