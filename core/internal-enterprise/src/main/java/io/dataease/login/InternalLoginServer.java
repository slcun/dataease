package io.dataease.login;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import io.dataease.auth.vo.TokenVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.i18n.Translator;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.utils.RsaUtils;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

/** 内部本地登录，注册为 loginServer 后社区替补登录自动失效。 */
@RestController("loginServer")
public class InternalLoginServer {

    @Resource
    private SysUserRepository userRepository;

    @Resource
    private InternalAuthConfig internalAuthConfig;

    @Resource
    private InternalLogManage logManage;

    @Resource
    private InternalMfaService mfa;

    @PostMapping("/login/localLogin")
    public TokenVO localLogin(@RequestBody Map<String, String> body) {
        String name = RsaUtils.decryptStr(body.get("name"));
        String pwd = RsaUtils.decryptStr(body.get("pwd"));
        Optional<SysUser> found = userRepository.findByAccountAndDeleteFlagFalse(name);
        SysUser user = found.orElseThrow(() -> DEException.getException("账号或密码错误"));
        if (!Boolean.TRUE.equals(user.getEnable()) || Boolean.TRUE.equals(user.getDeleteFlag())) {
            DEException.throwException("账号已禁用");
        }
        if (!InternalPasswordUtils.matches(pwd, user.getPwdHash())) {
            logManage.record(LogOT.LOGIN, "登录失败: " + name, false, "密码错误");
            DEException.throwException(Translator.get("i18n_login_name_pwd_err"));
        }
        return authenticate(user, "本地登录: " + name);
    }

    @GetMapping("/logout")
    public void logout() {
        // 无状态 token，退出由前端清理本地缓存。
    }

    @GetMapping("/login/refresh")
    public TokenVO refresh() {
        Long uid = V3UserUtil.getUid();
        if (uid == null) {
            DEException.throwException("登录状态已失效");
        }
        return token(uid);
    }

    public TokenVO token(Long uid) {
        Algorithm algorithm = Algorithm.HMAC256(internalAuthConfig.tokenSecret());
        JWTCreator.Builder builder = JWT.create().withClaim("uid", uid);
        return new TokenVO(builder.sign(algorithm), 0L);
    }

    TokenVO authenticate(SysUser user, String auditMessage) {
        TokenVO challenge = mfa.challenge(user.getId());
        if (challenge != null) return challenge;
        logManage.record(LogOT.LOGIN, auditMessage);
        return token(user.getId());
    }
}
