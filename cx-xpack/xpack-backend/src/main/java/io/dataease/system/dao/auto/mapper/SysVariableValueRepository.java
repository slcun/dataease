package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysVariableValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SysVariableValueRepository extends JpaRepository<SysVariableValue, Long> {

    List<SysVariableValue> findBySysVariableId(Long sysVariableId);

    void deleteBySysVariableId(Long sysVariableId);
}
