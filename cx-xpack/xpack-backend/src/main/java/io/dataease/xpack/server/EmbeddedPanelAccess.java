package io.dataease.xpack.server;

import io.dataease.api.visualization.request.DataVisualizationBaseRequest;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.constant.CommonConstants;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.extensions.view.dto.ChartViewDTO;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.utils.ServletUtils;
import io.dataease.visualization.dao.auto.mapper.EnterpriseVisualizationRepository;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.stream.Collectors;

@Aspect
@Component
public class EmbeddedPanelAccess {
    private final EnterpriseVisualizationRepository visualizations;
    private final SysUserRoleRepository roles;
    private final SysResourcePermissionRepository grants;
    private final JdbcTemplate jdbc;

    public EmbeddedPanelAccess(EnterpriseVisualizationRepository visualizations, SysUserRoleRepository roles,
                               SysResourcePermissionRepository grants, JdbcTemplate jdbc) {
        this.visualizations = visualizations;
        this.roles = roles;
        this.grants = grants;
        this.jdbc = jdbc;
    }

    boolean canReadPanel(Long uid, Long panelId) {
        return visualizations.findById(panelId)
                .filter(panel -> "dashboard".equals(panel.getType()) && !"folder".equals(panel.getNodeType())
                        && !Boolean.TRUE.equals(panel.getDeleteFlag()))
                .filter(panel -> Objects.equals(panel.getStatus(), CommonConstants.DV_STATUS.PUBLISHED)
                        || Objects.equals(panel.getStatus(), CommonConstants.DV_STATUS.SAVED_UNPUBLISHED))
                .isPresent() && canRead(uid, panelId, BusiResourceEnum.PANEL);
    }

    @Before("execution(* io.dataease.visualization.server.DataVisualizationServer.findById(..)) && args(request)")
    public void checkPreview(DataVisualizationBaseRequest request) {
        Scope scope = scope();
        if (scope == null) return;
        if (!scope.panelId().equals(request.getId())) throw denied();
        request.setBusiFlag("dashboard");
        request.setResourceTable("core");
        request.setSource("main");
        request.setTaskId(null);
        request.setReportId(null);
    }

    @Before("execution(* io.dataease.chart.server.ChartDataServer.getData(..)) && args(view)")
    public void checkChart(ChartViewDTO view) {
        Scope scope = scope();
        if (scope == null) return;
        if (view.getId() == null || view.getTableId() == null
                || !scope.panelId().equals(view.getSceneId())
                || Boolean.TRUE.equals(view.getIsExcelExport())
                || CommonConstants.VIEW_DATA_FROM.TEMPLATE.equalsIgnoreCase(view.getDataFrom())) {
            throw denied();
        }
        Integer matching = jdbc.queryForObject(
                "select count(*) from core_chart_view where id = ? and scene_id = ? and table_id = ?",
                Integer.class, view.getId(), scope.panelId(), view.getTableId());
        if (!Integer.valueOf(1).equals(matching) || !canRead(scope.uid(), view.getTableId(), BusiResourceEnum.DATASET)) {
            throw denied();
        }
    }

    private boolean canRead(Long uid, Long resource, BusiResourceEnum type) {
        var roleIds = roles.findByUserId(uid).stream().map(SysUserRole::getRoleId).collect(Collectors.toSet());
        return grants.findByResourceIdAndResourceType(resource, type.getFlag()).stream()
                .anyMatch(grant -> roleIds.contains(grant.getRoleId()));
    }

    private Scope scope() {
        var request = ServletUtils.request();
        if (request == null || !ServletUtils.isEmbeddedRequest()) return null;
        Object scope = request.getAttribute(EmbeddedControlAuthenticationFilter.PANEL_SCOPE);
        if (scope instanceof Scope panel) return panel;
        throw denied();
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    record Scope(Long uid, Long panelId) { }
}
