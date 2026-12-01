package io.dataease.system.manage;

import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 仅用于社区模式下 AI 功能的内部身份判定。
 * 不实现 InteractiveAuthApi，避免接管资源目录权限和社区模式识别。
 */
@Component
public class InternalAiAuthorization {

    private static final long ADMIN_ROLE_ID = 1L;

    @Resource
    private SysUserRoleRepository userRoleRepository;

    public boolean isAdmin(Long actorId) {
        if (actorId == null) return false;
        return userRoleRepository.findByUserId(actorId).stream()
                .anyMatch(link -> link.getRoleId() != null && link.getRoleId() == ADMIN_ROLE_ID);
    }
}
