package io.dataease.login;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.dataease.exception.DEException;
import io.dataease.permission.template.LoginTokenVerifier;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/** 社区模式下为占位 SDK 的 TokenUtils 提供登录令牌校验，避免 loginServer 存在时全部 token 被拒。 */
@Component
public class InternalLoginTokenVerifier implements LoginTokenVerifier {

    @Resource
    private InternalAuthConfig internalAuthConfig;

    @Override
    public Long validate(String token, HttpServletRequest request) {
        if (token == null || token.isBlank()) {
            DEException.throwException("Invalid token");
        }
        try {
            DecodedJWT jwt = JWT.require(Algorithm.HMAC256(internalAuthConfig.tokenSecret()))
                    .build().verify(token);
            Long uid = jwt.getClaim("uid").asLong();
            if (uid == null) {
                DEException.throwException("Invalid token");
            }
            return uid;
        } catch (DEException e) {
            throw e;
        } catch (Exception e) {
            DEException.throwException("Invalid token");
            return null;
        }
    }
}
