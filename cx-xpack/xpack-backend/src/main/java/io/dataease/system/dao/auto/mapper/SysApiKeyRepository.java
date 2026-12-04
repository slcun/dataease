package io.dataease.system.dao.auto.mapper;

import io.dataease.system.dao.auto.entity.SysApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SysApiKeyRepository extends JpaRepository<SysApiKey, Long> {

    List<SysApiKey> findAllByUidOrderByCreateTimeDesc(Long uid);

    Optional<SysApiKey> findByAccessKey(String accessKey);

    long countByUid(Long uid);
}
