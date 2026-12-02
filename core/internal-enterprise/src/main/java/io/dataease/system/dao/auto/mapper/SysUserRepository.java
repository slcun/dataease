package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface SysUserRepository extends JpaRepository<SysUser, Long>, JpaSpecificationExecutor<SysUser> {

    Optional<SysUser> findByAccountAndDeleteFlagFalse(String account);

    Optional<SysUser> findByAccount(String account);

    Optional<SysUser> findByDingtalkUseridAndDeleteFlagFalse(String dingtalkUserid);

    List<SysUser> findAllByDeleteFlagFalse();
}
