package io.dataease.login;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import io.dataease.utils.LocalModelUtils;
import io.dataease.websocket.WebSocketAuthService;
import org.springframework.stereotype.Component;

@Component
public class InternalWebSocketAuthService implements WebSocketAuthService {
    private final InternalAuthConfig authConfig;

    public InternalWebSocketAuthService(InternalAuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    @Override
    public Long authenticate(String token) {
        if (LocalModelUtils.isDesktop()) return 1L;
        if (token == null || token.isBlank()) return null;
        try {
            return JWT.require(Algorithm.HMAC256(authConfig.tokenSecret())).build().verify(token)
                    .getClaim("uid").asLong();
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
