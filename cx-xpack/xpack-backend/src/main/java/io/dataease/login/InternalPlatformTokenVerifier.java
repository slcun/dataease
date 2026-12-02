package io.dataease.login;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.Claim;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.dataease.api.permissions.login.api.PlatformTokenVerifier;
import io.dataease.exception.DEException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 第三方登录交换令牌校验：校验 origin/nonce 并一次性消费，防止重放。 */
@Component("internalPlatformTokenVerifier")
public class InternalPlatformTokenVerifier implements PlatformTokenVerifier {

    public static final String PURPOSE = "platform-exchange";

    private final ConcurrentHashMap<String, Long> consumed = new ConcurrentHashMap<>();

    @Resource
    private InternalAuthConfig internalAuthConfig;

    @Override
    public void verifyAndConsume(String token, int origin) {
        if (token == null || token.isBlank()) {
            DEException.throwException("缺少第三方登录交换令牌");
        }
        DecodedJWT jwt;
        try {
            jwt = JWT.require(Algorithm.HMAC256(internalAuthConfig.tokenSecret())).build().verify(token);
        } catch (Exception e) {
            DEException.throwException("第三方登录交换令牌无效");
            return;
        }
        Claim purpose = jwt.getClaim("purpose");
        Claim claimOrigin = jwt.getClaim("origin");
        Claim nonce = jwt.getClaim("nonce");
        Claim subject = jwt.getClaim("sub");
        if (purpose == null || !PURPOSE.equals(purpose.asString())
                || claimOrigin == null || claimOrigin.asInt() != origin
                || nonce == null || !nonce.asString().matches("[a-f0-9]{64}")
                || subject == null || subject.asString() == null || subject.asString().isBlank()
                || jwt.getExpiresAt() == null || jwt.getExpiresAt().getTime() < System.currentTimeMillis()) {
            DEException.throwException("第三方登录交换令牌无效");
        }
        cleanup();
        String key = origin + ":" + nonce.asString();
        if (consumed.putIfAbsent(key, System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)) != null) {
            DEException.throwException("第三方登录交换令牌已使用");
        }
    }

    DingtalkLoginServer.DingtalkProfile profile(String token) {
        DecodedJWT jwt = JWT.decode(token);
        return new DingtalkLoginServer.DingtalkProfile(jwt.getSubject(),
                jwt.getClaim("profile_name").asString(), jwt.getClaim("profile_phone").asString(),
                jwt.getClaim("profile_email").asString());
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        consumed.entrySet().removeIf(entry -> entry.getValue() < now);
    }
}
