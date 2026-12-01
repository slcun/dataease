package io.dataease.dataset.manage;

import io.dataease.api.permissions.user.dto.EnableSwitchRequest;
import io.dataease.api.permissions.role.dto.UserRequest;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.dataset.server.DatasetTreeServer;
import io.dataease.exception.DEException;
import io.dataease.i18n.Translator;
import io.dataease.resource.RootFolderCreatePermissionManage;
import io.dataease.system.manage.InternalPermissionManage;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.system.manage.InternalUserServer;
import io.dataease.system.manage.InternalRoleServer;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.InternalPermissionRepository;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.utils.CommonBeanFactory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Optional;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;

class PermissionManageTest {
    @Test
    void memberListsReadPersistedRolesAndBuiltInRolesAreMarked() {
        var users = mock(SysUserRepository.class);
        var memberships = mock(SysUserRoleRepository.class);
        var roles = mock(InternalPermissionRepository.class);
        var server = new InternalUserServer();
        ReflectionTestUtils.setField(server, "managementAccess", mock(InternalManagementAccess.class));
        ReflectionTestUtils.setField(server, "userRepository", users);
        ReflectionTestUtils.setField(server, "userRoleRepository", memberships);
        ReflectionTestUtils.setField(server, "roleRepository", roles);

        var member = new SysUser();
        member.setId(42L);
        var other = new SysUser();
        other.setId(43L);
        var analyst = new SysRole();
        analyst.setId(2L);
        analyst.setName("Analyst");
        analyst.setTypeCode(7);
        var membership = new SysUserRole();
        membership.setUserId(42L);
        membership.setRoleId(2L);
        when(users.findAllByDeleteFlagFalse()).thenReturn(List.of(member, other));
        when(memberships.findByUserIdIn(List.of(42L, 43L))).thenReturn(List.of(membership));
        when(memberships.findByRoleId(2L)).thenReturn(List.of(membership));
        when(roles.findAllById(List.of(2L))).thenReturn(List.of(analyst));
        when(roles.findAllByDeleteFlagFalse()).thenReturn(List.of(analyst));

        var rows = server.memberPager(1, 10, null).getRecords();
        assertEquals("Analyst", rows.getFirst().getRoleItems().getFirst().getName());
        assertTrue(rows.getLast().getRoleItems().isEmpty());
        var request = new UserRequest();
        request.setRid(2L);
        assertEquals(42L, server.selectedForRole(1, 10, request).getRecords().getFirst().getId());
        assertEquals(43L, server.optionForRole(request).getFirst().getId());

        var roleServer = new InternalRoleServer();
        ReflectionTestUtils.setField(roleServer, "roleRepository", roles);
        assertTrue(roleServer.query().getFirst().isRoot());
        assertTrue(roleServer.query().getFirst().isReadonly());
    }

    @Test
    void userEnableRequiresAdministratorAndProtectsBuiltInAdmin() {
        var permissions = mock(InternalPermissionManage.class);
        var repository = mock(SysUserRepository.class);
        var server = new InternalUserServer();
        ReflectionTestUtils.setField(server, "managementAccess", new InternalManagementAccess(permissions));
        ReflectionTestUtils.setField(server, "userRepository", repository);
        var request = new EnableSwitchRequest();
        request.setId(100L);
        request.setEnable(false);
        try (var users = mockStatic(V3UserUtil.class); var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            assertThrows(DEException.class, () -> server.enable(request));
            verifyNoInteractions(repository);

            when(permissions.isDatasetAdministrator(42L)).thenReturn(true);
            var target = new SysUser();
            target.setAccount("admin");
            target.setEnable(true);
            when(repository.findById(100L)).thenReturn(Optional.of(target));
            assertThrows(DEException.class, () -> server.enable(request));
            verify(repository, never()).save(any());
            assertTrue(target.getEnable());

            target.setAccount("member");
            server.enable(request);
            verify(repository).save(target);
        }
    }

    @Test
    void onlyInternalAdministratorCanCreateAtRootOrInFolder() {
        RootFolderCreatePermissionManage destinations = new RootFolderCreatePermissionManage();
        InternalPermissionManage internal = mock(InternalPermissionManage.class);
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
        InternalPermissionManage internal = mock(InternalPermissionManage.class);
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
        InternalPermissionManage internalPermissions = mock(InternalPermissionManage.class);
        when(internalPermissions.usesInternalDatasetPermissions()).thenReturn(internalMode);
        ReflectionTestUtils.setField(permissions, "internalPermissions", internalPermissions);
        return permissions;
    }
}
