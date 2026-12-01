package io.dataease.system.manage;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.license.config.XpackInteract;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

@Component
public class CorePermissionManage {

    @Resource
    private InternalPermissionManage internalPermissionManage;

    @XpackInteract(value = "corePermissionManage", replace = true)
    public boolean checkAuth(BusiPerCheckDTO dto) {
        return internalPermissionManage.check(dto);
    }
}
