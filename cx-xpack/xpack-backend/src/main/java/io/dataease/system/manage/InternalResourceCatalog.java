package io.dataease.system.manage;

import io.dataease.dao.auto.entity.DataVisualizationInfo;
import io.dataease.visualization.dao.auto.mapper.EnterpriseVisualizationRepository;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 授权候选资源目录：管理端全量查询，不按普通用户浏览权限过滤。
 * 语义照抄原 core 适配器——findAll + 过滤已删除 + 排除文件夹。
 */
@Component
public class InternalResourceCatalog {

    private final EnterpriseVisualizationRepository visualizations;

    public InternalResourceCatalog(EnterpriseVisualizationRepository visualizations) {
        this.visualizations = visualizations;
    }

    public List<Visualization> visualizations() {
        return visualizations.findAll().stream()
                .filter(info -> !Boolean.TRUE.equals(info.getDeleteFlag())
                        && info.getNodeType() != null && !"folder".equalsIgnoreCase(info.getNodeType()))
                .map(info -> new Visualization(String.valueOf(info.getId()), info.getName(), info.getType()))
                .toList();
    }

    public record Visualization(String id, String name, String type) {
    }
}
