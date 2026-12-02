package io.dataease.dataset.manage;

import io.dataease.constant.BusiResourceEnum;
import io.dataease.dataset.server.DatasetTreeServer;
import io.dataease.enterprise.spi.EnterpriseAccess;
import io.dataease.exception.DEException;
import io.dataease.i18n.Translator;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.resource.RootFolderCreatePermissionManage;
import io.dataease.utils.CommonBeanFactory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PermissionManageTest {
    @Test
    void onlyInternalAdministratorCanCreateAtRootOrInFolder() {
        RootFolderCreatePermissionManage destinations = new RootFolderCreatePermissionManage();
        EnterpriseAccess internal = mock(EnterpriseAccess.class);
        ReflectionTestUtils.setField(destinations, "internalPermissions", internal);
        when(internal.usesInternalDatasetPermissions()).thenReturn(true);
        when(internal.isDatasetAdministrator(42L)).thenReturn(true);
        try (var users = mockStatic(V3UserUtil.class, RETURNS_DEEP_STUBS);
             var beans = mockStatic(CommonBeanFactory.class);
             var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            users.when(V3UserUtil::getLink).thenReturn(null);
            destinations.check(null, BusiResourceEnum.DATASET);
            destinations.check(100L, BusiResourceEnum.DATASET);
            users.when(V3UserUtil::getUid).thenReturn(43L);
            assertThrows(DEException.class, () -> destinations.check(null, BusiResourceEnum.DATASET));
            assertThrows(DEException.class, () -> destinations.check(100L, BusiResourceEnum.DATASET));
        }
    }

    @Test
    void previewChecksInternalGrantBeforeReadingData() throws Exception {
        DatasetTreeServer server = new DatasetTreeServer();
        EnterpriseAccess internal = mock(EnterpriseAccess.class);
        DatasetGroupManage groups = mock(DatasetGroupManage.class);
        ReflectionTestUtils.setField(server, "internalPermissions", internal);
        ReflectionTestUtils.setField(server, "datasetGroupManage", groups);
        when(internal.usesInternalDatasetPermissions()).thenReturn(true);
        when(internal.isActiveUser(43L)).thenReturn(true);
        try (var users = mockStatic(V3UserUtil.class);
             var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(43L);
            assertThrows(DEException.class, () -> server.get(100L));
            verifyNoInteractions(groups);
            when(internal.check(any())).thenReturn(true);
            server.get(100L);
            verify(groups).getDatasetGroupInfoDTO(100L, "preview");
        }
    }

    @Test
    void communitySubstituteCanPreviewWithoutRowPermissionsProvider() {
        try (MockedStatic<V3UserUtil> users = mockStatic(V3UserUtil.class)) {
            users.when(() -> V3UserUtil.isSysAdmin(2L)).thenReturn(false);
            assertTrue(permissionsWithoutProvider(true).getRowPermissionsTree(42L, 2L).isEmpty());
        }
    }

    @Test
    void missingProviderOutsideCommunitySubstituteFailsClosed() {
        try (MockedStatic<V3UserUtil> users = mockStatic(V3UserUtil.class)) {
            users.when(() -> V3UserUtil.isSysAdmin(2L)).thenReturn(false);
            assertThrows(IllegalStateException.class,
                    () -> permissionsWithoutProvider(false).getRowPermissionsTree(42L, 2L));
        }
    }

    private PermissionManage permissionsWithoutProvider(boolean internalMode) {
        PermissionManage permissions = new PermissionManage();
        EnterpriseAccess internalPermissions = mock(EnterpriseAccess.class);
        when(internalPermissions.usesInternalDatasetPermissions()).thenReturn(internalMode);
        ReflectionTestUtils.setField(permissions, "internalPermissions", internalPermissions);
        return permissions;
    }
}
