package io.dataease.websocket.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.dataease.login.InternalAuthConfig;
import io.dataease.utils.LocalModelUtils;
import io.dataease.websocket.WebSocketAuthService;
import org.apache.commons.lang3.StringUtils;

/** 社区/桌面版默认实现：desktop 本地单用户放行 uid=1；其他部署校验内部登录 JWT。 */
public class CommunityWebSocketAuthService implements WebSocketAuthService {

    private final InternalAuthConfig authConfig;

    public CommunityWebSocketAuthService(InternalAuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    @Override
    public Long authenticate(String token) {
        if (LocalModelUtils.isDesktop()) {
            return 1L;
        }
        if (StringUtils.isBlank(token)) {
            return null;
        }
        try {
            Algorithm algorithm = Algorithm.HMAC256(authConfig.tokenSecret());
            DecodedJWT jwt = JWT.require(algorithm).build().verify(token);
            return jwt.getClaim("uid").asLong();
        } catch (Exception e) {
            return null;
        }
    }
}
