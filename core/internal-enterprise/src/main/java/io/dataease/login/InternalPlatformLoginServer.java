package io.dataease.login;

import io.dataease.auth.vo.TokenVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.manage.InternalUserServer;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.apache.commons.lang3.StringUtils;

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
    private InternalLogManage logManage;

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
        SysUser user = userRepository.findByDingtalkUseridAndDeleteFlagFalse(userid).orElse(null);
        boolean created = user == null;
        if (created) {
            user = userServer.newUser("dingtalk_" + userid, userid);
            user.setDingtalkUserid(userid);
        }
        if (!Boolean.TRUE.equals(user.getEnable()) || Boolean.TRUE.equals(user.getDeleteFlag())) {
            DEException.throwException("账号已禁用");
        }
        boolean updated = fillProfile(user, profile);
        if (created || updated) userRepository.save(user);
        logManage.record(LogOT.LOGIN, "钉钉登录: " + userid);
        return loginServer.token(user.getId());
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
