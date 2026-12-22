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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single typed IPC entrypoint between frontend and Java 25 domain modules. Designed to plug
 * straight into Krema @KremaCommand once Krema artifacts are enabled.
 */
public final class KremaBridge {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SETTING_THEME = "app.theme";
    private static final String SETTING_LOCALE = "app.locale";
    private final StorageEngine storage;
    private final SystemRegistry systems;
    private final CharacterWorkspace workspace;
    private final InteropCodec interop;
    private final LocaleManager locales;
    private final MediaStore mediaStore;
    private final List<EventSink> sinks = new CopyOnWriteArrayList<>();
    private volatile NativeCloseControl nativeCloseControl;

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

    private static String sessionId(JsonNode payload) {
        if (payload == null || !payload.hasNonNull("editorSessionId")) {
            return null;
        }
        String id = requiredText(payload, "editorSessionId");
        if (id.length() > 128) {
            throw new IllegalArgumentException("Invalid editor session");
        }
        return id;
    }

    private static CharacterWorkspace.PortraitIdentity basePortrait(JsonNode payload) {
        JsonNode node = payload.path("basePortrait");
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("Invalid portrait base");
        }
        String assetId = text(node, "assetId", "");
        String sha256 = node.path("sha256").isTextual() ? node.path("sha256").textValue() : null;
        String legacy = text(node, "legacyImage", "");
        if (!assetId.isBlank() && legacy.isEmpty()) {
            return new CharacterWorkspace.PortraitIdentity(assetId, sha256, null);
        }
        if (assetId.isEmpty() && !legacy.isEmpty()) {
            return new CharacterWorkspace.PortraitIdentity(null, null, legacy);
        }
        throw new IllegalArgumentException("Invalid portrait base");
    }

    public void addEventSink(EventSink sink) {
        sinks.add(sink);
    }

    public void removeEventSink(EventSink sink) {
        sinks.remove(sink);
    }

    public void setNativeCloseControl(NativeCloseControl control) {
        nativeCloseControl = control;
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
            case "BootstrapApp" -> bootstrap(sessionId(payload));
            case "ListCharacters" -> workspace.listSummaries();
            case "GetSystemManifest" -> systems.require(requiredText(payload, "systemId"));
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
                yield workspace.load(id, sessionId(payload))
                        .orElseThrow(
                                () -> new IllegalArgumentException("Character not found: " + id));
            }
            case "ApplyCharacterPatch" -> {
                String id = requiredText(payload, "characterId");
                List<TraitPatch> patches = readPatches(payload.path("patches"));
                CharacterWorkspace.CharacterState state = workspace.applyPatches(
                        id, patches, sessionId(payload));
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "UndoCharacterEdit", "RedoCharacterEdit" -> {
                String id = requiredText(payload, "characterId");
                String operationId = requiredText(payload, "operationId");
                if (operationId.length() > 128) {
                    throw new IllegalArgumentException("Invalid history operation");
                }
                CharacterWorkspace.CharacterState state = workspace.changeHistory(
                        id, sessionId(payload), operationId,
                        "RedoCharacterEdit".equals(commandName));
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
                String rawJson = text(payload, "rawJson", "");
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
                        .orElseThrow(
                                () -> new IllegalArgumentException("Character not found: " + id));
                String json = interop.exportJson(state.character(), embedPortrait);
                yield Map.of("json", json, "fileName", interop.fileName(state.character()));
            }
            case "SetCharacterPortrait" -> {
                String id = requiredText(payload, "characterId");
                String mimeType = requiredText(payload, "mimeType");
                String base64 = requiredText(payload, "base64");
                MediaRef ref = mediaStore.storeBase64(mimeType, base64);
                CharacterWorkspace.CharacterState state = workspace.setPortrait(
                        id, ref, sessionId(payload), payload.has("basePortrait"),
                        basePortrait(payload),
                        payload.path("forceListConflict").asBoolean(false),
                        payload.path("acceptRemoteListConflict").asBoolean(false));
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "ClearCharacterPortrait" -> {
                String id = requiredText(payload, "characterId");
                CharacterWorkspace.CharacterState state = workspace.setPortrait(
                        id, null, sessionId(payload), payload.has("basePortrait"),
                        basePortrait(payload),
                        payload.path("forceListConflict").asBoolean(false),
                        payload.path("acceptRemoteListConflict").asBoolean(false));
                emit(new BridgeEvent("CharacterUpdated", state));
                yield state;
            }
            case "UpdateAppSettings" -> updateSettings(payload);
            case "GetAppSettings" -> currentSettings();
            case "ActivateNativeCloseGuard" -> {
                NativeCloseControl control = nativeCloseControl;
                if (control != null) {
                    control.activate();
                }
                yield Map.of("supported", control != null);
            }
            case "CancelNativeClose" -> {
                NativeCloseControl control = nativeCloseControl;
                if (control != null) {
                    control.cancel();
                }
                yield Map.of("ok", true);
            }
            case "ConfirmNativeClose" -> {
                NativeCloseControl control = nativeCloseControl;
                if (control == null) {
                    throw new IllegalStateException("Native close guard unavailable");
                }
                control.confirm();
                yield Map.of("ok", true);
            }
            default -> throw new IllegalArgumentException("Unknown command: " + commandName);
        };
    }

    public BootstrapResponse bootstrap() {
        return bootstrap(null);
    }

    private BootstrapResponse bootstrap(String sessionId) {
        AppSettings settings = loadSettings();
        List<StorageEngine.CharacterSummaryRow> summaries;
        CharacterWorkspace.CharacterState active = null;
        synchronized (workspace) {
            summaries = List.of();
            for (int attempt = 0; attempt < 10; attempt++) {
                summaries = workspace.listSummaries();
                if (summaries.isEmpty()) {
                    workspace.createInitialIfEmpty("vtm-v20");
                    continue;
                }
                var loaded = workspace.load(summaries.getFirst().id(), sessionId);
                if (loaded.isPresent()) {
                    active = loaded.get();
                    break;
                }
            }
            if (active == null) {
                throw new IllegalStateException(
                        "Character list changed repeatedly during bootstrap");
            }
        }
        return new BootstrapResponse(
                settings,
                locales.availableLocales(),
                locales.resolvedBundle(settings.localeCode()),
                systems.summaries(),
                systems.require(active.character().systemId()),
                summaries,
                active
        );
    }

    private synchronized Map<String, Object> updateSettings(JsonNode payload) {
        try {
            Map<String, String> updates = new LinkedHashMap<>();
            if (payload.hasNonNull("theme")) {
                String theme = "dark".equals(payload.path("theme").asText()) ? "dark" : "light";
                updates.put(SETTING_THEME, MAPPER.writeValueAsString(theme));
            }
            if (payload.hasNonNull("localeCode")) {
                String localeCode = locales.resolveCode(payload.path("localeCode").asText());
                updates.put(SETTING_LOCALE, MAPPER.writeValueAsString(localeCode));
            }
            if (!updates.isEmpty()) {
                storage.setSettings(updates);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to persist settings", e);
        }
        return currentSettings();
    }

    private synchronized Map<String, Object> currentSettings() {
        AppSettings settings = loadSettings();
        return Map.of("settings", settings, "locales", locales.availableLocales(),
                "activeBundle", locales.resolvedBundle(settings.localeCode()));
    }

    public synchronized AppSettings loadSettings() {
        Map<String, String> stored = storage.getSettings();
        String theme =
                stored.containsKey(SETTING_THEME) ? unwrapJsonString(stored.get(SETTING_THEME))
                        : "light";
        String locale =
                stored.containsKey(SETTING_LOCALE) ? unwrapJsonString(stored.get(SETTING_LOCALE))
                        : "ru";
        return new AppSettings(
                "dark".equals(theme) ? "dark" : "light",
                locales.resolveCode(locale)
        );
    }

    private String unwrapJsonString(String raw) {
        try {
            return MAPPER.readValue(raw, String.class);
        } catch (IOException e) {
            return raw;
        }
    }

    @FunctionalInterface
    public interface EventSink {

        void emit(BridgeEvent event);
    }

    public interface NativeCloseControl {

        void activate();

        void cancel();

        void confirm();
    }

    public record AppSettings(String theme, String localeCode) {

    }

    public record BootstrapResponse(
            AppSettings settings,
            List<LocaleManager.LocaleMeta> locales,
            LocaleManager.LocaleBundle activeBundle,
            List<SystemManifest.SystemSummary> systems,
            SystemManifest activeManifest,
            List<StorageEngine.CharacterSummaryRow> characterSummaries,
            CharacterWorkspace.CharacterState activeCharacter
    ) {

    }

    public record BridgeEvent(String type, Object payload) {

    }
}
