package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysVariableUserValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SysVariableUserValueRepository extends JpaRepository<SysVariableUserValue, Long> {

    List<SysVariableUserValue> findByUserId(Long userId);

    List<SysVariableUserValue> findByUserIdIn(List<Long> userIds);

    void deleteByUserId(Long userId);

    void deleteByVariableId(Long variableId);
}
