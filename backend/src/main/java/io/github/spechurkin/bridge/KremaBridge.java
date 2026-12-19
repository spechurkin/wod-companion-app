package io.github.spechurkin.bridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.i18n.LocaleManager;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterWorkspace;
import io.github.spechurkin.workspace.TraitPatch;

import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single typed IPC entrypoint between frontend and Java 25 domain modules.
 * Designed to plug straight into Krema @KremaCommand once Krema artifacts are enabled.
 */
public final class KremaBridge {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SETTING_THEME = "app.theme";
    private static final String SETTING_LOCALE = "app.locale";

    public record AppSettings(String theme, String localeCode) {}

    public record BootstrapResponse(
        AppSettings settings,
        List<LocaleManager.LocaleMeta> locales,
        LocaleManager.LocaleBundle activeBundle,
        List<SystemManifest.SystemSummary> systems,
        SystemManifest activeManifest,
        List<StorageEngine.CharacterSummaryRow> characterSummaries,
        CharacterWorkspace.CharacterState activeCharacter
    ) {}

    public record BridgeEvent(String type, Object payload) {}

    @FunctionalInterface
    public interface EventSink {
        void emit(BridgeEvent event);
    }

    private final StorageEngine storage;
    private final SystemRegistry systems;
    private final CharacterWorkspace workspace;
    private final InteropCodec interop;
    private final LocaleManager locales;
    private final MediaStore mediaStore;
    private final List<EventSink> sinks = new CopyOnWriteArrayList<>();

    public KremaBridge(
        StorageEngine storage,
        SystemRegistry systems,
        CharacterWorkspace workspace,
        InteropCodec interop,
        LocaleManager locales,
        MediaStore mediaStore
    ) {
        this.storage = storage;
        this.systems = systems;
        this.workspace = workspace;
        this.interop = interop;
        this.locales = locales;
        this.mediaStore = mediaStore;

        this.locales.addReloadListener(available -> {
            AppSettings settings = loadSettings();
            LocaleManager.LocaleBundle bundle = this.locales.resolvedBundle(settings.localeCode());
            emit(new BridgeEvent("LocalesReloaded", Map.of(
                "available", available,
                "activeBundle", bundle
            )));
        });
    }

    public void addEventSink(EventSink sink) {
        sinks.add(sink);
    }

    public void removeEventSink(EventSink sink) {
        sinks.remove(sink);
    }

    private void emit(BridgeEvent event) {
        for (EventSink sink : sinks) {
            sink.emit(event);
        }
    }

