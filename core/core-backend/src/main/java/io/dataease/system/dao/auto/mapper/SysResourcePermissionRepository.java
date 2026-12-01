package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysResourcePermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

public interface SysResourcePermissionRepository extends JpaRepository<SysResourcePermission, Long>, JpaSpecificationExecutor<SysResourcePermission> {

    List<SysResourcePermission> findByResourceIdAndResourceType(Long resourceId, Integer resourceType);

    void deleteByResourceIdAndResourceType(Long resourceId, Integer resourceType);
}
