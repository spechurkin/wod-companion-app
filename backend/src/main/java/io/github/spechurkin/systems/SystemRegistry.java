package io.github.spechurkin.systems;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Loads and serves bundled SystemManifest definitions.
 */
public final class SystemRegistry {

    private static final List<String> BUNDLED_SYSTEMS = List.of(
            "v20/vtm-v20",
            "revised/vtm-revised"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Map<String, SystemManifest> manifests;

    public SystemRegistry() {
        Map<String, SystemManifest> loaded = new LinkedHashMap<>();
        for (String resourcePath : BUNDLED_SYSTEMS) {
            String path = "/systems/" + resourcePath + ".json";
            try (InputStream in = SystemRegistry.class.getResourceAsStream(path)) {
                if (in == null) {
                    throw new IllegalStateException("Missing bundled system manifest: " + path);
                }
                SystemManifest manifest = MAPPER.readValue(in, SystemManifest.class);
                validateManifest(manifest, resourcePath, path);
                if (loaded.putIfAbsent(manifest.id(), manifest) != null) {
                    throw new IllegalStateException(
                            "Duplicate bundled system id " + manifest.id() + " in " + path);
                }
            } catch (IOException e) {
                throw new IllegalStateException("Failed to load system manifest " + path, e);
            }
        }
        this.manifests = Collections.unmodifiableMap(loaded);
    }

    private static void validateManifest(
            SystemManifest manifest, String resourcePath, String path) {
        if (manifest.id() == null || manifest.id().isBlank()
                || manifest.edition() == null || manifest.edition().isBlank()
                || !resourcePath.startsWith(manifest.edition() + "/")
                || manifest.titleKey() == null || manifest.titleKey().isBlank()
                || manifest.skinId() == null || manifest.skinId().isBlank()
                || manifest.sections() == null || manifest.sections().isEmpty()) {
            throw new IllegalStateException("Invalid bundled system manifest: " + path);
        }
    }

    public SystemManifest require(String systemId) {
        SystemManifest m = manifests.get(systemId);
        if (m == null) {
            throw new IllegalArgumentException("Unknown system id: " + systemId);
        }
        return m;
    }

    public Optional<SystemManifest> find(String systemId) {
        return Optional.ofNullable(manifests.get(systemId));
    }

    public Optional<SystemManifest> findByVtmclKey(String vtmclKey) {
        if (vtmclKey == null || vtmclKey.isBlank()) {
            return Optional.empty();
        }
        return manifests.values().stream()
                .filter(m -> m.interopProfile() != null && vtmclKey.equalsIgnoreCase(
                        m.interopProfile().vtmclSystemKey()))
                .findFirst();
    }

    public List<SystemManifest.SystemSummary> summaries() {
        List<SystemManifest.SystemSummary> list = new ArrayList<>();
        for (SystemManifest m : manifests.values()) {
            list.add(m.toSummary());
        }
        return list;
    }

    public List<SystemManifest> all() {
        return List.copyOf(manifests.values());
    }
}
