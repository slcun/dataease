package io.dataease.xpack.server;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.permissions.embedded.api.EmbeddedApi;
import io.dataease.api.permissions.embedded.dto.EmbeddedCreator;
import io.dataease.api.permissions.embedded.dto.EmbeddedEditor;
import io.dataease.api.permissions.embedded.dto.EmbeddedOrigin;
import io.dataease.api.permissions.embedded.dto.EmbeddedResetRequest;
import io.dataease.api.permissions.embedded.vo.EmbeddedGridVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.model.KeywordRequest;
import io.dataease.result.PageResult;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.system.manage.InternalSettings;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.constant.AuthConstant;
import io.dataease.utils.EncryptUtils;
import io.dataease.utils.IDUtils;
import io.dataease.utils.RsaUtils;
import io.dataease.utils.ServletUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/embedded")
public class InternalEmbeddedServer implements EmbeddedApi {
    private static final String KEY = "internal.embedded.applications";
    private static final int LIMIT = 100;
    private static final String SECRET_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private final SecureRandom random = new SecureRandom();
    private final InternalSettings settings;
    private final InternalManagementAccess access;
    private final ObjectMapper mapper;
    private final SysUserRepository users;
    private final Map<String, Instant> revoked = new LinkedHashMap<>();
    private final Map<String, Initialized> initialized = new LinkedHashMap<>();
    private static final Set<String> JWT_RESERVED = Set.of(
            "appId", "account", "iat", "exp", "nbf", "sub", "iss", "aud", "jti", "dvId");

    public InternalEmbeddedServer(InternalSettings settings, InternalManagementAccess access, ObjectMapper mapper,
                                  SysUserRepository users) {
        this.settings = settings;
        this.access = access;
        this.mapper = mapper;
        this.users = users;
    }

    @Override
    public PageResult<EmbeddedGridVO> queryGrid(int goPage, int pageSize, KeywordRequest request) {
        access.requireAdministrator();
        if (goPage < 1 || pageSize < 1 || pageSize > LIMIT) throw invalid();
        String keyword = request == null || request.getKeyword() == null ? ""
                : request.getKeyword().strip().toLowerCase(Locale.ROOT);
        var rows = load().values().stream()
                .filter(app -> app.name().toLowerCase(Locale.ROOT).contains(keyword))
                .toList();
        var page = PageRequest.of(goPage - 1, pageSize);
        int start = (int) Math.min(page.getOffset(), rows.size());
        var records = rows.subList(start, Math.min(start + pageSize, rows.size()))
                .stream().map(this::toGrid).toList();
        return new PageResult<>(records, (long) rows.size(), page);
    }

    @Override
    public synchronized void create(EmbeddedCreator creator) {
        access.requireAdministrator();
        var apps = load();
        if (apps.size() >= LIMIT) throw invalid();
        int length = secretLength(creator.getSecretLength());
        long id = IDUtils.snowID();
        apps.put(id, new Application(id, name(creator.getName()), UUID.randomUUID().toString(),
                origin(creator.getDomain()), length, newSecret(length)));
        save(apps);
    }

    @Override
    public synchronized void edit(EmbeddedEditor editor) {
        access.requireAdministrator();
        var apps = load();
        var old = requireApp(apps, editor.getId());
        int length = secretLength(editor.getSecretLength());
        apps.put(old.id(), new Application(old.id(), name(editor.getName()), old.appId(),
                origin(editor.getDomain()), length,
                length == old.secretLength() ? old.encryptedSecret() : newSecret(length)));
        save(apps);
    }

    @Override
    public void delete(Long id) {
        if (id == null) throw invalid();
        batchDelete(List.of(id));
    }

    @Override
    public synchronized void batchDelete(List<Long> ids) {
        access.requireAdministrator();
        if (ids == null || ids.isEmpty() || ids.size() > LIMIT) throw invalid();
        var apps = load();
        ids.forEach(id -> requireApp(apps, id));
        ids.forEach(apps::remove);
        save(apps);
    }

    @Override
    public synchronized void reset(EmbeddedResetRequest request) {
        access.requireAdministrator();
        var apps = load();
        var old = requireApp(apps, request.getId());
        apps.put(old.id(), new Application(old.id(), old.name(), old.appId(), old.domain(),
                old.secretLength(), newSecret(old.secretLength())));
        save(apps);
    }

    @Override
    public List<String> domainList() {
        access.requireAdministrator();
        return load().values().stream().map(Application::domain).distinct().toList();
    }

    @Override
    public int getLimitCount() {
        access.requireAdministrator();
        return LIMIT;
    }

    @Override
    public synchronized void initIframe(EmbeddedOrigin origin) {
        if (origin == null || origin.getOrigin() == null || origin.getOrigin().length() > 4096) {
            throw unavailable();
        }
        var identity = verify(origin.getToken());
        String source;
        try {
            source = new String(Base64.getDecoder().decode(RsaUtils.decryptStr(origin.getOrigin())),
                    StandardCharsets.UTF_8);
            source = origin(source);
        } catch (RuntimeException e) {
            throw unavailable();
        }
        if (!identity.application().domain().equals(source)) throw unavailable();
        String signature = identity.jwt().getSignature();
        initialized.values().removeIf(session -> !session.expires().isAfter(Instant.now()));
        if (initialized.size() >= 10_000 && !initialized.containsKey(signature)) throw unavailable();
        initialized.put(signature, new Initialized(source, identity.expires()));
    }

