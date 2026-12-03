package io.dataease.system.manage;

import io.dataease.api.permissions.auth.api.InteractiveAuthApi;
import io.dataease.api.permissions.auth.dto.BusiBatchAuthorizeRequest;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.permissions.auth.dto.BusiResourceCreator;
import io.dataease.api.permissions.auth.dto.BusiResourceEditor;
import io.dataease.api.permissions.auth.dto.BusiResourceMover;
import io.dataease.api.permissions.auth.dto.PermissionSubjectRequest;
import io.dataease.api.permissions.auth.vo.PermissionValVO;
import io.dataease.api.permissions.auth.vo.ResourceNodeVO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.AuthResourceEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.model.BusiNodeRequest;
import io.dataease.model.BusiNodeVO;
import io.dataease.model.ExportTaskDTO;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysResourcePermission;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * InteractiveAuthApi 内部实现。
 *
 * <p>只加 @Component 不加 @RestController：接口上的 REST 注解不会映射为 HTTP 端点。
 * Bean 注册后 core 里 6 处 getBean(InteractiveAuthApi.class) 从 null 变非 null 走上游分支，
 * 本类承担这些分支的权限判定，并接管 RootFolderCreateAccessAspect 让行后的根目录校验。</p>
 */
@Component
public class InternalAuthApiServer implements InteractiveAuthApi {

    private static final long BUILTIN_ADMIN_ID = 1L;
    private static final int FULL_WEIGHT = AuthEnum.AUTH.getWeight();

    private final InternalPermissionManage permissions;
    private final InternalAiAuthorization aiAuthorization;
    private final SysUserRoleRepository userRoleRepository;
    private final SysResourcePermissionRepository permissionRepository;

    public InternalAuthApiServer(InternalPermissionManage permissions, InternalAiAuthorization aiAuthorization,
                                 SysUserRoleRepository userRoleRepository, SysResourcePermissionRepository permissionRepository) {
        this.permissions = permissions;
        this.aiAuthorization = aiAuthorization;
        this.userRoleRepository = userRoleRepository;
        this.permissionRepository = permissionRepository;
    }

    // ---------- AI 判定（替代 AiAccess 内部管理员反射块） ----------

    @Override
    public Boolean checkAiCommunityAllowed(Long actorId) {
        return isInternalAdmin(actorId);
    }

    @Override
    public Boolean checkAiAllowed(Long actorId, Long organizationId, Long proxyOrganizationId, boolean configuration) {
        return isInternalAdmin(actorId);
    }

    @Override
    public Boolean checkAiAuditAccess(Long actorId, Long currentOrganizationId, Long proxyOrganizationId, Long auditOrganizationId) {
        return isInternalAdmin(actorId);
    }

    private boolean isInternalAdmin(Long actorId) {
        return actorId != null && (actorId == BUILTIN_ADMIN_ID
                || aiAuthorization.isAdmin(actorId)
                || permissions.isDatasetAdministrator(actorId));
    }

    // ---------- 资源/菜单（6 个调用点改道） ----------

    @Override
    public List<Long> menuIds() {
        Long uid = V3UserUtil.getUid();
        return V3UserUtil.getLink() == null && permissions.isActiveUser(uid) && uid == BUILTIN_ADMIN_ID
                ? List.of(AuthResourceEnum.SYS_PARAM.getMenuId()) : List.of();
    }

    @Override
    public List<BusiNodeVO> resource(BusiNodeRequest request) {
        // DatasourceServer:1169 递归 getChildren() 判断可写目录；返回空树=拒绝导入。
        // 增强包不提供资源树结构，返回一个不含可写节点的空列表（安全拒绝）。
        return Collections.emptyList();
    }

    @Override
    public void checkAuth(BusiPerCheckDTO checkDTO) {
        if (checkDTO != null && !permissions.check(checkDTO)) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
    }

    @Override
    public PermissionValVO queryAuth(Long id) {
        Long uid = V3UserUtil.getUid();
        if (!permissions.isActiveUser(uid) || V3UserUtil.getLink() != null) {
            return new PermissionValVO(0, 0);
        }
        if (uid == BUILTIN_ADMIN_ID) {
            return new PermissionValVO(FULL_WEIGHT, 0);
        }
        boolean readable = java.util.stream.Stream.of(BusiResourceEnum.PANEL, BusiResourceEnum.SCREEN,
                        BusiResourceEnum.SPREADSHEET)
                .anyMatch(type -> permissions.check(new BusiPerCheckDTO(id, type, AuthEnum.READ)));
        return new PermissionValVO(readable ? AuthEnum.READ.getWeight() : 0, 0);
    }

    @Override
    public void checkWriteDestination(BusiPerCheckDTO request) {
        // 接管 RootFolderCreateAccessAspect 让行后的根目录校验。
        // 原切面逻辑：非内部模式/非 DATASET 由上游处理；DATASET 且内部模式开启时仅管理员放行。
        if (request == null || !permissions.usesInternalDatasetPermissions()
                || request.getBusiEnum() != BusiResourceEnum.DATASET) {
            return;
        }
        Long uid = V3UserUtil.getUid();
        if (uid == null || V3UserUtil.getLink() != null) {
            throw denied();
        }
        if (V3UserUtil.getProxy().isProxy() || !permissions.isDatasetAdministrator(uid)) {
            throw denied();
        }
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    @Override
    public void checkShareAuth(Long uid, BusiPerCheckDTO checkDTO) {
        // 分享创建者校验：按显式 uid 判定，不安装为请求身份（避免污染当前调用方上下文）。
        // 管理员或对该资源有显式授权的角色放行；无授权记录即拒绝（fail-closed）。
        if (uid == null || checkDTO == null) {
            throw denied();
        }
        if (isInternalAdmin(uid)) {
            return;
        }
        Set<Long> roleIds = userRoleRepository.findByUserId(uid).stream()
                .map(SysUserRole::getRoleId).collect(Collectors.toSet());
        List<SysResourcePermission> grants = permissionRepository
                .findByResourceIdAndResourceType(checkDTO.getId(), checkDTO.getBusiEnum().getFlag());
        boolean allowed = grants.stream().anyMatch(grant -> roleIds.contains(grant.getRoleId()));
        if (!allowed) {
            throw denied();
        }
    }

    // ---------- 无 core 调用点：安全空实现 ----------

    @Override public void saveResource(BusiResourceCreator creator) { }
    @Override public void editResource(BusiResourceEditor editor) { }
    @Override public void delResource(Long id) { }
    @Override public boolean checkDel(Long id) { return false; }
    @Override public void moveResource(BusiResourceMover mover) { }
    @Override public List<ResourceNodeVO> query2Root(Long id, Integer flag, Integer logOT) { return Collections.emptyList(); }
    @Override public boolean checkEmpty() { return false; }
    @Override public String OrgNameForResource(ExportTaskDTO exportTaskDTO) { return null; }
    @Override public void editResourceExtraFlag(BusiResourceEditor editor) { }
    @Override public void batchAuthorize(BusiBatchAuthorizeRequest request) { }
    @Override public void revert() { }
}
