package io.dataease.system.manage;

import io.dataease.ai.security.identity.AiDeploymentMode;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.license.manage.F2CLicManage;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 最小资源可见性判定：无授权记录视为公开；有记录则按角色白名单，未授权拒绝。 */
@Component
public class InternalPermissionManage {

    @Resource
    private SysResourcePermissionRepository permissionRepository;

    @Resource
    private SysUserRoleRepository userRoleRepository;

    @Resource
    private SysUserRepository userRepository;
    @Resource
    private InternalAiAuthorization internalAiAuthorization;
    @Resource
    private AiDeploymentMode deploymentMode;
    @Autowired
    private ObjectProvider<F2CLicManage> licenseManagers;

    public boolean usesInternalDatasetPermissions() {
        return licenseManagers.getIfAvailable() == null && deploymentMode.substitute();
    }

    public boolean isActiveUser(Long uid) {
        return uid != null && userRepository.findById(uid)
                .filter(user -> Boolean.TRUE.equals(user.getEnable()) && Boolean.FALSE.equals(user.getDeleteFlag()))
                .isPresent();
    }

    public boolean isDatasetAdministrator(Long uid) {
        return isActiveUser(uid) && internalAiAuthorization.isAdmin(uid);
    }

    public boolean check(BusiPerCheckDTO dto) {
        if (dto == null || dto.getId() == null || dto.getBusiEnum() == null) {
            return true;
        }
        List<SysResourcePermission> grants = permissionRepository
                .findByResourceIdAndResourceType(dto.getId(), dto.getBusiEnum().getFlag());
        if (grants.isEmpty()) {
            return true;
        }
        Long uid = V3UserUtil.getUid();
        if (uid == null) {
            return false;
        }
        if (uid == 1L) {
            return true;
        }
        Set<Long> roleIds = userRoleRepository.findByUserId(uid).stream()
                .map(SysUserRole::getRoleId).collect(Collectors.toSet());
        return grants.stream().anyMatch(grant -> roleIds.contains(grant.getRoleId()));
    }
}
