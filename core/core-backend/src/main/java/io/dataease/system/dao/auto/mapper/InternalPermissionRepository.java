package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface InternalPermissionRepository extends JpaRepository<SysRole, Long>, JpaSpecificationExecutor<SysRole> {

    List<SysRole> findAllByDeleteFlagFalse();

    Optional<SysRole> findByIdAndDeleteFlagFalse(Long id);
}
