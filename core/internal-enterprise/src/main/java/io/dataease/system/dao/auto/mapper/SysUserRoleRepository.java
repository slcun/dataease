package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysUserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

public interface SysUserRoleRepository extends JpaRepository<SysUserRole, Long>, JpaSpecificationExecutor<SysUserRole> {

    List<SysUserRole> findByUserId(Long userId);

    List<SysUserRole> findByUserIdIn(List<Long> userIds);

    List<SysUserRole> findByRoleId(Long roleId);

    void deleteByUserId(Long userId);

    void deleteByRoleId(Long roleId);
}
