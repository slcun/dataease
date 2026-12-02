package io.dataease.visualization.dao.auto.mapper;

import io.dataease.dao.auto.entity.DataVisualizationInfo;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 上游 data_visualization_info 表的插件自持访问，仅供资源授权候选查询使用；
 * 实体复用 SDK 的 DataVisualizationInfo。
 */
public interface EnterpriseVisualizationRepository extends JpaRepository<DataVisualizationInfo, Long> {
}
