package io.dataease.xpack.server;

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
import io.dataease.utils.EncryptUtils;
import io.dataease.utils.IDUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    public InternalEmbeddedServer(InternalSettings settings, InternalManagementAccess access, ObjectMapper mapper) {
        this.settings = settings;
        this.access = access;
        this.mapper = mapper;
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
    public void initIframe(EmbeddedOrigin origin) {
        throw unavailable();
    }

    @Override
    public Map<String, Object> getTokenArgs() {
        throw unavailable();
    }

    @Override
    public void logout() {
        throw unavailable();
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
}
