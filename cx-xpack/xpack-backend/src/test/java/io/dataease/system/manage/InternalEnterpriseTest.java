package io.dataease.system.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.aop.DatasetPreviewAccessAspect;
import io.dataease.aop.RootFolderCreateAccessAspect;
import io.dataease.aop.XpackInteractAspect;
import io.dataease.api.permissions.auth.dto.BusiPerCheckDTO;
import io.dataease.api.permissions.user.dto.EnableSwitchRequest;
import io.dataease.api.permissions.user.dto.UserCreator;
import io.dataease.api.permissions.role.dto.UserRequest;
import io.dataease.api.system.vo.SettingItemVO;
import io.dataease.constant.AuthEnum;
import io.dataease.constant.BusiResourceEnum;
import io.dataease.system.manage.InternalSettings;
import io.dataease.exception.DEException;
import io.dataease.i18n.Translator;
import io.dataease.license.config.XpackInteract;
import io.dataease.login.InternalMfaService;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.InternalPermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.utils.CommonBeanFactory;
import io.dataease.utils.EncryptUtils;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InternalEnterpriseTest {
    @Test
    void emailSettingsMaskAndPreserveStoredPassword() {
        InternalSettings store = settingsFixture();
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

            when(permissions.canManageSystem()).thenReturn(true);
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
    void resourceCheckDeniesWhenNoGrantConfigured() {
        var manage = spy(new InternalPermissionManage());
        doReturn(true).when(manage).isActiveUser(42L);
        ReflectionTestUtils.setField(manage, "policy", mock(InternalAccessPolicy.class));
        ReflectionTestUtils.setField(manage, "userRoleRepository", mock(SysUserRoleRepository.class));
        try (var users = mockStatic(V3UserUtil.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            assertFalse(manage.check(new BusiPerCheckDTO(100L, BusiResourceEnum.DATASET, AuthEnum.READ)));
        }
    }

    @Test
    void resourceCheckAllowsGrantedRoleAndBuiltInAdmin() {
        var manage = spy(new InternalPermissionManage());
        var policy = mock(InternalAccessPolicy.class);
        var memberships = mock(SysUserRoleRepository.class);
        doReturn(true).when(manage).isActiveUser(42L);
        doReturn(true).when(manage).isActiveUser(1L);
        doReturn(true).when(manage).isActiveUser(43L);
        ReflectionTestUtils.setField(manage, "policy", policy);
        ReflectionTestUtils.setField(manage, "userRoleRepository", memberships);
        when(policy.rights(42L, java.util.Set.of(7L), BusiResourceEnum.DATASET, 100L))
                .thenReturn(InternalAccessPolicy.bit(AuthEnum.READ));
        var membership = new SysUserRole();
        membership.setRoleId(7L);
        when(memberships.findByUserId(42L)).thenReturn(List.of(membership));
        try (var users = mockStatic(V3UserUtil.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            assertTrue(manage.check(new BusiPerCheckDTO(100L, BusiResourceEnum.DATASET, AuthEnum.READ)));

            users.when(V3UserUtil::getUid).thenReturn(1L);
            assertTrue(manage.check(new BusiPerCheckDTO(100L, BusiResourceEnum.DATASET, AuthEnum.READ)));

            users.when(V3UserUtil::getUid).thenReturn(43L);
            assertFalse(manage.check(new BusiPerCheckDTO(100L, BusiResourceEnum.DATASET, AuthEnum.READ)));
        }
    }

    @Test
    void resourceCheckDeniesMissingIdentityOrIncompleteRequest() {
        var manage = new InternalPermissionManage();
        try (var users = mockStatic(V3UserUtil.class)) {
            users.when(V3UserUtil::getUid).thenReturn(null);
            assertFalse(manage.check(new BusiPerCheckDTO(100L, BusiResourceEnum.DATASET, AuthEnum.READ)));
            assertFalse(manage.check(null));
        }
    }

    @Test
    void datasetPreviewAspectDeniesInactiveOrUngrantedUser() throws Throwable {
        var permissions = mock(InternalPermissionManage.class);
        var aspect = new DatasetPreviewAccessAspect(permissions);
        var point = mock(ProceedingJoinPoint.class);
        when(permissions.usesInternalDatasetPermissions()).thenReturn(true);
        when(permissions.isActiveUser(43L)).thenReturn(true);
        try (var users = mockStatic(V3UserUtil.class); var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(43L);
            assertThrows(DEException.class, () -> aspect.around(point, 100L));
            verifyNoInteractions(point);

            when(permissions.check(any())).thenReturn(true);
            when(point.proceed()).thenReturn("preview");
            assertEquals("preview", aspect.around(point, 100L));
            verify(point).proceed();
        }
    }

    @Test
    void datasetPreviewAspectBypassesWhenInternalPermissionsDisabled() throws Throwable {
        var permissions = mock(InternalPermissionManage.class);
        var aspect = new DatasetPreviewAccessAspect(permissions);
        var point = mock(ProceedingJoinPoint.class);
        when(permissions.usesInternalDatasetPermissions()).thenReturn(false);
        when(point.proceed()).thenReturn("upstream");

        assertEquals("upstream", aspect.around(point, 100L));
        verify(permissions, never()).check(any());
    }

    @Test
    void rootFolderCreateAspectAllowsOnlyDatasetAdministrator() throws Throwable {
        var permissions = mock(InternalPermissionManage.class);
        var aspect = new RootFolderCreateAccessAspect(permissions);
        var point = mock(ProceedingJoinPoint.class);
        when(permissions.usesInternalDatasetPermissions()).thenReturn(true);
        when(permissions.isDatasetAdministrator(42L)).thenReturn(true);
        try (var users = mockStatic(V3UserUtil.class, RETURNS_DEEP_STUBS);
             var beans = mockStatic(CommonBeanFactory.class);
             var translator = mockStatic(Translator.class)) {
            users.when(V3UserUtil::getUid).thenReturn(42L);
            users.when(V3UserUtil::getLink).thenReturn(null);
            assertNull(aspect.around(point, null, BusiResourceEnum.DATASET));
            assertNull(aspect.around(point, 100L, BusiResourceEnum.DATASET));

            users.when(V3UserUtil::getUid).thenReturn(43L);
            assertThrows(DEException.class, () -> aspect.around(point, null, BusiResourceEnum.DATASET));
            assertThrows(DEException.class, () -> aspect.around(point, 100L, BusiResourceEnum.DATASET));
            verifyNoInteractions(point);
        }
    }

    @Test
    void rootFolderCreateAspectDelegatesForNonDatasetResource() throws Throwable {
        var permissions = mock(InternalPermissionManage.class);
        var aspect = new RootFolderCreateAccessAspect(permissions);
        var point = mock(ProceedingJoinPoint.class);
        when(permissions.usesInternalDatasetPermissions()).thenReturn(true);
        when(point.proceed()).thenReturn("upstream");

        assertEquals("upstream", aspect.around(point, 100L, BusiResourceEnum.PANEL));
        verify(permissions, never()).isDatasetAdministrator(any());
    }

    private InternalSettings settingsFixture() {
        InternalSettings settings = mock(InternalSettings.class);
        Map<String, String> values = new HashMap<>();
        when(settings.find(any())).thenAnswer(call -> Optional.ofNullable(values.get(call.getArgument(0))));
        doAnswer(call -> {
            values.put(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(settings).saveJson(any(), any());
        return settings;
    }

    @Test
    void menuApiAspectFiltersRootSystemSettingForOrdinaryUser() throws Throwable {
        var aspect = new XpackInteractAspect();
        var access = mock(InternalManagementAccess.class);
        ReflectionTestUtils.setField(aspect, "managementAccess", access);
        var signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(AnnotatedMenuApi.class.getMethod("query", List.class));
        var point = mock(ProceedingJoinPoint.class);
        when(point.getSignature()).thenReturn(signature);
        var settings = new FakeMenu(0L, "/sys-setting");
        var sysuser = new FakeMenu(15L, "sysuser");
        when(point.getArgs()).thenReturn(new Object[]{List.of(settings, sysuser)});
        when(point.proceed(any())).thenReturn(List.of(sysuser));

        assertEquals(List.of(sysuser), aspect.around(point));

        var captor = ArgumentCaptor.forClass(Object[].class);
        verify(point).proceed(captor.capture());
        assertEquals(List.of(sysuser), captor.getValue()[0]);
        verify(access).canManageSystem();
    }

    @Test
    void menuApiAspectKeepsMenuForAdministrator() throws Throwable {
        var aspect = new XpackInteractAspect();
        var access = mock(InternalManagementAccess.class);
        when(access.canManageSystem()).thenReturn(true);
        ReflectionTestUtils.setField(aspect, "managementAccess", access);
        var signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(AnnotatedMenuApi.class.getMethod("query", List.class));
        var point = mock(ProceedingJoinPoint.class);
        when(point.getSignature()).thenReturn(signature);
        when(point.proceed()).thenReturn("administrator");

        assertEquals("administrator", aspect.around(point));

        verify(access).canManageSystem();
    }

    public static class AnnotatedMenuApi {
        @XpackInteract("menuApi")
        public void query(List<Object> menus) {
        }
    }

    @Test
    void rowPermissionsProviderReturnsEmptyRulesAndNonNullUser() {
        var provider = new InternalRowPermissionsServer();
        ReflectionTestUtils.setField(provider, "variableService", mock(InternalSysVariableService.class));
        assertNotNull(provider.getUserById(42L));
        assertTrue(provider.getUserById(42L).getRoleIds().isEmpty());
        assertTrue(provider.list(new io.dataease.api.permissions.dataset.dto.DatasetRowPermissionsTreeRequest()).isEmpty());
        assertTrue(provider.rowPermissions(1L, 1, 10).getRecords().isEmpty());
        assertEquals(42L, provider.getUserById(42L).getId());
    }

    @Test
    void authApiServerProvidesNonDenyingDefaults() {
        var permissions = mock(InternalPermissionManage.class);
        var ai = mock(InternalAiAuthorization.class);
        when(permissions.isActiveUser(1L)).thenReturn(true);
        var api = new InternalAuthApiServer(permissions, ai,
                mock(io.dataease.system.dao.auto.mapper.SysUserRoleRepository.class),
                mock(io.dataease.system.dao.auto.mapper.SysResourcePermissionRepository.class));
        V3UserUtil.setUid(1L);
        try {
            assertTrue(api.menuIds().contains(io.dataease.constant.AuthResourceEnum.SYS_PARAM.getMenuId()));
            assertNotNull(api.queryAuth(1L));
            assertEquals(9, api.queryAuth(1L).getWeight());
            assertNotNull(api.resource(new io.dataease.model.BusiNodeRequest()));
        } finally {
            V3UserUtil.clear();
        }
    }

    public static class FakeMenu {
        private final Long pid;
        private final String path;

        public FakeMenu(Long pid, String path) {
            this.pid = pid;
            this.path = path;
        }

        public Long getPid() {
            return pid;
        }

        public String getPath() {
            return path;
        }
    }
}