    @Override
    public Map<String, Object> getTokenArgs() {
        var identity = verify(ServletUtils.getHead(AuthConstant.EMBEDDED_TOKEN_KEY));
        Map<String, Object> result = new LinkedHashMap<>();
        identity.jwt().getClaims().forEach((key, claim) -> {
            if (!JWT_RESERVED.contains(key) && !claim.isNull()) {
                String text = claim.asString();
                if (text != null) result.put(key, text);
            }
        });
        return result;
    }

    @Override
    public synchronized void logout() {
        var identity = verify(ServletUtils.getHead(AuthConstant.EMBEDDED_TOKEN_KEY));
        if (revoked.size() >= 10_000) throw unavailable();
        revoked.put(identity.jwt().getSignature(), identity.expires());
        initialized.remove(identity.jwt().getSignature());
    }

    private synchronized EmbeddedIdentity verify(String token) {
        if (token == null || token.isBlank() || token.length() > 8192) throw unavailable();
        try {
            String appId = JWT.decode(token).getClaim("appId").asString();
            if (appId == null) throw unavailable();
            Application app = load().values().stream().filter(candidate -> candidate.appId().equals(appId))
                    .findFirst().orElseThrow(this::unavailable);
            String secret = EncryptUtils.tryDecryptWithCurrentKey(app.encryptedSecret());
            if (secret == null || secret.length() < 16) throw unavailable();
            DecodedJWT jwt = JWT.require(Algorithm.HMAC256(secret))
                    .withClaim("appId", appId).build().verify(token);
            Instant now = Instant.now();
            Instant issued = jwt.getIssuedAt() == null ? null : jwt.getIssuedAt().toInstant();
            if (issued == null || issued.isAfter(now)) throw unavailable();
            Instant expires = issued.plusSeconds(600);
            Instant declared = jwt.getExpiresAt() == null ? null : jwt.getExpiresAt().toInstant();
            if (declared != null && declared.isBefore(expires)) expires = declared;
            revoked.values().removeIf(expiry -> !expiry.isAfter(now));
            if (!expires.isAfter(now) || revoked.containsKey(jwt.getSignature())) throw unavailable();
            String account = jwt.getClaim("account").asString();
            if (account == null || account.isBlank()) throw unavailable();
            var user = users.findByAccountAndDeleteFlagFalse(account).orElseThrow(this::unavailable);
            if (user.getId() == null || user.getId() == 1L || !Boolean.TRUE.equals(user.getEnable())) {
                throw unavailable();
            }
            return new EmbeddedIdentity(app, jwt, expires, user.getId());
        } catch (RuntimeException e) {
            throw unavailable();
        }
    }

    private EmbeddedGridVO toGrid(Application app) {
        EmbeddedGridVO row = new EmbeddedGridVO();
        row.setId(app.id());
        row.setName(app.name());
        row.setAppId(app.appId());
        row.setDomain(app.domain());
        row.setSecretLength(app.secretLength());
        String secret = EncryptUtils.tryDecryptWithCurrentKey(app.encryptedSecret());
        if (secret == null) throw internal();
        row.setAppSecret(secret);
        return row;
    }

    private LinkedHashMap<Long, Application> load() {
        String value = settings.find(KEY).orElse("{}");
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw internal();
        }
    }

    private void save(Map<Long, Application> apps) {
        try {
            settings.saveJson(KEY, mapper.writeValueAsString(apps));
        } catch (JsonProcessingException e) {
            throw internal();
        }
    }

    private Application requireApp(Map<Long, Application> apps, Long id) {
        Application app = apps.get(id);
        if (app == null) throw DEException.of(ErrorCategory.NOT_FOUND, "i18n_error_not_found");
        return app;
    }

    private String newSecret(int length) {
        StringBuilder secret = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            secret.append(SECRET_CHARS.charAt(random.nextInt(SECRET_CHARS.length())));
        }
        return (String) EncryptUtils.aesEncrypt(secret.toString());
    }

    private String name(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 50) throw invalid();
        return value.strip();
    }

    private String origin(String value) {
        if (value == null || value.length() > 100) throw invalid();
        try {
            URI uri = URI.create(value.strip());
            String scheme = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            if (!List.of("http", "https").contains(scheme) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !List.of("", "/").contains(uri.getRawPath()) || port == 0 || port > 65535) throw invalid();
            boolean defaultPort = port == -1 || port == 80 && "http".equals(scheme)
                    || port == 443 && "https".equals(scheme);
            return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private int secretLength(Integer length) {
        if (length == null || length < 4 || length > 32) throw invalid();
        return length;
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    private DEException internal() {
        return DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
    }

    private DEException unavailable() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    public record Application(long id, String name, String appId, String domain,
                              int secretLength, String encryptedSecret) {}

    Long verifyControlRequest(String token) {
        return verify(token).uid();
    }

    synchronized EmbeddedIdentity verifyReadRequest(String token) {
        var identity = verify(token);
        var session = initialized.get(identity.jwt().getSignature());
        if (session == null || !session.expires().isAfter(Instant.now())
                || !session.domain().equals(identity.application().domain())) throw unavailable();
        return identity;
    }

    record EmbeddedIdentity(Application application, DecodedJWT jwt, Instant expires, Long uid) {}

    private record Initialized(String domain, Instant expires) {}
}
