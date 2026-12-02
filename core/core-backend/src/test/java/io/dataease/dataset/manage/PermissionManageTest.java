package io.dataease.dataset.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.permissions.user.dto.UserCreator;
import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.enterprise.spi.EnterpriseSettings;
import io.dataease.login.InternalMfaService;
import io.dataease.system.manage.InternalEmailServer;
import io.dataease.system.manage.InternalUserImportServer;
import io.dataease.utils.EncryptUtils;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Map;
import java.util.HashMap;
import io.dataease.api.permissions.user.dto.EnableSwitchRequest;
import io.dataease.api.permissions.role.dto.UserRequest;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.dataset.server.DatasetTreeServer;
import io.dataease.exception.DEException;
import io.dataease.i18n.Translator;
import io.dataease.menu.dao.auto.entity.CoreMenu;
import io.dataease.menu.manage.MenuManage;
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
import static org.mockito.Mockito.doAnswer;

class PermissionManageTest {
    @Test
    void emailSettingsMaskAndPreserveStoredPassword() {
        EnterpriseSettings store = settingsFixture();
        var mail = new InternalEmailServer(store, mock(InternalManagementAccess.class), new ObjectMapper());
        var fields = Map.of("email.host", "smtp.example.test", "email.port", "587",
                "email.from", "sender@example.test", "email.reci", "recipient@example.test",
                "email.pwd", "test-password", "email.tsl", "true");
        var items = fields.entrySet().stream().map(entry -> {
            var item = new SettingItemVO();
            item.setPkey(entry.getKey());
            item.setPval(entry.getValue());
            return item;
        }).toList();
        try (var encryption = mockStatic(EncryptUtils.class)) {
            encryption.when(() -> EncryptUtils.aesEncrypt("test-password")).thenReturn("ciphertext");
            mail.saveEmailSetting(items);
            var masked = mail.queryEmailSetting();
            assertTrue(masked.stream().anyMatch(item -> "email.pwd".equals(item.getPkey()) && "******".equals(item.getPval())));
            mail.saveEmailSetting(masked);
            assertTrue(store.find("internal.email.settings").orElseThrow().contains("ciphertext"));
        }
    }

    @Test
    void downloadableTemplateCanBeImportedAsOrdinaryUser() throws Exception {
        var users = mock(InternalUserServer.class);
        var importer = new InternalUserImportServer(mock(InternalManagementAccess.class), users);
        var response = new MockHttpServletResponse();
        importer.template(response);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()));
             var filled = new ByteArrayOutputStream()) {
            var row = workbook.getSheetAt(0).createRow(1);
            row.createCell(0).setCellValue("new-user");
            row.createCell(1).setCellValue("New User");
            row.createCell(2).setCellValue("user@example.test");
            workbook.write(filled);
            var result = importer.importUsers(new MockMultipartFile("file", "user.xlsx", null, filled.toByteArray()));
            assertEquals(1, result.getSuccessCount());
            assertEquals(0, result.getErrorCount());
            var creator = org.mockito.ArgumentCaptor.forClass(UserCreator.class);
            verify(users).create(creator.capture());
            assertEquals(List.of(3L), creator.getValue().getRoleIds());
        }
    }

    @Test
    void mfaRequiresAChallengeAndRejectsCodeReplay() {
        var store = settingsFixture();
        var service = new InternalMfaService(store, new ObjectMapper());
        String secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertEquals("287082", ReflectionTestUtils.invokeMethod(service, "totp", secret, 1L));
        store.saveJson("internal.mfa.42", "{\"secret\":\"ciphertext\",\"lastCounter\":-1}");
        try (var encryption = mockStatic(EncryptUtils.class); var translator = mockStatic(Translator.class)) {
            encryption.when(() -> EncryptUtils.tryDecryptWithCurrentKey("ciphertext")).thenReturn(secret);
            encryption.when(() -> EncryptUtils.aesEncrypt(secret)).thenReturn("ciphertext");
            String challenge = service.challenge(42L).getMfa().getChallenge();
            String code = ReflectionTestUtils.invokeMethod(service, "totp", secret, Instant.now().getEpochSecond() / 30);
            assertThrows(DEException.class, () -> service.verifyChallenge(43L, challenge, code));
            service.verifyChallenge(42L, challenge, code);
            assertThrows(DEException.class, () -> service.verifyChallenge(42L, challenge, code));
            String second = service.challenge(42L).getMfa().getChallenge();
            assertThrows(DEException.class, () -> service.verifyChallenge(42L, second, code));
            service.reset(42L);
            assertTrue(!service.isBound(42L));
        }
    }

    private EnterpriseSettings settingsFixture() {
        EnterpriseSettings settings = mock(EnterpriseSettings.class);
        Map<String, String> values = new HashMap<>();
        when(settings.find(any())).thenAnswer(call -> Optional.ofNullable(values.get(call.getArgument(0))));
        doAnswer(call -> {
            values.put(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(settings).saveJson(any(), any());
        return settings;
    }

    @Test
    void settingsMenuAndItsChildrenRequireSystemManagementAccess() {
        var access = mock(InternalManagementAccess.class);
        var menus = new MenuManage();
        ReflectionTestUtils.setField(menus, "managementAccess", access);
        var settings = new CoreMenu();
        settings.setId(15L);
        settings.setPid(0L);
        settings.setName("sys-setting");
        settings.setPath("/sys-setting");
        settings.setType(1);
        settings.setMenuSort(1);
        var users = new CoreMenu();
        users.setId(9001L);
        users.setPid(15L);
        users.setName("sysuser");
        users.setPath("sysuser");
        users.setType(2);
        users.setMenuSort(1);
        try (var translator = mockStatic(Translator.class)) {
            assertTrue(menus.query(List.of(settings, users)).isEmpty());
            when(access.canManageSystem()).thenReturn(true);
            assertEquals("sysuser", menus.query(List.of(settings, users)).getFirst()
                    .getChildren().getFirst().getPath());
        }
    }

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
        var option = roleServer.userOption(request).getFirst();
        assertEquals(2L, option.getId());
        assertEquals("Analyst", option.getName());
        assertTrue(option.isRoot());
        assertTrue(option.isReadonly());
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
