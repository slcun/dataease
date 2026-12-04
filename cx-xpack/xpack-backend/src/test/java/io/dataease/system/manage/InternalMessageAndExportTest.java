package io.dataease.system.manage;

import io.dataease.aop.InternalMessageRouteAspect;
import io.dataease.api.log.dto.LogGridRequest;
import io.dataease.api.menu.vo.MenuVO;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import io.dataease.log.dao.auto.mapper.SysOperationLogRepository;
import io.dataease.log.server.InternalLogServer;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InternalMessageAndExportTest {
    @Test
    void messageRootRedirectsToExistingSingleFilePage() {
        var child = new MenuVO();
        child.setName("msg-fill");
        var root = new MenuVO();
        root.setPath("/msg");
        root.setChildren(List.of(child));
        new InternalMessageRouteAspect().mapMessagePage(List.of(root));
        assertEquals("/msg/msg-fill", root.getRedirect());
        assertTrue(child.isPlugin());
    }

    @Test
    void writesOnlyMatchingLogRowsToExcel(@TempDir Path temp) throws Exception {
        var logs = mock(SysOperationLogRepository.class);
        var access = mock(InternalManagementAccess.class);
        var server = new InternalLogServer();
        ReflectionTestUtils.setField(server, "logRepository", logs);
        ReflectionTestUtils.setField(server, "access", access);
        when(logs.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(log("included"), log("excluded"))));
        var request = new LogGridRequest();
        request.setKeyword("included");
        var output = temp.resolve("export.xlsx");
        server.writeExcel(output.toString(), request, null);

        verify(access).requireAdministrator();
        try (var workbook = WorkbookFactory.create(output.toFile())) {
            var sheet = workbook.getSheetAt(0);
            assertEquals(2, sheet.getPhysicalNumberOfRows());
            assertEquals("included", sheet.getRow(1).getCell(0).getStringCellValue());
        }
    }

    private static SysOperationLog log(String name) {
        var log = new SysOperationLog();
        log.setName(name);
        log.setOperation(0);
        log.setTime(0L);
        return log;
    }
}
