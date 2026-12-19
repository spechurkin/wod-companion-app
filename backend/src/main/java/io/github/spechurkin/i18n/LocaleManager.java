package io.github.spechurkin.i18n;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ibm.icu.text.MessageFormat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Auto-discovering localization manager with user override, en fallback chain,
 * ICU4J pluralization, and Virtual Thread WatchService hot-reload.
 */
public final class LocaleManager implements AutoCloseable {
    private static final String FALLBACK_LOCALE = "en";
    private static final List<String> BUNDLED_LOCALES = List.of("en", "ru");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record LocaleMeta(String code, String nativeName, String englishName, String direction) {}

    public record LocaleBundle(LocaleMeta meta, Map<String, String> messages) {}

    @FunctionalInterface
    public interface ReloadListener {
        void onReload(List<LocaleMeta> available);
    }

    private final Path userLocalesDir;
    private final List<ReloadListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private volatile Map<String, LocaleBundle> catalog = Map.of();
    private WatchService watchService;

    public LocaleManager(Path userLocalesDir) {
        this.userLocalesDir = userLocalesDir.toAbsolutePath().normalize();
        reload();
    }

    public void addReloadListener(ReloadListener listener) {
        listeners.add(listener);
    }

    public synchronized void reload() {
        Map<String, LocaleBundle> loaded = new TreeMap<>();

        for (String code : BUNDLED_LOCALES) {
            String path = "/locales/" + code + ".json";
            try (InputStream in = LocaleManager.class.getResourceAsStream(path)) {
                if (in != null) {
                    LocaleBundle bundle = parseBundle(MAPPER.readTree(in), code);
                    loaded.put(bundle.meta().code(), bundle);
                }
            } catch (IOException ignored) {
                // Keep loading remaining locales safely.
            }
        }

        if (Files.isDirectory(userLocalesDir)) {
            try (Stream<Path> files = Files.list(userLocalesDir)) {
                List<Path> jsonFiles = files
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .sorted()
                    .toList();
                for (Path file : jsonFiles) {
                    try {
                        String fallbackCode = stripExtension(file.getFileName().toString());
                        JsonNode root = MAPPER.readTree(Files.readAllBytes(file));
                        LocaleBundle bundle = parseBundle(root, fallbackCode);
                        loaded.put(bundle.meta().code(), bundle);
                    } catch (IOException ignored) {
                        // Malformed user locale must not crash the app.
                    }
                }
            } catch (IOException ignored) {
                // Keep bundled catalog intact.
            }
        }

        this.catalog = Collections.unmodifiableMap(loaded);
        List<LocaleMeta> available = availableLocales();
        for (ReloadListener listener : listeners) {
            listener.onReload(available);
        }
    }

    public void startHotReload() {
        if (watchService != null) {
            return;
        }
        try {
            Files.createDirectories(userLocalesDir);
            watchService = FileSystems.getDefault().newWatchService();
            userLocalesDir.register(
                watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE
            );
            Thread.ofVirtual().name("locale-hot-reload").start(this::watchLoop);
        } catch (IOException ignored) {
            // Hot-reload is optional if FS watching is unavailable.
        }
    }

    private void watchLoop() {
        while (running.get()) {
            try {
                WatchKey key = watchService.take();
                boolean relevant = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    Object ctx = event.context();
                    if (ctx != null && ctx.toString().toLowerCase(Locale.ROOT).endsWith(".json")) {
                        relevant = true;
                    }
                }
                key.reset();
                if (relevant) {
                    Thread.sleep(200);
                    reload();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ignored) {
                if (!running.get()) {
                    return;
                }
            }
        }
    }

    public List<LocaleMeta> availableLocales() {
        List<LocaleMeta> list = new ArrayList<>();
        for (LocaleBundle bundle : catalog.values()) {
            list.add(bundle.meta());
        }
        list.sort(Comparator.comparing(LocaleMeta::code));
        return list;
    }

    public LocaleBundle resolvedBundle(String requestedCode) {
        LocaleBundle enBundle = catalog.get(FALLBACK_LOCALE);
        Map<String, String> merged = new LinkedHashMap<>();
        if (enBundle != null) {
            merged.putAll(enBundle.messages());
        }

        String resolvedCode = resolveCode(requestedCode);
        LocaleBundle target = catalog.get(resolvedCode);
        if (target != null && !FALLBACK_LOCALE.equals(resolvedCode)) {
            merged.putAll(target.messages());
        }

        LocaleMeta meta = target != null
            ? target.meta()
            : (enBundle != null ? enBundle.meta() : new LocaleMeta(FALLBACK_LOCALE, "English", "English", "ltr"));
        return new LocaleBundle(meta, Collections.unmodifiableMap(merged));
    }

    public String format(String localeCode, String key, Map<String, Object> args) {
        LocaleBundle bundle = resolvedBundle(localeCode);
        String pattern = bundle.messages().get(key);
        if (pattern == null) {
            return key;
        }
        if (args == null || args.isEmpty()) {
            return pattern;
        }
        try {
            MessageFormat fmt = new MessageFormat(pattern, Locale.forLanguageTag(bundle.meta().code()));
            return fmt.format(args);
        } catch (IllegalArgumentException e) {
            return pattern;
        }
    }

    public String resolveCode(String requestedCode) {
        if (requestedCode == null || requestedCode.isBlank()) {
            return FALLBACK_LOCALE;
        }
        String normalized = requestedCode.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        Set<String> keys = catalog.keySet();
        for (String key : keys) {
            if (key.toLowerCase(Locale.ROOT).equals(normalized)) {
                return key;
            }
        }
        int dash = normalized.indexOf('-');
        if (dash > 0) {
            String base = normalized.substring(0, dash);
            for (String key : keys) {
                if (key.toLowerCase(Locale.ROOT).equals(base)) {
                    return key;
                }
            }
        }
        return FALLBACK_LOCALE;
    }

    private static LocaleBundle parseBundle(JsonNode root, String fallbackCode) {
        JsonNode metaNode = root.path("_meta");
        String code = textOrDefault(metaNode, "code", fallbackCode);
        String nativeName = textOrDefault(metaNode, "nativeName", code);
        String englishName = textOrDefault(metaNode, "englishName", nativeName);
        String direction = textOrDefault(metaNode, "direction", "ltr");

        Map<String, String> flat = new LinkedHashMap<>();
        flatten("", root, flat);
        return new LocaleBundle(
            new LocaleMeta(code, nativeName, englishName, direction),
            Collections.unmodifiableMap(flat)
        );
    }

    private static void flatten(String prefix, JsonNode node, Map<String, String> out) {
        if (node == null || !node.isObject()) {
            return;
        }
        node.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            if (prefix.isEmpty() && "_meta".equals(key)) {
                return;
            }
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            JsonNode value = entry.getValue();
            if (value.isObject()) {
                flatten(fullKey, value, out);
            } else if (value.isValueNode() && !value.isNull()) {
                out.put(fullKey, value.asText());
            }
        });
    }

    private static String textOrDefault(JsonNode node, String field, String defaultValue) {
        JsonNode v = node.path(field);
        return (v.isTextual() && !v.asText().isBlank()) ? v.asText() : defaultValue;
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    @Override
    public void close() {
        running.set(false);
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ignored) {
                // Closing watch service on shutdown.
            }
        }
    }
}
