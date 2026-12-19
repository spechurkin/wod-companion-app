package io.github.spechurkin.interop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InteropCodecTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    // 1x1 transparent PNG
    private static final String TINY_PNG_URI =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";

    @TempDir
    Path tempDir;

    @Test
    void preservesUnknownFieldsAndExtractsPortrait() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("interop.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media").resolve("blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);

            String input = """
                {
                  "system": "vtm_v20",
                  "name": "Helena",
                  "clan": "toreador",
                  "generation": 10,
                  "portrait": "%s",
                  "attributes": { "charisma": 4, "appearance": 4 },
                  "unknownCustomField": { "foo": "bar", "num": 42 }
                }
                """.formatted(TINY_PNG_URI);

            CharacterDocument doc = codec.importJson(input);
            assertEquals("vtm-v20", doc.systemId());
            assertEquals("Helena", doc.name());
            assertEquals(10, doc.generation());
            assertEquals(4, doc.attributes().get("charisma"));
            assertNotNull(doc.portrait());
            assertTrue(doc.extraFields().containsKey("unknownCustomField"));

            String exportedWithPortrait = codec.exportJson(doc, true);
            JsonNode out = MAPPER.readTree(exportedWithPortrait);
            assertEquals("vtm_v20", out.path("system").asText());
            assertEquals("bar", out.path("unknownCustomField").path("foo").asText());
            assertEquals(42, out.path("unknownCustomField").path("num").asInt());
            assertTrue(out.path("portrait").asText().startsWith("data:image/png;base64,"));

            String exportedWithoutPortrait = codec.exportJson(doc, false);
            JsonNode outNoPortrait = MAPPER.readTree(exportedWithoutPortrait);
            assertNull(outNoPortrait.get("portrait"));
        }
    }
}
