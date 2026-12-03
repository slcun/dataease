package io.dataease.xpack.server;

import io.dataease.api.permissions.auth.dto.BasePermissionRequest;
import io.dataease.api.permissions.auth.vo.PermissionItem;
import io.dataease.api.permissions.auth.vo.PermissionVO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.AuthResourceEnum;
import io.dataease.system.manage.InternalManagementAccess;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * AuthApi 的按需实现：当前只提供引擎设置页使用的 subjectPermission。
 *
 * <p>上游 EngineInfoTemplate 在 xpackValid=true 且 uid!=1 时调用该端点判断系统参数菜单
 * 管理权。自研用户体系的管理员是雪花 ID 而非 1，因此需要此端点返回管理员权限。
 * 用独立 Controller 只映射用到的端点，不 implements AuthApi（其余 11 个端点保持 404，
 * 用到时再补）。</p>
 */
@RestController
@RequestMapping("/auth")
public class XpackAuthServer {

    private final InternalManagementAccess managementAccess;

    public XpackAuthServer(InternalManagementAccess managementAccess) {
        this.managementAccess = managementAccess;
    }

    @PostMapping("/subjectPermission")
    public PermissionVO subjectPermission(@RequestBody BasePermissionRequest request) {
        PermissionVO vo = new PermissionVO();
        if (request != null && managementAccess.canManageSystem()) {
            PermissionItem item = new PermissionItem();
            item.setId(AuthResourceEnum.SYS_PARAM.getMenuId());
            item.setWeight(AuthEnum.AUTH.getWeight());
            vo.setPermissions(List.of(item));
        } else {
            vo.setPermissions(List.of());
        }
        return vo;
    }
}
