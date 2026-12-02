package io.dataease.enterprise.spi;

import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;

public interface EnterpriseAccess {
    boolean check(BusiPerCheckDTO permission);

    boolean canManageSystem();

    boolean usesInternalDatasetPermissions();

    boolean isActiveUser(Long uid);

    boolean isDatasetAdministrator(Long uid);
}
