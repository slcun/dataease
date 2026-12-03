package io.dataease.xpack.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.dataease.api.xpack.appearance.api.XpackAppearanceApi;
import io.dataease.api.xpack.appearance.vo.AppearanceItemVO;
import io.dataease.exception.DEException;
import io.dataease.exception.ErrorCategory;
import io.dataease.system.manage.InternalManagementAccess;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Aspect
@RestController
@RequestMapping("/appearance")
public class InternalAppearanceServer implements XpackAppearanceApi {
    private static final Set<String> IMAGE_KEYS = Set.of("web", "login", "bg", "navigate",
            "mobileLogin", "mobileLoginBg");
    private static final Set<String> TEXT_KEYS = Set.of("name", "slogan", "foot", "footContent",
            "showSlogan", "help", "showAi", "showDoc", "showAbout", "navigateBg", "themeColor",
            "customColor");
    private final InternalManagementAccess access;
    private final ObjectMapper mapper;
    private final Path path;
    private volatile Appearance current;

    public InternalAppearanceServer(InternalManagementAccess access, ObjectMapper mapper,
                                    @Value("${dataease.internal.appearance-file:/opt/dataease3.0/cx-xpack/appearance.json}")
                                    String filename) throws IOException {
        this.access = access;
        this.mapper = mapper;
        this.path = Path.of(filename).toAbsolutePath();
        current = Files.exists(path) ? mapper.readValue(path.toFile(), Appearance.class)
                : new Appearance(Map.of(), Map.of());
    }

    @Override
    public synchronized void save(List<AppearanceItemVO> items, List<MultipartFile> files) {
        access.requireAdministrator();
        Map<String, AppearanceItemVO> settings = new LinkedHashMap<>(current.settings());
        Map<String, Picture> images = new LinkedHashMap<>(current.images());
        try {
            for (AppearanceItemVO item : items) {
                if (item == null || item.getPkey() == null || item.getPval() == null
                        || item.getPval().length() > 16000) throw invalid();
                String key = item.getPkey();
                if (!IMAGE_KEYS.contains(key) && !TEXT_KEYS.contains(key)) throw invalid();
                if ("help".equals(key) && !item.getPval().isBlank()) {
                    URI url = URI.create(item.getPval());
                    if (!Set.of("http", "https").contains(String.valueOf(url.getScheme()))
                            || url.getHost() == null) throw invalid();
                }
                if (IMAGE_KEYS.contains(key)) {
                    if (item.getPval().isEmpty()) {
                        images.remove(key);
                    } else {
                        AppearanceItemVO existing = settings.get(key);
                        if (existing != null && existing.getPval().equals(item.getPval())) continue;
                        // The browser sends a temporary upload ID. Only the matching file's
                        // server-generated ID is persisted below.
                        continue;
                    }
                }
                settings.put(key, item);
            }
            if (files != null) {
                if (files.size() > IMAGE_KEYS.size()) throw invalid();
                for (MultipartFile file : files) {
                    String name = file.getOriginalFilename();
                    if (name == null || !name.contains(",")) throw invalid();
                    String key = name.substring(name.lastIndexOf(',') + 1);
                    if (!IMAGE_KEYS.contains(key) || file.getSize() > 5 * 1024 * 1024) throw invalid();
                    byte[] bytes = file.getBytes();
                    String contentType = imageType(bytes);
                    String id = UUID.randomUUID().toString();
                    images.put(key, new Picture(id, contentType, bytes));
                    AppearanceItemVO item = new AppearanceItemVO();
                    item.setPkey(key);
                    item.setPval(id);
                    item.setType("file");
                    item.setSort(1);
                    settings.put(key, item);
                }
            }
            Appearance next = new Appearance(Map.copyOf(settings), Map.copyOf(images));
            Files.createDirectories(path.getParent());
            Path temp = Files.createTempFile(path.getParent(), "appearance-", ".tmp");
            try {
                mapper.writeValue(temp.toFile(), next);
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                current = next;
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IllegalArgumentException e) {
            throw invalid();
        } catch (IOException e) {
            throw DEException.of(ErrorCategory.INTERNAL, "i18n_error_internal");
        }
    }

    @Override
    public List<AppearanceItemVO> query() {
        access.requireAdministrator();
        return List.copyOf(current.settings().values());
    }

    @Override
    @org.springframework.web.bind.annotation.GetMapping(value = "/image/{imageId}",
            produces = {"image/jpeg", "image/png", "image/gif", "image/svg+xml"})
    public ResponseEntity<byte[]> image(
            @org.springframework.web.bind.annotation.PathVariable("imageId") String imageId) {
        return current.images().values().stream().filter(picture -> picture.id().equals(imageId))
                .findFirst().map(picture -> ResponseEntity.ok()
                        .header("X-Content-Type-Options", "nosniff")
                        .header("Content-Security-Policy", "sandbox; default-src 'none'; style-src 'unsafe-inline'")
                        .contentType(MediaType.parseMediaType(picture.contentType()))
                        .body(picture.bytes()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @AfterReturning(pointcut = "execution(* io.dataease.system.manage.SysParameterManage.getUiList(..))",
            returning = "result", argNames = "result")
    public void addPublicAppearance(List<Object> result) {
        Appearance appearance = current;
        if (!appearance.settings().isEmpty()) {
            result.removeIf(item -> item instanceof Map<?, ?> entry && "community".equals(entry.get("pkey")));
            result.addAll(appearance.settings().values());
        }
    }

    private String imageType(byte[] bytes) {
        if (bytes.length >= 8 && java.util.HexFormat.of().formatHex(bytes, 0, 8).equals("89504e470d0a1a0a")) {
            return MediaType.IMAGE_PNG_VALUE;
        }
        if (bytes.length >= 3 && java.util.HexFormat.of().formatHex(bytes, 0, 3).equals("ffd8ff")) {
            return MediaType.IMAGE_JPEG_VALUE;
        }
        if (bytes.length >= 6) {
            String header = new String(bytes, 0, 6, java.nio.charset.StandardCharsets.US_ASCII);
            if ("GIF87a".equals(header) || "GIF89a".equals(header)) return MediaType.IMAGE_GIF_VALUE;
        }
        if (isSvg(bytes)) return "image/svg+xml";
        throw invalid();
    }

    private boolean isSvg(byte[] bytes) {
        try {
            var factory = javax.xml.stream.XMLInputFactory.newFactory();
            factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            var reader = factory.createXMLStreamReader(new java.io.ByteArrayInputStream(bytes));
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == javax.xml.stream.XMLStreamConstants.DTD) return false;
                    if (event == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
                        return "svg".equals(reader.getLocalName())
                                && "http://www.w3.org/2000/svg".equals(reader.getNamespaceURI());
                    }
                }
            } finally {
                reader.close();
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            return false;
        }
        return false;
    }

    private DEException invalid() {
        return DEException.of(ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
    }

    public record Appearance(Map<String, AppearanceItemVO> settings, Map<String, Picture> images) {}
    public record Picture(String id, String contentType, byte[] bytes) {}
}
