package io.dataease.xpack.plugin;

import io.dataease.api.xpack.plugin.PluginApi;
import io.dataease.api.xpack.plugin.dto.PluginEditor;
import io.dataease.api.xpack.plugin.dto.PluginInstallConfirm;
import io.dataease.api.xpack.plugin.vo.PluginInstallCheck;
import io.dataease.api.xpack.plugin.vo.PluginVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.login.InternalPasswordUtils;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.manage.InternalManagementAccess;
import io.dataease.utils.RsaUtils;
import io.dataease.utils.ServletUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/plugin")
public class InternalPluginServer implements PluginApi {
    private static final long TICKET_TTL = 120_000;
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private final InternalPluginRegistry registry;
    private final PluginArchiveInspector inspector;
    private final InternalManagementAccess access;
    private final SysUserRepository users;
    private final Set<String> trusted;
    private final Map<String, Ticket> tickets = new LinkedHashMap<>();

    public InternalPluginServer(InternalPluginRegistry registry, PluginArchiveInspector inspector,
                                InternalManagementAccess access, SysUserRepository users,
                                @Value("${dataease.internal.plugin-trusted-sha256:}") String trusted) {
        this.registry = registry;
        this.inspector = inspector;
        this.access = access;
        this.users = users;
        this.trusted = Arrays.stream(trusted.split(",")).map(String::strip)
                .map(value -> value.toLowerCase(Locale.ROOT)).filter(value -> value.matches("[0-9a-f]{64}"))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public synchronized OperationAuthorization authorize(OperationConfirmation request) {
        access.requireAdministrator();
        Long uid = V3UserUtil.getUid();
        if (uid == null || V3UserUtil.getLink() != null || request == null || request.password() == null
                || request.action() == null || !Set.of("prepare", "install", "update", "uninstall").contains(request.action())) {
            throw failure(ErrorCategory.VALIDATION, "confirmation_invalid");
        }
        var user = users.findById(uid).orElseThrow(this::denied);
        String password = RsaUtils.decryptStr(request.password());
        if (password == null || !InternalPasswordUtils.matches(password, user.getPwdHash())) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_plugin_password_incorrect");
        }
        String digest = normalize(request.digest());
        String target = normalize(request.target());
        if ("uninstall".equals(request.action())) {
            if (!digest.isEmpty()) throw failure(ErrorCategory.VALIDATION, "confirmation_invalid");
        } else {
            if (trusted.isEmpty()) throw failure(ErrorCategory.FORBIDDEN, "trust_not_configured");
            if (!trusted.contains(digest)) throw failure(ErrorCategory.FORBIDDEN, "file_not_trusted");
        }
        long now = System.currentTimeMillis();
        tickets.values().removeIf(ticket -> ticket.expiresAt() <= now || ticket.uid().equals(uid));
        if (tickets.size() >= 128) throw failure(ErrorCategory.CONFLICT, "confirmation_busy");
        String session = UUID.randomUUID().toString();
        String token = UUID.randomUUID().toString();
        long expires = now + TICKET_TTL;
        tickets.put(token, new Ticket(uid, session, request.action(), target, digest, expires));
        return new OperationAuthorization(session, token, expires);
    }

    @Override
    public synchronized List<PluginVO> query() {
        access.requireAdministrator();
        return installed().values().stream().map(Installed::view).toList();
    }

    @Override
    public synchronized void install(MultipartFile file) {
        accept("install", "", file);
    }

    @Override
    public synchronized PluginInstallCheck prepare(PluginEditor request, MultipartFile file) {
        accept("prepare", request == null ? "" : normalize(request.getId()), file);
        return new PluginInstallCheck(null, List.of());
    }

    @Override
    public synchronized void update(PluginEditor request, MultipartFile file) {
        if (request == null || normalize(request.getId()).isBlank()) throw invalid();
        accept("update", request.getId(), file);
    }

