package io.github.spechurkin.i18n;

import com.fasterxml.jackson.databind.DeserializationFeature;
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
 * Auto-discovering localization manager with user override, en fallback chain, ICU4J pluralization,
 * and Virtual Thread WatchService hot-reload.
 */
public final class LocaleManager implements AutoCloseable {

    private static final String FALLBACK_LOCALE = "en";
    private static final List<String> BUNDLED_LOCALES = List.of("en", "ru");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final Path userLocalesDir;
    private final List<ReloadListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private volatile Map<String, LocaleBundle> catalog = Map.of();
    private WatchService watchService;

    public LocaleManager(Path userLocalesDir) {
        this.userLocalesDir = userLocalesDir.toAbsolutePath().normalize();
        reload();
    }

    private static LocaleBundle parseBundle(JsonNode root, String fallbackCode) {
        JsonNode metaNode = root.path("_meta");
        String code = canonicalLocaleCode(textOrDefault(metaNode, "code", fallbackCode));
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
        node.properties().forEach(entry -> {
            String key = entry.getKey();
            if (prefix.isEmpty() && "_meta".equals(key)) {
                return;
            }
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            JsonNode value = entry.getValue();
            if (value.isObject()) {
                flatten(fullKey, value, out);
            } else if (value.isValueNode() && !value.isNull() && !value.asText().isBlank()) {
                out.put(fullKey, value.asText());
            }
        });
    }

    private static String textOrDefault(JsonNode node, String field, String defaultValue) {
        JsonNode v = node.path(field);
        return (v.isTextual() && !v.asText().isBlank()) ? v.asText() : defaultValue;
    }

    private static String canonicalLocaleCode(String code) {
        try {
            String tag = new Locale.Builder().setLanguageTag(code.trim().replace('_', '-'))
                    .build().toLanguageTag();
            String language = tag.split("-", 2)[0];
            if (!language.matches("(?i)[a-z]{2,3}|[a-z]{5,8}")) {
                throw new IllegalArgumentException("Invalid locale code");
            }
            return tag;
        } catch (java.util.IllformedLocaleException e) {
            throw new IllegalArgumentException("Invalid locale code", e);
        }
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private static String resolveCode(String requestedCode, Set<String> keys) {
        if (requestedCode == null || requestedCode.isBlank()) {
            return FALLBACK_LOCALE;
        }
        String normalized;
        try {
            normalized = canonicalLocaleCode(requestedCode).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ignored) {
            return FALLBACK_LOCALE;
        }
        String exact = findExactCode(normalized, keys);
        if (exact != null) {
            return exact;
        }
        int dash = normalized.indexOf('-');
        if (dash > 0) {
            String base = findExactCode(normalized.substring(0, dash), keys);
            if (base != null) {
                return base;
            }
        }
        return FALLBACK_LOCALE;
    }

    private static String findExactCode(String code, Set<String> keys) {
        String normalized = code.replace('_', '-');
        return keys.stream().filter(key -> key.replace('_', '-').equalsIgnoreCase(normalized))
                .findFirst().orElse(null);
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
            } catch (IOException | IllegalArgumentException ignored) {
                // Keep loading remaining locales safely.
            }
        }

        if (Files.isDirectory(userLocalesDir)) {
            try (Stream<Path> files = Files.list(userLocalesDir)) {
                List<Path> jsonFiles = files
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)
                                .endsWith(".json"))
                        .sorted()
                        .toList();
                for (Path file : jsonFiles) {
                    try {
                        String fallbackCode = stripExtension(file.getFileName().toString());
                        JsonNode root = MAPPER.reader()
                                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                                .readTree(Files.readAllBytes(file));
                        if (root == null || !root.isObject()) {
                            continue;
                        }
                        LocaleBundle bundle = parseBundle(root, fallbackCode);
                        String existingCode = findExactCode(bundle.meta().code(), loaded.keySet());
                        if (existingCode != null) {
                            LocaleBundle base = loaded.get(existingCode);
                            Map<String, String> messages = new LinkedHashMap<>(base.messages());
                            messages.putAll(bundle.messages());
                            JsonNode meta = root.path("_meta");
                            bundle = new LocaleBundle(new LocaleMeta(existingCode,
                                    textOrDefault(meta, "nativeName", base.meta().nativeName()),
                                    textOrDefault(meta, "englishName", base.meta().englishName()),
                                    textOrDefault(meta, "direction", base.meta().direction())),
                                    Collections.unmodifiableMap(messages));
                        }
                        loaded.put(bundle.meta().code(), bundle);
                    } catch (IOException | IllegalArgumentException ignored) {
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
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW
                            || ctx != null && ctx.toString().toLowerCase(Locale.ROOT)
                            .endsWith(".json")) {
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
        Map<String, LocaleBundle> available = catalog;
        LocaleBundle enBundle = available.get(FALLBACK_LOCALE);
        Map<String, String> merged = new LinkedHashMap<>();
        if (enBundle != null) {
            merged.putAll(enBundle.messages());
        }

        String resolvedCode = resolveCode(requestedCode, available.keySet());
        String normalizedCode = resolvedCode.replace('_', '-');
        int separator = normalizedCode.indexOf('-');
        if (separator > 0) {
            String baseCode = findExactCode(normalizedCode.substring(0, separator),
                    available.keySet());
            if (baseCode != null && !FALLBACK_LOCALE.equalsIgnoreCase(baseCode)) {
                merged.putAll(available.get(baseCode).messages());
            }
        }
        LocaleBundle target = available.get(resolvedCode);
        if (target != null && !FALLBACK_LOCALE.equals(resolvedCode)) {
            merged.putAll(target.messages());
        }

        LocaleMeta meta = target != null
                ? target.meta()
                : (enBundle != null ? enBundle.meta()
                        : new LocaleMeta(FALLBACK_LOCALE, "English", "English", "ltr"));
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
            MessageFormat fmt = new MessageFormat(pattern,
                    Locale.forLanguageTag(bundle.meta().code()));
            return fmt.format(args);
        } catch (IllegalArgumentException e) {
            return pattern;
        }
    }

    public String resolveCode(String requestedCode) {
        return resolveCode(requestedCode, catalog.keySet());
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

    @FunctionalInterface
    public interface ReloadListener {

        void onReload(List<LocaleMeta> available);
    }

    public record LocaleMeta(String code, String nativeName, String englishName, String direction) {

    }

    public record LocaleBundle(LocaleMeta meta, Map<String, String> messages) {

    }
}
