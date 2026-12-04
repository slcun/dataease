package io.dataease.login;

import io.dataease.api.permissions.login.dto.MfaLoginDTO;
import io.dataease.api.permissions.login.vo.MfaQrVO;
import io.dataease.auth.vo.TokenVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.manage.InternalManagementAccess;
import org.springframework.web.bind.annotation.*;

@RestController
public class InternalMfaServer {
    private final InternalMfaService mfa;
    private final InternalLoginServer login;
    private final SysUserRepository users;
    private final InternalManagementAccess access;
    private final InternalLogManage logs;

    public InternalMfaServer(InternalMfaService mfa, InternalLoginServer login, SysUserRepository users,
                             InternalManagementAccess access, InternalLogManage logs) {
        this.mfa = mfa;
        this.login = login;
        this.users = users;
        this.access = access;
        this.logs = logs;
    }

    @GetMapping("/user/mfabound")
    public boolean bound() {
        return mfa.isBound(current().getId());
    }

    @GetMapping("/user/mfaQr")
    public MfaQrVO qr() {
        return mfa.enroll(current());
    }

    @PostMapping("/user/mfaBind")
    public void bind(@RequestBody MfaLoginDTO request) {
        mfa.bind(current().getId(), request.getCode());
    }

    @PostMapping("/user/mfaUnbind")
    public void unbind(@RequestBody MfaLoginDTO request) {
        unbindCode(request.getCode());
    }

    @PostMapping("/user/mfaUnbind/{code}")
    public String unbindByPath(@PathVariable("code") String code) {
        unbindCode(code);
        return "0";
    }

    private void unbindCode(String code) {
        mfa.unbind(current().getId(), code);
    }

    @PostMapping("/user/mfaRest/{id}")
    public void reset(@PathVariable Long id) {
        access.requireAdministrator();
        if (id.equals(V3UserUtil.getUid())) throw forbidden();
        SysUser user = users.findById(id).filter(item -> Boolean.FALSE.equals(item.getDeleteFlag()))
                .orElseThrow(() -> DEException.of(ErrorCategory.NOT_FOUND, "i18n_error_not_found"));
        if (mfa.isBound(user.getId())) {
            mfa.reset(user.getId());
            logs.record(LogOT.MODIFY, "重置 MFA: " + user.getAccount());
        }
    }

    @PostMapping("/mfa/login")
    public TokenVO verify(@RequestBody MfaLoginDTO request) {
        SysUser user = active(request.getId());
        mfa.verifyChallenge(user.getId(), request.getChallenge(), request.getCode());
        logs.record(LogOT.LOGIN, "MFA 登录: " + user.getAccount());
        return login.token(user.getId());
    }

    private SysUser current() {
        if (V3UserUtil.getLink() != null) throw forbidden();
        return active(V3UserUtil.getUid());
    }

    private SysUser active(Long uid) {
        if (uid == null) throw forbidden();
        return users.findById(uid).filter(user -> Boolean.TRUE.equals(user.getEnable())
                && Boolean.FALSE.equals(user.getDeleteFlag())).orElseThrow(this::forbidden);
    }

    private DEException forbidden() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }
}
