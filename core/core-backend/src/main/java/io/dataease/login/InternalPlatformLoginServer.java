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
        String userid = verifier.subject(exchangeToken);
        SysUser user = userRepository.findByDingtalkUseridAndDeleteFlagFalse(userid).orElse(null);
        if (user == null) {
            user = userServer.newUser("dingtalk_" + userid, userid);
            user.setDingtalkUserid(userid);
            userRepository.save(user);
        }
        if (!Boolean.TRUE.equals(user.getEnable()) || Boolean.TRUE.equals(user.getDeleteFlag())) {
            DEException.throwException("账号已禁用");
        }
        logManage.record(LogOT.LOGIN, "钉钉登录: " + userid);
        return loginServer.token(user.getId());
    }
}
