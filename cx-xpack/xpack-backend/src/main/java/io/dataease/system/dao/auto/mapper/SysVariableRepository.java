package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysVariable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SysVariableRepository extends JpaRepository<SysVariable, Long> {

    List<SysVariable> findAllByRootFalse();
}
