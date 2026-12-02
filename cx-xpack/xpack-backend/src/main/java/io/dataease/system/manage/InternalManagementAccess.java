package io.dataease.system.manage;

import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import org.springframework.stereotype.Component;

@Component
public class InternalManagementAccess {
    private final InternalPermissionManage permissions;

    public InternalManagementAccess(InternalPermissionManage permissions) {
        this.permissions = permissions;
    }

    public void requireAdministrator() {
        if (!canManageSystem()) {
            throw forbidden();
        }
    }

    public boolean canManageSystem() {
        return permissions.canManageSystem();
    }

    static DEException forbidden() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }
}
