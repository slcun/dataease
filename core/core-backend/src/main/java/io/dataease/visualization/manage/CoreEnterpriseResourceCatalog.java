package io.dataease.visualization.manage;

import io.dataease.enterprise.spi.EnterpriseResourceCatalog;
import io.dataease.visualization.dao.auto.mapper.DataVisualizationInfoRepository;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CoreEnterpriseResourceCatalog implements EnterpriseResourceCatalog {
    private final DataVisualizationInfoRepository visualizations;

    public CoreEnterpriseResourceCatalog(DataVisualizationInfoRepository visualizations) {
        this.visualizations = visualizations;
    }

    @Override
    public List<Visualization> visualizations() {
        return visualizations.findAll().stream()
                .filter(info -> !Boolean.TRUE.equals(info.getDeleteFlag())
                        && info.getNodeType() != null && !"folder".equalsIgnoreCase(info.getNodeType()))
                .map(info -> new Visualization(String.valueOf(info.getId()), info.getName(), info.getType()))
                .toList();
    }
}