    @Override
    public synchronized void uninstall(String id) {
        consume("uninstall", id, "");
        var item = installed().get(id);
        if (item == null) throw invalid();
        try {
            // Running plugin instances keep their original archive until restart.
            Files.move(item.path(), item.path().resolveSibling(item.path().getFileName() + ".retired"),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            throw invalid();
        }
    }

    @Override
    public void confirm(PluginInstallConfirm request) {
        access.requireAdministrator();
        throw invalid();
    }

    @Override
    public void cancel(String operation) {
        access.requireAdministrator();
        throw invalid();
    }

    private void accept(String action, String id, MultipartFile file) {
        access.requireAdministrator();
        if (file == null || file.isEmpty()) throw failure(ErrorCategory.VALIDATION, "file_empty");
        if (file.getSize() > MAX_BYTES) throw failure(ErrorCategory.VALIDATION, "file_too_large");
        Path temp = null;
        try {
            Path dir = Files.createDirectories(registry.directory());
            temp = Files.createTempFile(dir, "incoming-", ".tmp");
            file.transferTo(temp.toAbsolutePath());
            String digest = digest(temp);
            consume(action, id, digest);
            PluginArchiveInspector.Descriptor descriptor;
            try {
                descriptor = inspector.inspect(temp);
            } catch (java.io.IOException e) {
                throw failure(ErrorCategory.VALIDATION, "archive_invalid");
            }
            try {
                registry.requireCompatible(descriptor);
            } catch (java.io.IOException e) {
                throw failure(ErrorCategory.VALIDATION, "version_incompatible");
            }
            var current = installed();
            Path destination = dir.resolve(descriptor.moduleName() + ".jar");
            if (id.isEmpty()) {
                if (Files.exists(destination) || registry.script(descriptor.moduleName()) != null) {
                    throw failure(ErrorCategory.CONFLICT, "already_installed");
                }
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE);
                try {
                    registry.register(destination);
                } catch (Exception | LinkageError e) {
                    Files.deleteIfExists(destination);
                    throw failure(ErrorCategory.VALIDATION, "load_failed");
                }
            } else {
                var old = current.get(id);
                if (old == null || !old.path().equals(destination)) {
                    throw failure(ErrorCategory.VALIDATION, "update_target_mismatch");
                }
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (DEException e) {
            throw e;
        } catch (Exception e) {
            throw failure(ErrorCategory.INTERNAL, "save_failed");
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (java.io.IOException ignored) { }
            }
        }
    }

    private Map<String, Installed> installed() {
        Map<String, Installed> result = new LinkedHashMap<>();
        Path dir = registry.directory();
        if (!Files.isDirectory(dir)) return result;
        try (var paths = Files.list(dir)) {
            for (Path path : paths.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList()) {
                var description = inspector.inspect(path);
                var data = description.metadata();
                byte[] key = MessageDigest.getInstance("SHA-256")
                        .digest(description.moduleName().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                long id = java.nio.ByteBuffer.wrap(key).getLong() & Long.MAX_VALUE;
                var vo = new PluginVO(id, data.path("name").asText(), data.path("flag").asText(),
                        description.icon(), data.path("version").asText(), Files.getLastModifiedTime(path).toMillis(),
                        data.path("developer").asText());
                if (result.putIfAbsent(Long.toString(id), new Installed(path, vo)) != null) throw invalid();
            }
            return result;
        } catch (Exception e) {
            throw invalid();
        }
    }

    private static String digest(Path path) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) != -1; ) hash.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private void consume(String action, String target, String digest) {
        access.requireAdministrator();
        String token = ServletUtils.getHead("X-DE-Plugin-Confirmation");
        var ticket = tickets.remove(token);
        if (ticket == null || ticket.expiresAt() <= System.currentTimeMillis()
                || !ticket.uid().equals(V3UserUtil.getUid()) || V3UserUtil.getLink() != null
                || !ticket.session().equals(ServletUtils.getHead("X-DE-Plugin-Session"))
                || !ticket.action().equals(action) || !ticket.target().equals(target)
                || !ticket.digest().equals(digest)) {
            throw DEException.of(ErrorCategory.FORBIDDEN, "i18n_plugin_confirmation_expired");
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value;
    }

    private DEException denied() {
        return DEException.of(ErrorCategory.FORBIDDEN, "i18n_error_forbidden");
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    private DEException failure(ErrorCategory category, String reason) {
        String message = ResourceBundle.getBundle("cx_plugin_messages", LocaleContextHolder.getLocale(),
                InternalPluginServer.class.getClassLoader()).getString(reason);
        return new DEException(category.code(), message).setCategory(category)
                .setMessageKey("i18n_cx_plugin_" + reason);
    }

    private record Installed(Path path, PluginVO view) { }
    private record Ticket(Long uid, String session, String action, String target, String digest, long expiresAt) { }
}
