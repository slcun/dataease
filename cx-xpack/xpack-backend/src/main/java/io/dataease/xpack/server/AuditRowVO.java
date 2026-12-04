package io.dataease.xpack.server;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

/** AI 审计执行记录列表行（摘要，不含请求/响应体）。 */
@Data
public class AuditRowVO {

    private String executionId;

    private String taskId;

    private String feature;

    private String modelIdentifier;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long actorId;

    private String status;

    private Long startedAt;

    private Long finishedAt;

    private Boolean incomplete;

    private Long retentionExpiresAt;
}
