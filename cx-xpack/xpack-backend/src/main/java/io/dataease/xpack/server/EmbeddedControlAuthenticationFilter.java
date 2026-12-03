package io.dataease.xpack.server;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import io.dataease.constant.AuthConstant;
import io.dataease.exception.DEException;
import io.dataease.login.InternalAuthConfig;
import io.dataease.utils.ServletUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashSet;

/** Supplies an internal identity only for the embedded session control endpoints. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class EmbeddedControlAuthenticationFilter extends OncePerRequestFilter {
    static final String PANEL_SCOPE = EmbeddedControlAuthenticationFilter.class.getName() + ".panel";
    private final InternalEmbeddedServer server;
    private final InternalAuthConfig authConfig;
    private final EmbeddedPanelAccess panelAccess;

    public EmbeddedControlAuthenticationFilter(InternalEmbeddedServer server, InternalAuthConfig authConfig,
                                               EmbeddedPanelAccess panelAccess) {
        this.server = server;
        this.authConfig = authConfig;
        this.panelAccess = panelAccess;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String embedded = request.getHeader(AuthConstant.EMBEDDED_TOKEN_KEY);
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith("/de2api/")) path = path.substring("/de2api".length());
        boolean control = ("GET".equals(request.getMethod()) && "/embedded/getTokenArgs".equals(path))
                || ("POST".equals(request.getMethod()) && "/embedded/logout".equals(path));
        boolean panelPost = "POST".equals(request.getMethod()) && ("/dataVisualization/findById".equals(path)
                || "/chartData/getData".equals(path));
        boolean panelGet = "GET".equals(request.getMethod())
                && path.matches("/(?:dataVisualization/findDvType|outerParams/getOuterParamsInfo)/[1-9][0-9]{0,18}");
        if (embedded == null) {
            chain.doFilter(request, response);
            return;
        }
        if (!control && !panelPost && !panelGet) {
            if ("/embedded/initIframe".equals(path) && "POST".equals(request.getMethod())) {
                chain.doFilter(request, response);
            } else {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
            }
            return;
        }
        if (request.getHeader(AuthConstant.TOKEN_KEY) != null
                || request.getHeader(AuthConstant.LINK_TOKEN_KEY) != null
                || request.getHeader("X-DE-ADMIN-PROXY") != null) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        Long uid;
        try {
            if (control) {
                uid = server.verifyControlRequest(embedded);
            } else {
                var identity = server.verifyReadRequest(embedded);
                uid = identity.uid();
                var target = identity.jwt().getClaim("dvId");
                String targetId = target.asString();
                Long panelId = targetId != null ? Long.valueOf(targetId) : target.asLong();
                if (panelId == null || !panelAccess.canReadPanel(uid, panelId)
                        || (panelGet && !path.endsWith("/" + panelId))) {
                    response.sendError(HttpServletResponse.SC_FORBIDDEN);
                    return;
                }
                request.setAttribute(PANEL_SCOPE, new EmbeddedPanelAccess.Scope(uid, panelId));
            }
        } catch (DEException | IllegalArgumentException e) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        String internal = JWT.create().withClaim("uid", uid)
                .withExpiresAt(new Date(System.currentTimeMillis() + 10_000))
                .sign(Algorithm.HMAC256(authConfig.tokenSecret()));
        ServletUtils.markEmbeddedRequest(request);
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
}
