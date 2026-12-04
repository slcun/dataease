package io.dataease.xpack.server;

import io.dataease.api.permissions.auth.api.InteractiveAuthApi;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.license.bo.F2CLicResult;
import io.dataease.license.manage.F2CLicManage;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.result.PageResult;
import io.dataease.system.manage.InternalManagementAccess;
import jakarta.annotation.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 调用记录列表端点（cx-xpack 自研，管理员可见）。
 *
 * <p>详情端点沿用 core 的 AiAuditApi GET /ai/audit/{executionId}；这里不 implements 该接口，
 * 避免与 core 的 AiAuditServer 路由冲突。只读取审计执行表，不返回请求/响应体等大字段。</p>
 */
@RestController
@RequestMapping("/ai/audit")
public class InternalAiAuditServer {

    private static final String FIELDS =
            "id, task_id, feature, model_identifier, actor_id, status, started_at, finished_at, "
                    + "incomplete, retention_expires_at";

    @Resource
    private JdbcTemplate jdbc;

    @Resource
    private InternalManagementAccess access;

    @Resource
    private InteractiveAuthApi authorization;

    @Resource
    private F2CLicManage licenses;

    @PostMapping("/pager/{current}/{size}")
    public PageResult<AuditRowVO> pager(@PathVariable int current, @PathVariable int size,
                                        @RequestBody(required = false) AuditQuery query) {
        AuditScope scope = auditScope();
        if (current < 1 || size < 1 || size > 100) {
            throw io.dataease.exception.DEException.of(
                    io.dataease.exception.ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        AuditQuery q = query == null ? new AuditQuery() : query;
        StringBuilder where = new StringBuilder(" where 1=1");
        List<Object> args = new ArrayList<>();
        where.append(" and (finished_at is null or retention_expires_at is null or retention_expires_at > ?)");
        args.add(System.currentTimeMillis());
        if (scope.global() && scope.defaultOrganization()) {
            where.append(" and (organization_id is null or organization_id = ?)");
            args.add(1L);
        } else if (scope.global()) {
            where.append(" and organization_id is null");
        } else {
            where.append(" and organization_id = ?");
            args.add(1L);
        }
        appendEq(where, args, "status", q.getStatus());
        appendLike(where, args, "feature", q.getFeature());
        appendEq(where, args, "actor_id", q.getActorId());
        if (q.getStartTime() != null) {
            where.append(" and started_at >= ?");
            args.add(q.getStartTime());
        }
        if (q.getEndTime() != null) {
            where.append(" and started_at <= ?");
            args.add(q.getEndTime());
        }
        if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
            String kw = "%" + q.getKeyword().trim() + "%";
            where.append(" and (id like ? or task_id like ? or model_identifier like ?)");
            args.add(kw); args.add(kw); args.add(kw);
        }
        String table = "core_ai_audit_execution" + where;
        Long total = jdbc.queryForObject("select count(*) from " + table, Long.class, args.toArray());
        PageRequest pageable = PageRequest.of(current - 1, size);
        if (total == null || pageable.getOffset() >= total) {
            verifyScope(scope);
            return new PageResult<>(List.of(), total == null ? 0L : total, pageable);
        }
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageable.getOffset());
        pageArgs.add(pageable.getOffset() + size);
        // 用窗口函数分页，兼容 MySQL / PostgreSQL / 达梦（与 InternalMaterialServer 一致）。
        List<AuditRowVO> rows = jdbc.query(
                "select " + FIELDS + " from (select " + FIELDS
                        + ", row_number() over (order by started_at desc, id desc) as audit_rank"
                        + " from core_ai_audit_execution" + where + ") ranked"
                        + " where audit_rank > ? and audit_rank <= ? order by audit_rank",
                (rs, n) -> {
                    AuditRowVO vo = new AuditRowVO();
                    vo.setExecutionId(rs.getString(1));
                    vo.setTaskId(rs.getString(2));
                    vo.setFeature(rs.getString(3));
                    vo.setModelIdentifier(rs.getString(4));
                    vo.setActorId(rs.getLong(5));
                    vo.setStatus(rs.getString(6));
                    vo.setStartedAt(rs.getLong(7));
                    vo.setFinishedAt(rs.getObject(8, Long.class));
                    vo.setIncomplete(rs.getObject(9, Boolean.class));
                    vo.setRetentionExpiresAt(rs.getObject(10, Long.class));
                    return vo;
                }, pageArgs.toArray());
        verifyScope(scope);
        return new PageResult<>(rows, total, pageable);
    }

    private AuditScope auditScope() {
        access.requireAdministrator();
        Long actor = V3UserUtil.getUid();
        if (V3UserUtil.getLink() != null || V3UserUtil.getProxy().isProxy()) throw forbidden();
        var license = licenses.validate();
        if (license == null || license.getStatus() == null) throw forbidden();
        if (license.getStatus() != F2CLicResult.Status.valid) {
            if (!Long.valueOf(1L).equals(actor)
                    || !Boolean.TRUE.equals(authorization.checkAiCommunityAllowed(actor))) throw forbidden();
            return new AuditScope(true, false);
        }
        Long currentOrg = Long.valueOf(1L).equals(actor) ? null : 1L;
        if (!Boolean.TRUE.equals(authorization.checkAiAllowed(actor, currentOrg, null, false))) throw forbidden();
        boolean global = Boolean.TRUE.equals(authorization.checkAiAuditAccess(actor, currentOrg, null, null));
        boolean org = Boolean.TRUE.equals(authorization.checkAiAuditAccess(actor, currentOrg, null, 1L));
        if (!global && !org) throw forbidden();
        return new AuditScope(global, org);
    }

    private void verifyScope(AuditScope scope) {
        if (!scope.equals(auditScope())) throw forbidden();
    }

    private DEException forbidden() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    private record AuditScope(boolean global, boolean defaultOrganization) { }

    private static void appendEq(StringBuilder where, List<Object> args, String column, Object value) {
        if (value != null) {
            where.append(" and ").append(column).append(" = ?");
            args.add(value);
        }
    }

    private static void appendLike(StringBuilder where, List<Object> args, String column, String value) {
        if (value != null && !value.isBlank()) {
            where.append(" and ").append(column).append(" like ?");
            args.add("%" + value.trim() + "%");
        }
    }
}