    public Object dispatch(String commandName, JsonNode payload) {
        if (commandName == null || commandName.isBlank()) {
            throw new IllegalArgumentException("Missing command name");
        }
        return switch (commandName) {
            case "BootstrapApp" -> bootstrap();
            case "CreateCharacter" -> {
                String systemId = text(payload, "systemId", "vtm-v20");
                String initialName = text(payload, "initialName", "");
                CharacterWorkspace.CharacterState state = workspace.create(systemId, initialName);
                yield Map.of(
                    "activeCharacter", state,
                    "characterSummaries", workspace.listSummaries()
                );
            }
            case "LoadCharacter" -> {
                String id = requiredText(payload, "characterId");
                yield workspace.load(id)
                    .orElseThrow(() -> new IllegalArgumentException("Character not found: " + id));
            }
            case "ApplyCharacterPatch" -> {
                String id = requiredText(payload, "characterId");
                List<TraitPatch> patches = readPatches(payload.path("patches"));
                CharacterWorkspace.CharacterState state = workspace.applyPatches(id, patches);
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "DeleteCharacter" -> {
                String id = requiredText(payload, "characterId");
                boolean deleted = workspace.delete(id);
                yield Map.of(
                    "deleted", deleted,
                    "characterSummaries", workspace.listSummaries()
                );
            }
            case "ImportCharacterJson" -> {
                String rawJson = requiredText(payload, "rawJson");
                CharacterDocument imported = interop.importJson(rawJson);
                CharacterWorkspace.CharacterState state = workspace.save(imported);
                yield Map.of(
                    "activeCharacter", state,
                    "characterSummaries", workspace.listSummaries()
                );
            }
            case "ExportCharacterJson" -> {
                String id = requiredText(payload, "characterId");
                boolean embedPortrait = payload.path("embedPortrait").asBoolean(true);
                CharacterWorkspace.CharacterState state = workspace.load(id)
                    .orElseThrow(() -> new IllegalArgumentException("Character not found: " + id));
                String json = interop.exportJson(state.character(), embedPortrait);
                yield Map.of("json", json, "fileName", safeFileName(state.character().name()) + ".vtmcl.json");
            }
            case "SetCharacterPortrait" -> {
                String id = requiredText(payload, "characterId");
                String mimeType = requiredText(payload, "mimeType");
                String base64 = requiredText(payload, "base64");
                byte[] bytes = Base64.getDecoder().decode(base64);
                MediaRef ref = mediaStore.storeBytes(mimeType, bytes);
                CharacterWorkspace.CharacterState state = workspace.setPortrait(id, ref);
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "ClearCharacterPortrait" -> {
                String id = requiredText(payload, "characterId");
                CharacterWorkspace.CharacterState state = workspace.setPortrait(id, null);
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "UpdateAppSettings" -> {
                AppSettings current = loadSettings();
                String theme = payload.hasNonNull("theme") ? payload.path("theme").asText() : current.theme();
                theme = "dark".equals(theme) ? "dark" : "light";
                String localeCode = payload.hasNonNull("localeCode")
                    ? locales.resolveCode(payload.path("localeCode").asText())
                    : current.localeCode();
                saveSettings(new AppSettings(theme, localeCode));
                LocaleManager.LocaleBundle bundle = locales.resolvedBundle(localeCode);
                yield Map.of(
                    "settings", new AppSettings(theme, localeCode),
                    "locales", locales.availableLocales(),
                    "activeBundle", bundle
                );
            }
            default -> throw new IllegalArgumentException("Unknown command: " + commandName);
        };
    }

    public BootstrapResponse bootstrap() {
        AppSettings settings = loadSettings();
        List<StorageEngine.CharacterSummaryRow> summaries = workspace.listSummaries();
        CharacterWorkspace.CharacterState active;
        if (summaries.isEmpty()) {
            active = workspace.create("vtm-v20", "");
            summaries = workspace.listSummaries();
        } else {
            active = workspace.load(summaries.getFirst().id())
                .orElseGet(() -> workspace.create("vtm-v20", ""));
        }
        return new BootstrapResponse(
            settings,
            locales.availableLocales(),
            locales.resolvedBundle(settings.localeCode()),
            systems.summaries(),
            systems.require("vtm-v20"),
            summaries,
            active
        );
    }

    public AppSettings loadSettings() {
        String theme = storage.getSetting(SETTING_THEME).map(this::unwrapJsonString).orElse("light");
        String locale = storage.getSetting(SETTING_LOCALE).map(this::unwrapJsonString).orElse("ru");
        return new AppSettings(
            "dark".equals(theme) ? "dark" : "light",
            locales.resolveCode(locale)
        );
    }

    private void saveSettings(AppSettings settings) {
        try {
            storage.setSetting(SETTING_THEME, MAPPER.writeValueAsString(settings.theme()));
            storage.setSetting(SETTING_LOCALE, MAPPER.writeValueAsString(settings.localeCode()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to persist settings", e);
        }
    }

    private String unwrapJsonString(String raw) {
        try {
            return MAPPER.readValue(raw, String.class);
        } catch (IOException e) {
            return raw;
        }
    }

    private static List<TraitPatch> readPatches(JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        try {
            return MAPPER.convertValue(
                node,
                MAPPER.getTypeFactory().constructCollectionType(List.class, TraitPatch.class)
            );
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid patches payload", e);
        }
    }

    private static String text(JsonNode node, String key, String fallback) {
        JsonNode v = node.path(key);
        return v.isTextual() ? v.asText() : fallback;
    }

    private static String requiredText(JsonNode node, String key) {
        JsonNode v = node.path(key);
        if (!v.isTextual() || v.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + key);
        }
        return v.asText();
    }

    private static String safeFileName(String name) {
        String base = (name == null || name.isBlank()) ? "character" : name.trim();
        return base.replaceAll("[^\\p{L}\\p{N}_-]+", "_");
    }
}
