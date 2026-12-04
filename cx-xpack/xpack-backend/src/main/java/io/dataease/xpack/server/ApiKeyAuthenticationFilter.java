package io.dataease.xpack.server;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.dataease.constant.AuthConstant;
import io.dataease.login.InternalAuthConfig;
import io.dataease.system.dao.auto.entity.SysApiKey;
import io.dataease.system.dao.auto.mapper.SysApiKeyRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Optional;

/**
 * 系统 API Key 认证：验证 x-de-ask-token 后注入内部 X-DE-TOKEN，
 * 让 license-sdk 的 AuthFilter 正常识别调用方身份。
 * 签名算法严格对齐官方文档「系统 API 调用示例（Java）」。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 29)
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final long MAX_SKEW_MS = 5 * 60 * 1000;
    private static final String HEADER_ACCESS_KEY = "accessKey";
    private static final String HEADER_SIGNATURE = "signature";

    private final SysApiKeyRepository keys;
    private final InternalAuthConfig authConfig;

    public ApiKeyAuthenticationFilter(SysApiKeyRepository keys, InternalAuthConfig authConfig) {
        this.keys = keys;
        this.authConfig = authConfig;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String askToken = request.getHeader(AuthConstant.ASK_TOKEN_KEY);
        if (askToken == null || askToken.isBlank()) {
            chain.doFilter(request, response);
            return;
        }
        // 已有交互登录态时不接管，避免混淆两种身份来源
        if (request.getHeader(AuthConstant.TOKEN_KEY) != null
                || request.getHeader(AuthConstant.LINK_TOKEN_KEY) != null
                || request.getHeader("X-DE-ADMIN-PROXY") != null) {
            fail(response);
            return;
        }
        Long uid;
        try {
            uid = verify(askToken, request);
        } catch (Exception e) {
            fail(response);
            return;
        }
        String internal = JWT.create().withClaim("uid", uid)
                .withExpiresAt(new Date(System.currentTimeMillis() + 60_000))
                .sign(Algorithm.HMAC256(authConfig.tokenSecret()));
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                return AuthConstant.TOKEN_KEY.equalsIgnoreCase(name) ? internal : super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                return AuthConstant.TOKEN_KEY.equalsIgnoreCase(name)
                        ? Collections.enumeration(Collections.singleton(internal)) : super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                var names = new LinkedHashSet<>(Collections.list(super.getHeaderNames()));
                names.add(AuthConstant.TOKEN_KEY);
                return Collections.enumeration(names);
            }
        }, response);
    }

    private Long verify(String askToken, HttpServletRequest request) throws Exception {
        // 1. 先从 JWT 里取 accessKey，查库拿到 secretKey 后才能验签
        DecodedJWT unverified = JWT.decode(askToken);
        String claimAccessKey = claim(unverified, "accessKey");
        String claimSignature = claim(unverified, "signature");
        if (claimAccessKey == null || claimSignature == null) throw new IllegalArgumentException("missing claim");
        Optional<SysApiKey> found = keys.findByAccessKey(claimAccessKey);
        if (found.isEmpty()) throw new IllegalArgumentException("unknown accessKey");
        SysApiKey apiKey = found.get();
        if (!Boolean.TRUE.equals(apiKey.getEnable())) throw new IllegalArgumentException("disabled api key");

        // 2. 用 secretKey 验证 JWT 签名
        String secret = apiKey.getAccessSecret();
        DecodedJWT verified = JWT.require(Algorithm.HMAC256(secret)).build().verify(askToken);
        String jwtAccessKey = claim(verified, "accessKey");
        String jwtSignature = claim(verified, "signature");
        if (!claimAccessKey.equals(jwtAccessKey) || !claimSignature.equals(jwtSignature)) {
            throw new IllegalArgumentException("claim mismatch");
        }

        // 3. 请求头必须与 JWT claim 一致
        if (!claimAccessKey.equals(request.getHeader(HEADER_ACCESS_KEY))
                || !claimSignature.equals(request.getHeader(HEADER_SIGNATURE))) {
            throw new IllegalArgumentException("header mismatch");
        }

        // 4. AES/CBC/PKCS5Padding 解密 signature，校验 accessKey 与时间窗口
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "AES"),
                new IvParameterSpec(claimAccessKey.getBytes(StandardCharsets.UTF_8)));
        String plain = new String(cipher.doFinal(Base64.getDecoder().decode(claimSignature)), StandardCharsets.UTF_8);
        String[] parts = plain.split("\\|", -1);
        if (parts.length != 3 || !claimAccessKey.equals(parts[0])) {
            throw new IllegalArgumentException("invalid signature payload");
        }
        long timestamp = Long.parseLong(parts[2]);
        long now = System.currentTimeMillis();
        if (timestamp < now - MAX_SKEW_MS || timestamp > now + MAX_SKEW_MS) {
            throw new IllegalArgumentException("signature expired");
        }
        return apiKey.getUid();
    }

    private static String claim(DecodedJWT jwt, String name) {
        var value = jwt.getClaim(name);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static void fail(HttpServletResponse response) throws IOException {
        response.setContentType("application/json; charset=utf-8");
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.getWriter().write("{\"code\":401,\"msg\":\"Invalid token\"}");
    }
}
