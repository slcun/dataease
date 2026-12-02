package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SysSettingRepository extends JpaRepository<SysSetting, Long> {

    Optional<SysSetting> findByPkey(String pkey);
}
