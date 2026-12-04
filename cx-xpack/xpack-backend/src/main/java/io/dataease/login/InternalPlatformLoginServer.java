package io.dataease.login;

import io.dataease.auth.vo.TokenVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.system.manage.InternalPlatformProvisioning;
import io.dataease.system.manage.InternalUserServer;
import io.dataease.utils.IDUtils;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/** 第三方登录换取会话 token，路径与前端 login.ts 中的 platformLoginApi 保持一致。 */
@RestController
public class InternalPlatformLoginServer {

    @Resource
    private SysUserRepository userRepository;

    @Resource
    private InternalUserServer userServer;

    @Resource
    private InternalLoginServer loginServer;

    @Resource
    private InternalPlatformTokenVerifier verifier;

    @Resource
    private InternalPlatformProvisioning provisioning;

    @Resource
    private SysUserRoleRepository roleAssignments;

    @Resource
    private TransactionTemplate transactions;


    @PostMapping("/login/platformLogin/{origin}")
    public TokenVO platformLogin(@PathVariable Integer origin,
                                 @RequestHeader(value = "X-DE-TOKEN", required = false) String exchangeToken,
                                 @RequestHeader(value = "X-DE-Platform-Nonce", required = false) String nonce) {
        if (origin == null || origin != 5) {
            DEException.throwException("不支持的第三方登录来源");
        }
        verifier.verifyAndConsume(exchangeToken, origin);
        var profile = verifier.profile(exchangeToken);
        String userid = profile.userid();
        String account = "dingtalk_" + userid;
        SysUser user = userRepository.findByDingtalkUseridAndDeleteFlagFalse(userid).orElse(null);
        if (user == null) {
            try {
                user = transactions.execute(status -> createOrFindUser(account, profile));
            } catch (DataIntegrityViolationException conflict) {
                // The creation transaction has already rolled back. Concurrent first login
                // may have provisioned this identity, so re-read using a fresh transaction.
                user = userRepository.findByDingtalkUseridAndDeleteFlagFalse(userid).orElse(null);
                if (user == null) {
                    rejectConflictingAccount(account);
                    throw conflict;
                }
            }
        }
        if (!Boolean.TRUE.equals(user.getEnable()) || Boolean.TRUE.equals(user.getDeleteFlag())) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_user_disable");
        }
        if (fillProfile(user, profile)) {
            userRepository.save(user);
        }
        return loginServer.authenticate(user, "钉钉登录: " + userid);
    }

    private SysUser createOrFindUser(String account, DingtalkLoginServer.DingtalkProfile profile) {
        var existing = userRepository.findByDingtalkUseridAndDeleteFlagFalse(profile.userid());
        if (existing.isPresent()) return existing.get();
        rejectConflictingAccount(account);
        var assignment = provisioning.requireAssignment();
        // The platform identity authenticates this account. Avoid assigning a shared local password.
        var user = userServer.newUser(account, profile.userid(), UUID.randomUUID().toString());
        user.setOid(assignment.orgId());
        user.setDingtalkUserid(profile.userid());
        fillProfile(user, profile);
        userRepository.saveAndFlush(user);
        for (Long roleId : assignment.roleIds()) {
            var link = new SysUserRole();
            link.setId(IDUtils.snowID());
            link.setUserId(user.getId());
            link.setRoleId(roleId);
            roleAssignments.save(link);
        }
        return user;
    }

    private void rejectConflictingAccount(String account) {
        userRepository.findByAccount(account).ifPresent(existing -> {
            String messageKey = Boolean.TRUE.equals(existing.getDeleteFlag()) || !Boolean.TRUE.equals(existing.getEnable())
                    ? "i18n_user_disable" : "i18n_error_forbidden";
            throw DEException.of(ErrorCategory.FORBIDDEN, messageKey);
        });
    }

    private boolean fillProfile(SysUser user, DingtalkLoginServer.DingtalkProfile profile) {
        boolean updated = false;
        if ((StringUtils.isBlank(user.getName()) || profile.userid().equals(user.getName()))
                && StringUtils.isNotBlank(profile.name())) {
            user.setName(profile.name());
            updated = true;
        }
        if (StringUtils.isBlank(user.getPhone()) && StringUtils.isNotBlank(profile.phone())) {
            user.setPhone(profile.phone());
            updated = true;
        }
        if (StringUtils.isBlank(user.getEmail()) && StringUtils.isNotBlank(profile.email())) {
            user.setEmail(profile.email());
            updated = true;
        }
        return updated;
    }
}
