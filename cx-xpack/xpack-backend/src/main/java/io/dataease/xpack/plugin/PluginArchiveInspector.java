package io.dataease.xpack.plugin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Reads the public SDK descriptor without extracting or loading plugin code. */
@Component
public class PluginArchiveInspector {
    private static final long MAX_ARCHIVE_BYTES = 64L * 1024 * 1024;
    private static final int MAX_DESCRIPTOR_BYTES = 128 * 1024;
    private static final int MAX_ICON_BYTES = 256 * 1024;
    private static final int MAX_ENTRIES = 100_000;
    private final ObjectMapper mapper;

    public PluginArchiveInspector(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Descriptor inspect(Path path) throws IOException {
        long length = Files.size(path);
        if (length == 0 || length > MAX_ARCHIVE_BYTES) {
            throw new IOException("Invalid plugin archive size");
        }
        try (JarFile archive = new JarFile(path.toFile(), false)) {
            if (archive.size() > MAX_ENTRIES) throw new IOException("Too many plugin archive entries");
            Set<String> names = new HashSet<>();
            JarEntry descriptor = null;
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String name = entry.getName();
                if (!names.add(name) || name.startsWith("/") || name.contains("\\")
                        || name.indexOf(':') >= 0 || Path.of(name).normalize().startsWith("..")) {
                    throw new IOException("Invalid or duplicate plugin archive entry");
                }
                if (!entry.isDirectory() && name.matches("plugin/extensions[^/]*\\.json")) {
                    if (descriptor != null) throw new IOException("Multiple plugin descriptors");
                    descriptor = entry;
                }
            }
            if (descriptor == null) throw new IOException("Missing plugin descriptor");
            try (var stream = archive.getInputStream(descriptor)) {
                byte[] bytes = stream.readNBytes(MAX_DESCRIPTOR_BYTES + 1);
                if (bytes.length > MAX_DESCRIPTOR_BYTES) throw new IOException("Plugin descriptor is too large");
                JsonNode metadata = mapper.readTree(bytes);
                if (metadata == null || !metadata.isObject()) throw new IOException("Invalid plugin descriptor");
                String module = metadata.path("moduleName").asText("");
                if (!module.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")) {
                    throw new IOException("Invalid plugin module name");
                }
                String kind = metadata.path("flag").asText("");
                if (!Set.of("ds", "view").contains(kind)
                        || !module.startsWith("extensions-" + kind + "-")
                        || !descriptor.getName().equals("plugin/" + module + ".json")
                        || !metadata.path("config").isObject()
                        || metadata.path("name").asText("").isBlank()
                        || metadata.path("version").asText("").isBlank()
                        || metadata.path("requireVersion").asText("").isBlank()) {
                    throw new IOException("Invalid or unsupported plugin descriptor");
                }
                String script = "static/de2api/" + module + ".js";
                var scriptEntry = archive.getJarEntry(script);
                if (scriptEntry == null || scriptEntry.isDirectory()
                        || scriptEntry.getSize() <= 0 || scriptEntry.getSize() > 16L * 1024 * 1024) {
                    throw new IOException("Missing or oversized plugin script");
                }
                return new Descriptor(module, metadata, readIcon(archive, module));
            }
        }
    }

    /** 插件包内 plugin/&lt;module&gt;.svg 是插件自己的图标；缺失或异常时返回 null，由前端回退默认图标。 */
    private String readIcon(JarFile archive, String module) throws IOException {
        var entry = archive.getJarEntry("plugin/" + module + ".svg");
        if (entry == null || entry.isDirectory() || entry.getSize() <= 0
                || entry.getSize() > MAX_ICON_BYTES) {
            return null;
        }
        try (var stream = archive.getInputStream(entry)) {
            byte[] bytes = stream.readNBytes(MAX_ICON_BYTES + 1);
            if (bytes.length > MAX_ICON_BYTES) return null;
            String svg = new String(bytes, StandardCharsets.UTF_8);
            if (!svg.contains("<svg")) return null;
            // 去掉 DOCTYPE，避免外部实体声明进入前端渲染链路
            return svg.replaceAll("(?is)<!DOCTYPE[^>]*>", "").trim();
        }
    }

    public record Descriptor(String moduleName, JsonNode metadata, String icon) { }
}
