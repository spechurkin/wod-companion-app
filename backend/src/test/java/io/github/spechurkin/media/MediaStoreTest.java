package io.github.spechurkin.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.spechurkin.storage.StorageEngine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MediaStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void restoringCorruptPortraitPreservesItsReference() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("media.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            byte[] original = {1, 2, 3};
            MediaRef ref = media.storeBytes("image/png", original);
            Files.write(tempDir.resolve("media/blobs").resolve(ref.sha256() + ".png"),
                    new byte[]{3, 2, 1});

            assertTrue(media.loadContent(ref.assetId()).placeholder());
            assertTrue(media.toDataUri(ref.assetId()).isEmpty());
            assertEquals(ref, media.storeBytes("image/png", original));
            assertArrayEquals(original, media.loadContent(ref.assetId()).bytes());
        }
    }

    @Test
    void acceptsPercentEncodedAndParameterizedDataUris() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("data-uri.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            MediaRef encoded = media.storeDataUri("data:image/png,%01%02%03+%FF").orElseThrow();
            assertArrayEquals(new byte[]{1, 2, 3, 43, (byte) 255},
                    media.loadContent(encoded.assetId()).bytes());
            MediaRef base64 = media.storeDataUri("data:image/png;charset=UTF-8;base64,AQIDK/8=")
                    .orElseThrow();
            assertEquals(encoded.assetId(), base64.assetId());
            MediaRef uppercase = media.storeDataUri("DATA:IMAGE/PNG;BASE64,AQIDK/8=").orElseThrow();
            assertEquals(encoded.assetId(), uppercase.assetId());
            MediaRef escaped = media.storeDataUri("data:image/png;base64,AQIDK%2F8%3D")
                    .orElseThrow();
            assertEquals(encoded.assetId(), escaped.assetId());
            MediaRef plus = media.storeDataUri("data:image/png;base64,%2Bw%3D%3D").orElseThrow();
            assertArrayEquals(new byte[]{(byte) 251}, media.loadContent(plus.assetId()).bytes());
            assertThrows(IllegalArgumentException.class,
                    () -> media.storeDataUri("data:image/png,%GG"));
            assertThrows(IllegalArgumentException.class,
                    () -> media.storeDataUri("data:image/png;base64,AQ%GG"));
            assertThrows(IllegalArgumentException.class,
                    () -> media.storeBase64("image/png", "%2Bw=="));
        }
    }

    @Test
    void rejectsOversizedBase64BeforeDecodingForBothEntryPoints() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("large-media.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            int maxEncodedLength = 4 * ((10 * 1024 * 1024 + 2) / 3);
            String oversized = "A".repeat(maxEncodedLength + 1);
            var rawError = assertThrows(IllegalArgumentException.class,
                    () -> media.storeBase64("image/png", oversized));
            var uriError = assertThrows(IllegalArgumentException.class,
                    () -> media.storeDataUri("data:image/png;base64," + oversized));
            assertEquals("Portrait exceeds max allowed size of 10 MiB", rawError.getMessage());
            assertEquals(rawError.getMessage(), uriError.getMessage());
            MediaRef spaced = media.storeBase64("image/png", "AQID\nK/8=");
            assertArrayEquals(new byte[]{1, 2, 3, 43, (byte) 255},
                    media.loadContent(spaced.assetId()).bytes());
        }
    }

    @Test
    void failedFirstWriteCanBeRetried() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("retry-media.sqlite"))) {
            Path blobs = tempDir.resolve("media/blobs");
            MediaStore media = new MediaStore(blobs, storage);
            byte[] bytes = {1, 2, 3};
            String sha = HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            Path obstruction = blobs.resolve(sha + ".png");
            Files.createDirectory(obstruction);
            assertThrows(IllegalStateException.class, () -> media.storeBytes("image/png", bytes));
            String id = storage.findMediaAssetBySha256(sha).orElseThrow().id();
            Files.delete(obstruction);
            MediaRef restored = media.storeBytes("image/png", bytes);
            assertEquals(id, restored.assetId());
            assertArrayEquals(bytes, media.loadContent(id).bytes());
        }
    }

    @Test
    void concurrentStoresReuseOneCompleteAsset() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("media.sqlite"));
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            byte[] bytes = new byte[1024 * 1024];
            bytes[0] = 42;
            CountDownLatch start = new CountDownLatch(1);
            var requests = new ArrayList<Future<MediaRef>>();
            for (int i = 0; i < 16; i++) {
                requests.add(executor.submit(() -> {
                    start.await();
                    return media.storeBytes("image/png", bytes);
                }));
            }
            start.countDown();
            MediaRef first = requests.getFirst().get();
            for (var request : requests) {
                assertEquals(first.assetId(), request.get().assetId());
            }
            assertArrayEquals(bytes, media.loadContent(first.assetId()).bytes());
        }
    }

    @Test
    void concurrentStoresAcrossInstancesReuseOneAsset() throws Exception {
        Path database = tempDir.resolve("shared-media.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database);
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            MediaStore one = new MediaStore(tempDir.resolve("media/blobs"), first);
            MediaStore two = new MediaStore(tempDir.resolve("media/blobs"), second);
            byte[] bytes = new byte[1024 * 1024];
            bytes[0] = 77;
            CountDownLatch start = new CountDownLatch(1);
            var requests = new ArrayList<Future<MediaRef>>();
            for (int i = 0; i < 16; i++) {
                MediaStore store = i % 2 == 0 ? one : two;
                String mime = i % 2 == 0 ? "image/png" : "image/jpeg";
                requests.add(executor.submit(() -> {
                    start.await();
                    return store.storeBytes(mime, bytes);
                }));
            }
            start.countDown();
            MediaRef firstRef = requests.getFirst().get();
            for (var request : requests) {
                assertEquals(firstRef.assetId(), request.get().assetId());
                assertEquals(firstRef.mimeType(), request.get().mimeType());
            }
            assertArrayEquals(bytes, one.loadContent(firstRef.assetId()).bytes());
            try (var files = Files.list(tempDir.resolve("media/blobs"))) {
                assertEquals(1, files.count());
            }
            try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + database);
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*) FROM media_assets")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }
}
