package io.dataease.system.manage;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/** CX 资源权限判定。合并个人、角色和文件夹授权，保留旧版角色查看权限。 */
@Component
public class InternalPermissionManage {

    @Resource
    private SysUserRoleRepository userRoleRepository;

    @Resource
    private SysUserRepository userRepository;
    @Resource
    private InternalAiAuthorization internalAiAuthorization;
    @Resource
    private InternalAccessPolicy policy;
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
        return V3UserUtil.getLink() == null && checkUser(uid, dto);
    }

    public boolean checkUser(Long uid, BusiPerCheckDTO dto) {
        if (dto == null || dto.getId() == null || dto.getBusiEnum() == null || dto.getAuthEnum() == null) return false;
        return (resourceRights(uid, dto.getBusiEnum(), dto.getId()) & InternalAccessPolicy.bit(dto.getAuthEnum())) != 0;
    }

    public int resourceRights(Long uid, BusiResourceEnum type, Long id) {
        if (!isActiveUser(uid)) {
            return 0;
        }
        if (uid == 1L) {
            return InternalAccessPolicy.ALL;
        }
        return policy.rights(uid, roleIds(uid), type, id);
    }

    public Set<Long> roleIds(Long uid) {
        return userRoleRepository.findByUserId(uid).stream()
                .map(SysUserRole::getRoleId).collect(Collectors.toSet());
    }

    public boolean canManageFolder(BusiResourceEnum type, Long id) {
        return Set.of(BusiResourceEnum.PANEL, BusiResourceEnum.SCREEN, BusiResourceEnum.DATASET,
                BusiResourceEnum.DATASOURCE).contains(type)
                && policy.isFolder(type, id)
                && check(new BusiPerCheckDTO(id, type, AuthEnum.MANAGE));
    }
}
