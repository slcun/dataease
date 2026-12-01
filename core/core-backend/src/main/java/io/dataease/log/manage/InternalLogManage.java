package io.dataease.log.manage;

import io.dataease.constant.LogOT;
import io.dataease.log.dao.auto.entity.SysOperationLog;
import io.dataease.log.dao.auto.mapper.SysOperationLogRepository;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.utils.IDUtils;
import io.dataease.utils.IPUtils;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/** 内部操作日志写入入口。 */
@Component
public class InternalLogManage {

    @Resource
    private SysOperationLogRepository logRepository;

    @Resource
    private SysUserRepository userRepository;

    public void record(LogOT operation, String detail) {
        record(operation, detail, true, null);
    }

    public void record(LogOT operation, String detail, boolean success, String msg) {
        SysOperationLog log = new SysOperationLog();
        log.setId(IDUtils.snowID());
        Long uid = V3UserUtil.getUid();
        log.setUid(uid);
        SysUser user = uid == null ? null : userRepository.findById(uid).orElse(null);
        log.setName(user == null ? (uid == null ? "anonymous" : String.valueOf(uid)) : user.getName());
        log.setOperation(operation.getValue());
        log.setOpDetail(detail == null ? null : detail.substring(0, Math.min(detail.length(), 2000)));
        log.setIp(IPUtils.get());
        log.setSuccess(success);
        log.setMsg(msg == null ? null : msg.substring(0, Math.min(msg.length(), 2000)));
        log.setTime(System.currentTimeMillis());
        logRepository.save(log);
    }
}
