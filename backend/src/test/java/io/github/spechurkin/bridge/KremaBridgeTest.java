package io.github.spechurkin.bridge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.app.LocalHttpServer;
import io.github.spechurkin.i18n.LocaleManager;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterWorkspace;
import io.github.spechurkin.workspace.TraitPatch;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KremaBridgeTest {

    @TempDir
    Path tempDir;

    @Test
    void servesFreshHtmlAndDoesNotReplaceMissingAssetsWithHtml() throws Exception {
        Files.writeString(tempDir.resolve("index.html"), "<html>sheet</html>");
        try (var server = new LocalHttpServer(0, null, null, tempDir);
                var client = HttpClient.newHttpClient()) {
            server.start();
            var base = "http://127.0.0.1:" + server.port();
            var index = client.send(HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, index.statusCode());
            assertEquals("no-store", index.headers().firstValue("Cache-Control").orElseThrow());
            var missing = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/assets/old.js")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());
        }
    }

    @Test
    void portraitCommandsHonorConcurrentEditDecisions() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("bridge-portrait-conflict.sqlite"));
                var locales = new LocaleManager(tempDir.resolve("portrait-conflict-locales"))) {
            var systems = new SystemRegistry();
            var workspace = new CharacterWorkspace(storage, systems);
            var media = new MediaStore(tempDir.resolve("portrait-conflict-media/blobs"), storage);
            var bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            var mapper = new ObjectMapper();
            String id = workspace.create("vtm-v20", "Test").character().id();
            var first = (CharacterWorkspace.CharacterState) bridge.dispatch("SetCharacterPortrait",
                    mapper.readTree("""
                            {"characterId":"%s","mimeType":"image/png",
                             "base64":"AQID","basePortrait":null}
                            """.formatted(id)));
            var ref = first.character().portrait();
            var other = media.storeBytes("image/png", new byte[]{4, 5, 6});
            workspace.setPortrait(id, other);
            var command = mapper.createObjectNode().put("characterId", id);
            command.putObject("basePortrait").put("assetId", ref.assetId())
                    .put("sha256", ref.sha256());
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> bridge.dispatch("ClearCharacterPortrait", command)).getMessage());
            command.put("acceptRemoteListConflict", true);
            var accepted = (CharacterWorkspace.CharacterState) bridge.dispatch(
                    "ClearCharacterPortrait", command);
            assertEquals(other, accepted.character().portrait());
            command.put("acceptRemoteListConflict", false).put("forceListConflict", true);
            var forced = (CharacterWorkspace.CharacterState) bridge.dispatch(
                    "ClearCharacterPortrait", command);
            assertNull(forced.character().portrait());
        }
    }

    @Test
    void historyCommandsUseTheEditorSessionAndAreRetrySafe() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("bridge-history.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"))) {
            var systems = new SystemRegistry();
            var workspace = new CharacterWorkspace(storage, systems);
            var media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            var bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            var mapper = new ObjectMapper();
            String id = workspace.create("vtm-v20", "Original").character().id();
            var edit = mapper.readTree("""
                    {"characterId":"%s","editorSessionId":"editor-a",
                     "patches":[{"kind":"meta","key":"name","stringValue":"Changed"}]}
                    """.formatted(id));
            var edited = (CharacterWorkspace.CharacterState) bridge.dispatch("ApplyCharacterPatch",
                    edit);
            assertTrue(edited.canUndo());
            var request = mapper.readTree("""
                    {"characterId":"%s","editorSessionId":"editor-a","operationId":"undo-1"}
                    """.formatted(id));
            var undone = (CharacterWorkspace.CharacterState) bridge.dispatch("UndoCharacterEdit",
                    request);
            assertEquals("Original", undone.character().name());
            assertTrue(undone.canRedo());
            var retried = (CharacterWorkspace.CharacterState) bridge.dispatch("UndoCharacterEdit",
                    request);
            assertEquals(undone.revision(), retried.revision());
            var other = mapper.readTree("""
                    {"characterId":"%s","editorSessionId":"editor-b"}
                    """.formatted(id));
            var loaded = (CharacterWorkspace.CharacterState) bridge.dispatch("LoadCharacter",
                    other);
            assertFalse(loaded.canUndo());
            assertFalse(loaded.canRedo());
        }
    }

    @Test
    void serverShutdownWaitsForAnInFlightCommand() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("shutdown.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient();
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            SystemRegistry systems = new SystemRegistry();
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            String id = workspace.create("vtm-v20", "Before").character().id();
            CountDownLatch inCommand = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            bridge.addEventSink(event -> {
                inCommand.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                String body = """
                        {"command":"ApplyCharacterPatch","payload":{"characterId":"%s",
                        "patches":[{"kind":"meta","key":"name","stringValue":"After"}]}}
                        """.formatted(id);
                var request = HttpRequest.newBuilder(URI.create(
                                "http://127.0.0.1:" + server.port() + "/api/command"))
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                var response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
                assertTrue(inCommand.await(5, TimeUnit.SECONDS));
                var closing = executor.submit(server::close);
                try {
                    assertThrows(TimeoutException.class,
                            () -> closing.get(200, TimeUnit.MILLISECONDS));
                } finally {
                    release.countDown();
                }
                closing.get(5, TimeUnit.SECONDS);
                response.handle((result, error) -> null).get(5, TimeUnit.SECONDS);
                assertEquals("After", workspace.load(id).orElseThrow().character().name());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void invalidImportsReportSpecificErrorsWithoutCreatingCharacters() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("invalid-import.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"))) {
            SystemRegistry systems = new SystemRegistry();
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            workspace.create("vtm-v20", "Existing");
            ObjectMapper mapper = new ObjectMapper();
            var cases = Map.of(
                    "", "JSON_EMPTY",
                    "{", "JSON_INVALID",
                    "{} {}", "JSON_INVALID",
                    "{} trailing", "JSON_INVALID",
                    "[]", "JSON_ROOT_INVALID",
                    "{\"Charsheet\":[]}", "JSON_SHEET_INVALID",
                    "{\"Charsheet\":{\"preset\":\"vampire_v20\","
                            + "\"characterImage\":\"data:image/png;base64,!!!\"}}",
                    "JSON_PORTRAIT_INVALID",
                    "{\"Charsheet\":{\"characterImage\":\"data:image/png;base64\"}}",
                    "JSON_PORTRAIT_INVALID",
                    "{\"Charsheet\":{\"characterImage\":\"data:image/png,%GG\"}}",
                    "JSON_PORTRAIT_INVALID");
            for (var entry : cases.entrySet()) {
                var payload = mapper.createObjectNode().put("rawJson", entry.getKey());
                assertEquals(entry.getValue(), assertThrows(IllegalArgumentException.class,
                        () -> bridge.dispatch("ImportCharacterJson", payload)).getMessage());
                assertEquals(1, workspace.listSummaries().size());
            }
        }
    }

    @Test
    void listingReflectsChangesFromAnotherInstance() throws Exception {
        Path database = tempDir.resolve("character-list.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database);
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"))) {
            SystemRegistry systems = new SystemRegistry();
            CharacterWorkspace local = new CharacterWorkspace(first, systems);
            CharacterWorkspace other = new CharacterWorkspace(second, systems);
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), first);
            KremaBridge bridge = new KremaBridge(first, systems, local,
                    new InteropCodec(systems, media), locales, media);
            ObjectMapper mapper = new ObjectMapper();
            String id = other.create("vtm-v20", "From another window").character().id();
            var list = mapper.valueToTree(
                    bridge.dispatch("ListCharacters", mapper.createObjectNode()));
            assertEquals(1, list.size());
            assertEquals(id, list.get(0).path("id").asText());
            other.applyPatches(id,
                    List.of(new TraitPatch("meta", "name", "Renamed", null, null, null, null)));
            list = mapper.valueToTree(bridge.dispatch("ListCharacters", mapper.createObjectNode()));
            assertEquals("Renamed", list.get(0).path("name").asText());
            other.delete(id);
            list = mapper.valueToTree(bridge.dispatch("ListCharacters", mapper.createObjectNode()));
            assertEquals(0, list.size());
        }
    }

    @Test
    void restoredPortraitReplacesUncachedPlaceholder() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("media-cache.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems),
                    new InteropCodec(systems, media), locales, media);
            byte[] original = {1, 2, 3};
            var ref = media.storeBytes("image/png", original);
            Files.write(tempDir.resolve("media/blobs").resolve(ref.sha256() + ".png"),
                    new byte[]{3, 2, 1});
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                String url = "http://127.0.0.1:" + server.port() + "/media/" + ref.assetId();
                var missing = client.send(
                        HttpRequest.newBuilder(URI.create(url + "?v=1")).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(404, missing.statusCode());
                assertEquals("no-store",
                        missing.headers().firstValue("Cache-Control").orElseThrow());
                assertEquals(0, missing.body().length);
                URI placeholderUri = URI.create(
                        "http://127.0.0.1:" + server.port() + "/media/placeholder");
                var placeholder = client.send(
                        HttpRequest.newBuilder(placeholderUri).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, placeholder.statusCode());
                assertEquals("image/svg+xml",
                        placeholder.headers().firstValue("Content-Type").orElseThrow());
                assertTrue(placeholder.headers().firstValue("Content-Security-Policy").orElseThrow()
                        .contains("sandbox"));
                byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"8\" height=\"8\"/>"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                var svgRef = media.storeBytes("image/svg+xml", svg);
                URI svgUri = URI.create(
                        "http://127.0.0.1:" + server.port() + "/media/" + svgRef.assetId());
                var servedSvg = client.send(
                        HttpRequest.newBuilder(svgUri).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, servedSvg.statusCode());
                assertArrayEquals(svg, servedSvg.body());
                assertTrue(servedSvg.headers().firstValue("Content-Security-Policy").orElseThrow()
                        .contains("default-src 'none'"));
                assertTrue(servedSvg.headers().firstValue("Content-Security-Policy").orElseThrow()
                        .contains("sandbox"));
                media.storeBytes("image/png", original);
                var restored = client.send(
                        HttpRequest.newBuilder(URI.create(url + "?v=2")).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, restored.statusCode());
                assertEquals("no-store",
                        restored.headers().firstValue("Cache-Control").orElseThrow());
                assertEquals("image/png",
                        restored.headers().firstValue("Content-Type").orElseThrow());
                assertTrue(restored.headers().firstValue("Content-Security-Policy").isEmpty());
                assertArrayEquals(original, restored.body());
            }
        }
    }

    @Test
    void listConflictIsReportedToTheClient() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("conflict.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            String id = workspace.create("vtm-v20", "Test").character().id();
            workspace.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(new CharacterDocument.NamedTrait("d1", "Changed", 1, "")), null,
                    null)));
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                String body = """
                        {"command":"ApplyCharacterPatch","payload":{"characterId":"%s",
                        "patches":[{"kind":"disciplines","namedList":[],"baseNamedList":[
                        {"id":"d1","name":"Original","value":1,"specialty":""}]}]}}
                        """.formatted(id);
                var request = HttpRequest.newBuilder(URI.create(
                                "http://127.0.0.1:" + server.port() + "/api/command"))
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(400, response.statusCode());
                assertEquals("TRAIT_CONFLICT",
                        new ObjectMapper().readTree(response.body()).path("error").asText());
                assertEquals("Changed",
                        workspace.load(id).orElseThrow().character().disciplines().getFirst()
                                .name());
            }
        }
    }

    @Test
    void scalarConflictAndResolutionWorkThroughHttp() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("scalar-http.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            String id = workspace.create("vtm-v20", "Original").character().id();
            workspace.applyPatches(id,
                    List.of(new TraitPatch("meta", "name", "Remote", null, null, null, null)));
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                URI endpoint = URI.create("http://127.0.0.1:" + server.port() + "/api/command");
                String body = """
                        {"command":"ApplyCharacterPatch","payload":{"characterId":"%s","patches":[{
                        "kind":"meta","key":"name","stringValue":"Local",
                        "baseStringValue":"Original"%s}]}}
                        """;
                var request = HttpRequest.newBuilder(endpoint)
                        .POST(HttpRequest.BodyPublishers.ofString(body.formatted(id, ""))).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(400, response.statusCode());
                assertEquals("TRAIT_CONFLICT",
                        new ObjectMapper().readTree(response.body()).path("error").asText());

                var keepRemote = HttpRequest.newBuilder(endpoint)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                body.formatted(id, ",\"acceptRemoteListConflict\":true"))).build();
                assertEquals(200,
                        client.send(keepRemote, HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals("Remote", workspace.load(id).orElseThrow().character().name());
                var force = HttpRequest.newBuilder(endpoint)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                body.formatted(id, ",\"forceListConflict\":true"))).build();
                assertEquals(200,
                        client.send(force, HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals("Local", workspace.load(id).orElseThrow().character().name());
            }
        }
    }

    @Test
    void rejectsCommandsFromUnrelatedBrowserOrigins() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("origins.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            workspace.create("vtm-v20", "Existing");
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                URI endpoint = URI.create("http://127.0.0.1:" + server.port() + "/api/command");
                String body = "{\"command\":\"CreateCharacter\",\"payload\":{}}";
                var foreign = HttpRequest.newBuilder(endpoint)
                        .header("Origin", "https://example.com")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                var rejected = client.send(foreign, HttpResponse.BodyHandlers.ofString());
                assertEquals(403, rejected.statusCode());
                assertTrue(rejected.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
                assertEquals(1, workspace.listSummaries().size());
                var preflight = HttpRequest.newBuilder(endpoint)
                        .header("Origin", "https://example.com")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
                assertEquals(403,
                        client.send(preflight, HttpResponse.BodyHandlers.ofString()).statusCode());
                var opaque = HttpRequest.newBuilder(endpoint).header("Origin", "null")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                assertEquals(403,
                        client.send(opaque, HttpResponse.BodyHandlers.ofString()).statusCode());

                var local = HttpRequest.newBuilder(endpoint)
                        .header("Origin", "http://localhost:5173")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                var accepted = client.send(local, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, accepted.statusCode());
                assertEquals("http://localhost:5173",
                        accepted.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
                assertEquals(2, workspace.listSummaries().size());
            }
        }
    }

    @Test
    void missingPortraitProducesAnActionableHttpError() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("portrait.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            KremaBridge bridge = new KremaBridge(storage, systems, workspace,
                    new InteropCodec(systems, media), locales, media);
            var character = workspace.create("vtm-v20", "Test");
            var portrait = media.storeBytes("image/png", new byte[]{1, 2, 3});
            workspace.setPortrait(character.character().id(), portrait);
            Files.delete(tempDir.resolve("media/blobs").resolve(portrait.sha256() + ".png"));
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                URI endpoint = URI.create("http://127.0.0.1:" + server.port() + "/api/command");
                String body = """
                        {"command":"ExportCharacterJson",
                         "payload":{"characterId":"%s","embedPortrait":%s}}
                        """;
                var withPortrait = HttpRequest.newBuilder(endpoint)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                body.formatted(character.character().id(), true)))
                        .build();
                var error = client.send(withPortrait, HttpResponse.BodyHandlers.ofString());
                assertEquals(400, error.statusCode());
                assertEquals("PORTRAIT_MISSING",
                        new ObjectMapper().readTree(error.body()).path("error").asText());

                var withoutPortrait = HttpRequest.newBuilder(endpoint)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                body.formatted(character.character().id(), false)))
                        .build();
                var success = client.send(withoutPortrait, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, success.statusCode());
                assertEquals("",
                        new ObjectMapper().readTree(new ObjectMapper().readTree(success.body())
                                        .at("/data/json").asText()).at("/Charsheet/characterImage")
                                .asText());
            }
        }
    }

    @Test
    void concurrentBootstrapCreatesOnlyOneInitialCharacter() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("bootstrap.sqlite"));
                StorageEngine otherStorage = new StorageEngine(tempDir.resolve("bootstrap.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            SystemRegistry systems = new SystemRegistry();
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), storage));
            KremaBridge otherBridge = new KremaBridge(otherStorage, systems,
                    new CharacterWorkspace(otherStorage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), otherStorage));
            CountDownLatch start = new CountDownLatch(1);
            var requests =
                    new ArrayList<java.util.concurrent.Future<KremaBridge.BootstrapResponse>>();
            for (int i = 0; i < 16; i++) {
                KremaBridge selected = i % 2 == 0 ? bridge : otherBridge;
                requests.add(executor.submit(() -> {
                    start.await();
                    return selected.bootstrap();
                }));
            }
            start.countDown();
            String id = requests.getFirst().get().activeCharacter().character().id();
            for (var request : requests) {
                assertEquals(id, request.get().activeCharacter().character().id());
                assertEquals(1, request.get().characterSummaries().size());
            }
            assertEquals(1, storage.listCharacters().size());
        }
    }

    @Test
    void settingsReadReflectsLatestLanguageAndTheme() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("settings-read.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"))) {
            SystemRegistry systems = new SystemRegistry();
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), storage));
            ObjectMapper mapper = new ObjectMapper();
            bridge.dispatch("UpdateAppSettings",
                    mapper.readTree("{\"theme\":\"dark\",\"localeCode\":\"en\"}"));
            var result = mapper.valueToTree(
                    bridge.dispatch("GetAppSettings", mapper.createObjectNode()));
            assertEquals("dark", result.at("/settings/theme").asText());
            assertEquals("en", result.at("/settings/localeCode").asText());
            assertEquals("en", result.at("/activeBundle/meta/code").asText());
        }
    }

    @Test
    void concurrentPartialSettingsUpdatesPreserveBothValues() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("settings.sqlite"));
                StorageEngine otherStorage = new StorageEngine(tempDir.resolve("settings.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            SystemRegistry systems = new SystemRegistry();
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), storage));
            KremaBridge otherBridge = new KremaBridge(otherStorage, systems,
                    new CharacterWorkspace(otherStorage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), otherStorage));
            ObjectMapper mapper = new ObjectMapper();
            for (int i = 0; i < 10; i++) {
                bridge.dispatch("UpdateAppSettings",
                        mapper.readTree("{\"theme\":\"light\",\"localeCode\":\"ru\"}"));
                CountDownLatch start = new CountDownLatch(1);
                var theme = executor.submit(() -> {
                    start.await();
                    return bridge.dispatch("UpdateAppSettings",
                            mapper.readTree("{\"theme\":\"dark\"}"));
                });
                var language = executor.submit(() -> {
                    start.await();
                    return otherBridge.dispatch("UpdateAppSettings",
                            mapper.readTree("{\"localeCode\":\"en\"}"));
                });
                start.countDown();
                theme.get();
                language.get();
                assertEquals(new KremaBridge.AppSettings("dark", "en"), bridge.loadSettings());
            }
        }
    }

    @Test
    void settingsReadNeverCombinesTwoCommittedUpdates() throws Exception {
        Path database = tempDir.resolve("settings-snapshot.sqlite");
        try (StorageEngine storage = new StorageEngine(database);
                StorageEngine otherStorage = new StorageEngine(database);
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            SystemRegistry systems = new SystemRegistry();
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems), new InteropCodec(systems, null),
                    locales, new MediaStore(tempDir.resolve("media/blobs"), storage));
            var light = Map.of("app.theme", "\"light\"", "app.locale", "\"ru\"");
            var dark = Map.of("app.theme", "\"dark\"", "app.locale", "\"en\"");
            otherStorage.setSettings(light);
            CountDownLatch start = new CountDownLatch(1);
            var writer = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 30; i++) {
                    otherStorage.setSettings(i % 2 == 0 ? dark : light);
                }
                return null;
            });
            start.countDown();
            for (int i = 0; i < 30; i++) {
                var settings = bridge.loadSettings();
                assertTrue(settings.equals(new KremaBridge.AppSettings("light", "ru"))
                        || settings.equals(new KremaBridge.AppSettings("dark", "en")));
            }
            writer.get();
        }
    }

    @Test
    void emptyOrMalformedCommandBodyReturnsBadRequest() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("bad-json.sqlite"));
                LocaleManager locales = new LocaleManager(tempDir.resolve("locales"));
                HttpClient client = HttpClient.newHttpClient()) {
            SystemRegistry systems = new SystemRegistry();
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            KremaBridge bridge = new KremaBridge(storage, systems,
                    new CharacterWorkspace(storage, systems),
                    new InteropCodec(systems, media), locales, media);
            try (LocalHttpServer server = new LocalHttpServer(0, bridge, media, null)) {
                server.start();
                URI endpoint = URI.create("http://127.0.0.1:" + server.port() + "/api/command");
                for (String body : List.of("", "{", "[]", "null")) {
                    var req = HttpRequest.newBuilder(endpoint)
                            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                    var res = client.send(req, HttpResponse.BodyHandlers.ofString());
                    assertEquals(400, res.statusCode(), "Expected 400 for body: " + body);
                    assertFalse(new ObjectMapper().readTree(res.body()).path("ok").asBoolean());
                }
            }
        }
    }
}
