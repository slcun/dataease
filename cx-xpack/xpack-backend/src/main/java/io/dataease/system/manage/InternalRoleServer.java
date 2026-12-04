package io.dataease.system.manage;

import io.dataease.api.permissions.role.dto.MountUserRequest;
import io.dataease.api.permissions.role.dto.RoleCreator;
import io.dataease.api.permissions.role.dto.RoleEditor;
import io.dataease.api.permissions.role.dto.UnmountUserRequest;
import io.dataease.api.permissions.role.dto.UserRequest;
import io.dataease.api.permissions.role.vo.RoleDetailVO;
import io.dataease.api.permissions.role.vo.RoleVO;
import io.dataease.api.permissions.user.vo.UserItemVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.InternalPermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** 内部角色管理，复用现有角色页面。 */
@RestController("roleServer")
@RequestMapping("/role")
public class InternalRoleServer {

    @Resource
    private InternalManagementAccess managementAccess;

    @Resource
    private InternalPermissionRepository roleRepository;

    @Resource
    private SysUserRoleRepository userRoleRepository;

    @Resource
    private SysUserRepository userRepository;

    @Resource
    private InternalLogManage logManage;

    @Resource
    private InternalPlatformProvisioning platformProvisioning;

    @GetMapping("/queryWithOid/{oid}")
    public List<RoleVO> queryWithOid(@PathVariable("oid") Long oid) {
        managementAccess.requireAdministrator();
        if (oid == null || oid != InternalPlatformProvisioning.DEFAULT_ORG) return List.of();
        return query().stream().filter(role -> platformProvisioning.isEligibleRole(role.getId())).toList();
    }

    @GetMapping("/query")
    public List<RoleVO> query() {
        return roleRepository.findAllByDeleteFlagFalse().stream().map(role -> {
            RoleVO vo = new RoleVO();
            vo.setId(role.getId());
            vo.setName(role.getName());
            vo.setTypeCode(role.getTypeCode() == null ? 0 : role.getTypeCode());
            boolean builtIn = InternalBuiltInRoles.contains(role.getId());
            vo.setRoot(builtIn);
            vo.setReadonly(builtIn);
            return vo;
        }).collect(Collectors.toList());
    }

    @PostMapping("/create")
    public void create(@RequestBody RoleCreator creator) {
        managementAccess.requireAdministrator();
        if (creator == null || creator.getName() == null || creator.getName().isBlank()) {
            DEException.throwException("角色名称不能为空");
        }
        SysRole role = new SysRole();
        role.setId(IDUtils.snowID());
        role.setName(creator.getName());
        role.setTypeCode(creator.getTypeCode());
        role.setDescription(creator.getDesc());
        role.setCreateTime(System.currentTimeMillis());
        role.setDeleteFlag(false);
        roleRepository.save(role);
        logManage.record(LogOT.CREATE, "创建角色: " + role.getName());
    }

    @PostMapping("/edit")
    public void edit(@RequestBody RoleEditor editor) {
        managementAccess.requireAdministrator();
        if (InternalBuiltInRoles.contains(editor.getId())) throw InternalManagementAccess.forbidden();
        SysRole role = roleRepository.findByIdAndDeleteFlagFalse(editor.getId())
                .orElseThrow(() -> DEException.getException("角色不存在"));
        role.setName(editor.getName());
        role.setDescription(editor.getDesc());
        roleRepository.save(role);
    }

    @GetMapping("/detail/{rid}")
    public RoleDetailVO detail(@PathVariable Long rid) {
        managementAccess.requireAdministrator();
        SysRole role = roleRepository.findByIdAndDeleteFlagFalse(rid)
                .orElseThrow(() -> DEException.getException("角色不存在"));
        RoleDetailVO vo = new RoleDetailVO();
        vo.setId(role.getId());
        vo.setName(role.getName());
        vo.setDesc(role.getDescription());
        vo.setTypeCode(role.getTypeCode());
        return vo;
    }

    @PostMapping("/delete/{rid}")
    public void delete(@PathVariable Long rid) {
        managementAccess.requireAdministrator();
        if (InternalBuiltInRoles.contains(rid)) throw InternalManagementAccess.forbidden();
        SysRole role = roleRepository.findByIdAndDeleteFlagFalse(rid)
                .orElseThrow(() -> DEException.getException("角色不存在"));
        role.setDeleteFlag(true);
        roleRepository.save(role);
        userRoleRepository.deleteByRoleId(rid);
        logManage.record(LogOT.DELETE, "删除角色: " + role.getName());
    }

    @PostMapping("/mountUser")
    public void mountUser(@RequestBody MountUserRequest request) {
        managementAccess.requireAdministrator();
        if (request == null || request.getRid() == null || request.getUids() == null) return;
        roleRepository.findByIdAndDeleteFlagFalse(request.getRid())
                .orElseThrow(() -> DEException.getException("角色不存在"));
        for (Long uid : request.getUids()) {
            boolean exists = userRoleRepository.findByUserId(uid).stream()
                    .anyMatch(link -> link.getRoleId().equals(request.getRid()));
            if (exists) continue;
            SysUserRole link = new SysUserRole();
            link.setId(IDUtils.snowID());
            link.setUserId(uid);
            link.setRoleId(request.getRid());
            userRoleRepository.save(link);
        }
    }

    @PostMapping("/unMountUser")
    public void unMountUser(@RequestBody UnmountUserRequest request) {
        managementAccess.requireAdministrator();
        if (request == null || request.getRid() == null || request.getUid() == null) return;
        if (request.getRid() == InternalBuiltInRoles.ADMINISTRATOR && userRepository.findById(request.getUid())
                .filter(user -> "admin".equals(user.getAccount())).isPresent()) {
            throw InternalManagementAccess.forbidden();
        }
        userRoleRepository.findByUserId(request.getUid()).stream()
                .filter(link -> link.getRoleId().equals(request.getRid()))
                .forEach(userRoleRepository::delete);
    }

    @GetMapping("/searchExternalUser/{keyword}")
    public List<UserItemVO> searchExternalUser(@PathVariable String keyword) {
        return Collections.emptyList();
    }

    @PostMapping("/mountExternalUser")
    public void mountExternalUser(@RequestBody io.dataease.api.permissions.role.dto.MountExternalUserRequest request) {
        DEException.throwException("内部版本暂不支持外部用户");
    }

    @PostMapping("/user/option")
    public List<RoleVO> userOption(@RequestBody UserRequest request) {
        return query();
    }
}
