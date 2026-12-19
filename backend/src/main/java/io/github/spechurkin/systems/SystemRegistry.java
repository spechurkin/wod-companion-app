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
 * Loads and serves SystemManifest definitions. MVP Stage 1 registers vtm-v20.
 */
public final class SystemRegistry {
    private static final List<String> BUNDLED_SYSTEMS = List.of("vtm-v20");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Map<String, SystemManifest> manifests;

    public SystemRegistry() {
        Map<String, SystemManifest> loaded = new LinkedHashMap<>();
        for (String id : BUNDLED_SYSTEMS) {
            String path = "/systems/" + id + ".json";
            try (InputStream in = SystemRegistry.class.getResourceAsStream(path)) {
                if (in == null) {
                    throw new IllegalStateException("Missing bundled system manifest: " + path);
                }
                SystemManifest manifest = MAPPER.readValue(in, SystemManifest.class);
                loaded.put(manifest.id(), manifest);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to load system manifest " + path, e);
            }
        }
        this.manifests = Collections.unmodifiableMap(loaded);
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
            .filter(m -> m.interopProfile() != null && vtmclKey.equalsIgnoreCase(m.interopProfile().vtmclSystemKey()))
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
