package io.dataease.system.manage;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.constant.AuthEnum;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 最小资源可见性判定：默认拒绝，仅显式授予的角色可访问。core 通过反射按 bean 名调用。 */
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
    @Value("${dataease.internal.dataset-permissions-enabled:true}")
    private boolean internalDatasetPermissionsEnabled;

    public boolean usesInternalDatasetPermissions() {
        return internalDatasetPermissionsEnabled;
    }

    public boolean canManageSystem() {
        return V3UserUtil.getLink() == null && isDatasetAdministrator(V3UserUtil.getUid());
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
            return false;
        }
        Long uid = V3UserUtil.getUid();
        if (!isActiveUser(uid)) {
            return false;
        }
        if (uid == 1L) {
            return true;
        }
        // The internal grant table records visibility only.
        if (dto.getAuthEnum() != AuthEnum.READ) {
            return false;
        }
        List<SysResourcePermission> grants = permissionRepository
                .findByResourceIdAndResourceType(dto.getId(), dto.getBusiEnum().getFlag());
        if (grants.isEmpty()) {
            return false;
        }
        Set<Long> roleIds = userRoleRepository.findByUserId(uid).stream()
                .map(SysUserRole::getRoleId).collect(Collectors.toSet());
        return grants.stream().anyMatch(grant -> roleIds.contains(grant.getRoleId()));
    }
}
