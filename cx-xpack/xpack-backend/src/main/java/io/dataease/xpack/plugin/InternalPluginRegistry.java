package io.dataease.xpack.plugin;

import io.dataease.extensions.datasource.api.PluginManageApi;
import io.dataease.extensions.datasource.plugin.DataEaseDatasourcePlugin;
import io.dataease.extensions.datasource.vo.XpackPluginsDatasourceVO;
import io.dataease.extensions.view.plugin.DataEaseChartPlugin;
import io.dataease.extensions.view.vo.XpackPluginsViewVO;
import io.dataease.plugins.template.DataEasePlugin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.stereotype.Component;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

@Component
public class InternalPluginRegistry implements PluginManageApi {
    private final PluginArchiveInspector inspector;
    private final AutowireCapableBeanFactory beans;
    private final Path directory;
    private final String platformVersion;
    private final Map<String, Loaded> active = new ConcurrentHashMap<>();

    public InternalPluginRegistry(PluginArchiveInspector inspector, AutowireCapableBeanFactory beans,
                                  @Value("${dataease.internal.plugin-directory:/opt/dataease3.0/data/plugin/cx}") String directory,
                                  @Value("${dataease.version}") String platformVersion) {
        this.inspector = inspector;
        this.beans = beans;
        this.directory = Path.of(directory);
        this.platformVersion = platformVersion;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void restore() throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".jar")).sorted().toList()) {
                try {
                    register(file);
                } catch (Exception | LinkageError e) {
                    LoggerFactory.getLogger(getClass()).warn("Could not register plugin {}", file.getFileName(), e);
                }
            }
        }
    }

    public synchronized void register(Path file) throws Exception {
        var descriptor = inspector.inspect(file);
        requireCompatible(descriptor);
        if (active.containsKey(descriptor.moduleName())) throw new IOException("Plugin already registered");
        String kind = descriptor.metadata().path("flag").asText();
        Class<?> contract = "ds".equals(kind) ? DataEaseDatasourcePlugin.class : DataEaseChartPlugin.class;
        // Keep the runtime archive stable while install storage is updated for the next restart.
        Path snapshot = Files.createTempFile("cx-plugin-", ".jar");
        snapshot.toFile().deleteOnExit();
        Files.copy(file, snapshot, StandardCopyOption.REPLACE_EXISTING);
        var loader = new URLClassLoader(new URL[] {snapshot.toUri().toURL()}, getClass().getClassLoader());
        boolean registered = false;
        try (JarFile jar = new JarFile(snapshot.toFile())) {
            Class<?> implementation = null;
            for (var entry : jar.stream().filter(e -> e.getName().startsWith("io/dataease/extensions/")
                    && e.getName().endsWith("Plugin.class") && !e.getName().contains("$")).toList()) {
                String name = entry.getName().substring(0, entry.getName().length() - 6).replace('/', '.');
                Class<?> candidate = Class.forName(name, false, loader);
                if (candidate.getClassLoader() == loader && contract.isAssignableFrom(candidate)
                        && !Modifier.isAbstract(candidate.getModifiers())) {
                    if (implementation != null) throw new IOException("Multiple plugin implementations");
                    implementation = candidate;
                }
            }
            if (implementation == null) throw new IOException("Plugin implementation missing");
            String script;
            var scriptEntry = jar.getJarEntry("static/de2api/" + descriptor.moduleName() + ".js");
            try (var input = jar.getInputStream(scriptEntry)) {
                int limit = 16 * 1024 * 1024;
                byte[] content = input.readNBytes(limit + 1);
                if (content.length > limit) throw new IOException("Plugin script too large");
                script = new String(content, StandardCharsets.UTF_8);
            }
            var instance = (DataEasePlugin) beans.createBean(implementation);
            if (instance instanceof DataEaseDatasourcePlugin datasource) datasource.loadPlugin();
            else ((DataEaseChartPlugin) instance).loadPlugin();
            active.put(descriptor.moduleName(), new Loaded(instance, script, loader));
            registered = true;
        } finally {
            if (!registered) {
                loader.close();
                Files.deleteIfExists(snapshot);
            }
        }
    }

    public String script(String module) {
        var plugin = active.get(module);
        return plugin == null ? null : plugin.script();
    }

    Path directory() {
        return directory;
    }

    void requireCompatible(PluginArchiveInspector.Descriptor descriptor) throws IOException {
        int[] host = versionParts(platformVersion);
        int[] required = versionParts(descriptor.metadata().path("requireVersion").asText());
        if (host[0] != required[0]) throw new IOException("Plugin requires a different major version");
        if (host[1] < required[1] || (host[1] == required[1] && host[2] < required[2])) {
            throw new IOException("Plugin requires a newer host version");
        }
    }

    private int[] versionParts(String version) throws IOException {
        var matcher = java.util.regex.Pattern.compile("v?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})(?:[-+].*)?")
                .matcher(version);
        if (!matcher.matches()) throw new IOException("Invalid plugin or host version");
        return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))};
    }

    @Override
    public List<XpackPluginsDatasourceVO> queryPluginDs() {
        return active.values().stream().map(Loaded::instance).filter(DataEaseDatasourcePlugin.class::isInstance)
                .map(DataEaseDatasourcePlugin.class::cast).map(DataEaseDatasourcePlugin::getConfig).toList();
    }

    public List<XpackPluginsViewVO> views() {
        return active.values().stream().map(Loaded::instance).filter(DataEaseChartPlugin.class::isInstance)
                .map(DataEaseChartPlugin.class::cast).map(DataEaseChartPlugin::getConfig).toList();
    }

    private record Loaded(DataEasePlugin instance, String script, URLClassLoader loader) { }
}
