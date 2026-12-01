package io.dataease.system.manage;

import io.dataease.api.permissions.auth.api.InteractiveAuthApi;
import io.dataease.api.permissions.auth.dto.BusiBatchAuthorizeRequest;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.permissions.auth.dto.BusiResourceCreator;
import io.dataease.api.permissions.auth.dto.BusiResourceEditor;
import io.dataease.api.permissions.auth.dto.BusiResourceMover;
import io.dataease.api.permissions.auth.vo.PermissionValVO;
import io.dataease.api.permissions.auth.vo.ResourceNodeVO;
import io.dataease.exception.DEException;
import io.dataease.model.BusiNodeRequest;
import io.dataease.model.BusiNodeVO;
import io.dataease.model.ExportTaskDTO;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

/**
 * 内部权限契约的最小实现：仅按角色表放行管理员使用 AI 配置能力，
 * 其余资源权限方法维持 fail-closed，不提供默认放行。
 */
@Component
@RequestMapping("/internal-interactive-auth")
public class InternalInteractiveAuthApi implements InteractiveAuthApi {

    private static final long ADMIN_ROLE_ID = 1L;

    @Resource
    private SysUserRoleRepository userRoleRepository;

    @Override
    public Boolean checkAiAuditAccess(Long actorId, Long currentOrganizationId, Long proxyOrganizationId, Long auditOrganizationId) {
        return isAdmin(actorId);
    }

    @Override
    public Boolean checkAiCommunityAllowed(Long actorId) {
        return isAdmin(actorId);
    }

    @Override
    public Boolean checkAiAllowed(Long actorId, Long organizationId, Long proxyOrganizationId, boolean configuration) {
        return isAdmin(actorId);
    }

    @Override
    public void checkAiCommunityAccess(Long actorId) {
        requireAdmin(actorId);
    }

    @Override
    public void checkAiAccess(Long actorId, Long organizationId, Long proxyOrganizationId, boolean configuration) {
        requireAdmin(actorId);
    }

    @Override
    public List<AiOrganization> aiOrganizations(Long actorId, Long organizationId, Long proxyOrganizationId) {
        requireAdmin(actorId);
        return List.of();
    }

    @Override
    public List<Long> menuIds() {
        return List.of();
    }

    @Override
    public List<BusiNodeVO> resource(BusiNodeRequest request) {
        return List.of();
    }

    @Override
    public void saveResource(BusiResourceCreator creator) {
        deny();
    }

    @Override
    public void editResource(BusiResourceEditor editor) {
        deny();
    }

    @Override
    public void delResource(Long id) {
        deny();
    }

    @Override
    public boolean checkDel(Long id) {
        return false;
    }

    @Override
    public void moveResource(BusiResourceMover mover) {
        deny();
    }

    @Override
    public void checkAuth(BusiPerCheckDTO checkDTO) {
        deny();
    }

    @Override
    public PermissionValVO queryAuth(Long id) {
        return new PermissionValVO();
    }

    @Override
    public List<ResourceNodeVO> query2Root(Long id, Integer flag, Integer logOT) {
        return List.of();
    }

    @Override
    public boolean checkEmpty() {
        return true;
    }

    @Override
    public String OrgNameForResource(ExportTaskDTO exportTaskDTO) {
        return null;
    }

    @Override
    public void editResourceExtraFlag(BusiResourceEditor editor) {
        deny();
    }

    @Override
    public void batchAuthorize(BusiBatchAuthorizeRequest request) {
        deny();
    }

    @Override
    public void revert() {
        deny();
    }

    private boolean isAdmin(Long actorId) {
        if (actorId == null) return false;
        return userRoleRepository.findByUserId(actorId).stream()
                .anyMatch(link -> link.getRoleId() != null && link.getRoleId() == ADMIN_ROLE_ID);
    }

    private void requireAdmin(Long actorId) {
        if (!isAdmin(actorId)) {
            deny();
        }
    }

    private void deny() {
        DEException.throwException(io.dataease.exception.ErrorCategory.FORBIDDEN.code(),
                io.dataease.i18n.Translator.get("i18n_error_forbidden"));
    }
}
