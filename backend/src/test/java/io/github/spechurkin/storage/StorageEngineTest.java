package io.github.spechurkin.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageEngineTest {
    @TempDir
    Path tempDir;

    @Test
    void upsertsIncrementsRevisionAndSoftDeletes() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("test.sqlite"))) {
            var created = storage.upsertCharacter("c1", "vtm-v20", "Lucian", "Alex", "Chicago", null, "{}", 1, "LOCAL");
            assertEquals(1, created.revision());

            var updated = storage.upsertCharacter("c1", "vtm-v20", "Lucian V.", "Alex", "Chicago", null, "{\"a\":1}", 1, "DIRTY");
            assertEquals(2, updated.revision());
            assertEquals("Lucian V.", storage.findCharacter("c1").orElseThrow().name());
            assertEquals(1, storage.listCharacters().size());

            assertTrue(storage.softDeleteCharacter("c1"));
            assertTrue(storage.findCharacter("c1").isEmpty());
            assertEquals(0, storage.listCharacters().size());
        }
    }

    @Test
    void persistsSettings() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("settings.sqlite"))) {
            storage.setSetting("app.theme", "\"dark\"");
            assertEquals("\"dark\"", storage.getSetting("app.theme").orElseThrow());
        }
    }
}
