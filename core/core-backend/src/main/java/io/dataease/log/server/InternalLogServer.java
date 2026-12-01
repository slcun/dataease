package io.dataease.log.server;

import io.dataease.api.log.LogApi;
import io.dataease.api.log.dto.LogGridRequest;
import io.dataease.api.log.vo.LogGridVO;
import io.dataease.api.log.vo.LogOpVO;
import io.dataease.constant.LogOT;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import io.dataease.log.dao.auto.mapper.SysOperationLogRepository;
import io.dataease.result.PageResult;
import jakarta.annotation.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** 内部操作日志查询接口，复用现有 log 前端页面。 */
@RestController
@RequestMapping("/log")
public class InternalLogServer implements LogApi {

    @Resource
    private SysOperationLogRepository logRepository;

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
        // 内部使用优先在线查询，导出暂不生成文件。
    }

    @Override
    @GetMapping("/options")
    public List<LogOpVO> logOptions() {
        return java.util.Arrays.stream(LogOT.values())
                .map(op -> new LogOpVO(String.valueOf(op.getValue()), op.getName(), null))
                .collect(Collectors.toList());
    }

    @Override
    public void writeExcel(String filePath, LogGridRequest request, List<Long> scope) {
        // 内部使用暂不提供 Excel 导出。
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
        LogOT ot = LogOT.fromValue(log.getOperation());
        vo.setOpText(ot == null ? String.valueOf(log.getOperation()) : ot.getName());
        vo.setOpDetail(log.getOpDetail());
        vo.setName(log.getName());
        vo.setIp(log.getIp());
        vo.setTime(log.getTime());
        vo.setSuccess(Boolean.TRUE.equals(log.getSuccess()));
        vo.setMsg(log.getMsg());
        return vo;
    }
}
