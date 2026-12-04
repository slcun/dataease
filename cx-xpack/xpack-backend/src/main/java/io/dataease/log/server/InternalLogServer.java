package io.dataease.log.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.export.BaseExportApi;
import io.dataease.api.log.LogApi;
import io.dataease.api.log.dto.LogGridRequest;
import io.dataease.api.log.vo.LogGridVO;
import io.dataease.api.log.vo.LogOpVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import io.dataease.log.dao.auto.mapper.SysOperationLogRepository;
import io.dataease.result.PageResult;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.utils.ServletUtils;
import jakarta.annotation.Resource;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** 内部操作日志查询接口，复用现有 log 前端页面。 */
@RestController
@RequestMapping("/log")
public class InternalLogServer implements LogApi {

    @Resource
    private SysOperationLogRepository logRepository;
    @Resource
    private InternalManagementAccess access;
    @Resource
    private ObjectProvider<BaseExportApi> exportCenter;
    @Resource
    private ObjectMapper mapper;

    @Override
    @PostMapping("/pager/{goPage}/{pageSize}")
    public PageResult<LogGridVO> pager(@PathVariable int goPage, @PathVariable int pageSize,
                                       @RequestBody LogGridRequest request) {
        List<SysOperationLog> logs = logRepository.findAll().stream()
                .filter(log -> request == null || matches(log, request))
                .sorted((a, b) -> Boolean.TRUE.equals(request == null ? null : request.getTimeDesc())
                        ? Long.compare(b.getTime(), a.getTime()) : Long.compare(a.getTime(), b.getTime()))
                .collect(Collectors.toList());
        int from = Math.max(0, (goPage - 1) * pageSize);
        List<SysOperationLog> page = from >= logs.size() ? Collections.emptyList()
                : logs.subList(from, Math.min(from + pageSize, logs.size()));
        List<LogGridVO> records = new ArrayList<>(page).stream().map(this::vo).collect(Collectors.toList());
        return new PageResult<>(records, (long) logs.size(), PageRequest.of(Math.max(0, goPage - 1), pageSize));
    }

    @Override
    @PostMapping("/export")
    public void export(@RequestBody LogGridRequest request) {
        access.requireAdministrator();
        if (V3UserUtil.getProxy().isProxy() || ServletUtils.isEmbeddedRequest()) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
        }
        var task = new HashMap<String, Object>();
        task.put("name", "操作日志");
        task.put("logGridRequest", mapper.valueToTree(request).toString());
        task.put("logScope", "null");
        task.put("locale", LocaleContextHolder.getLocale().toLanguageTag());
        exportCenter.getObject().addTask("0", "log", task, V3UserUtil.getUid(), 1L);
    }

    @Override
    @GetMapping("/options")
    public List<LogOpVO> logOptions() {
        return Arrays.stream(LogOT.values())
                .map(op -> new LogOpVO(String.valueOf(op.getValue()), op.getName(), null))
                .collect(Collectors.toList());
    }

    @Override
    public void writeExcel(String filePath, LogGridRequest request, List<Long> scope) {
        access.requireAdministrator();
        Sort.Direction direction = Boolean.FALSE.equals(request == null ? null : request.getTimeDesc())
                ? Sort.Direction.ASC : Sort.Direction.DESC;
        var sort = Sort.by(direction, "time", "id");
        try (var workbook = new SXSSFWorkbook(100)) {
            var sheet = workbook.createSheet("操作日志");
            writeRow(sheet.createRow(0), "操作人", "操作类型", "操作详情", "IP", "时间（UTC）", "结果", "失败原因");
            int row = 1;
            var pageable = PageRequest.of(0, 500, sort);
            while (true) {
                var page = logRepository.findAll(pageable);
                for (SysOperationLog log : page) {
                    if (scope != null && !scope.contains(log.getUid())) continue;
                    if (request != null && !matches(log, request)) continue;
                    if (row >= 1_048_576) throw new IllegalStateException("日志行数超过 Excel 工作表上限");
                    var item = vo(log);
                    writeRow(sheet.createRow(row++), item.getName(), item.getOpText(), item.getOpDetail(),
                            item.getIp(), Instant.ofEpochMilli(item.getTime()).toString(),
                            item.isSuccess() ? "成功" : "失败", item.getMsg());
                }
                if (!page.hasNext()) break;
                if (Thread.currentThread().isInterrupted()) {
                    throw new IllegalStateException("日志导出已取消");
                }
                pageable = pageable.next();
            }
            try (var output = Files.newOutputStream(Path.of(filePath))) {
                workbook.write(output);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("无法写入日志导出文件", e);
        }
    }

    private void writeRow(Row row, String... values) {
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(Objects.toString(values[i], ""));
        }
    }

    private boolean matches(SysOperationLog log, LogGridRequest request) {
        if (request.getOp() != null && !request.getOp().isEmpty()
                && !request.getOp().contains(String.valueOf(log.getOperation()))) return false;
        if (request.getUid() != null && !request.getUid().isEmpty()
                && !request.getUid().contains(log.getUid())) return false;
        if (request.getTime() != null && request.getTime().size() == 2) {
            long from = request.getTime().get(0);
            long to = request.getTime().get(1);
            if (log.getTime() < from || log.getTime() > to) return false;
        }
        if (request.getKeyword() != null && !request.getKeyword().isBlank()) {
            String keyword = request.getKeyword();
            return (log.getName() != null && log.getName().contains(keyword))
                    || (log.getOpDetail() != null && log.getOpDetail().contains(keyword));
        }
        return true;
    }

    private LogGridVO vo(SysOperationLog log) {
        LogGridVO vo = new LogGridVO();
        vo.setOpText(Arrays.stream(LogOT.values())
                .filter(type -> type.getValue().equals(log.getOperation()))
                .map(LogOT::getName)
                .findFirst().orElseGet(() -> String.valueOf(log.getOperation())));
        vo.setOpDetail(log.getOpDetail());
        vo.setName(log.getName());
        vo.setIp(log.getIp());
        vo.setTime(log.getTime());
        vo.setSuccess(Boolean.TRUE.equals(log.getSuccess()));
        vo.setMsg(log.getMsg());
        return vo;
    }
}
