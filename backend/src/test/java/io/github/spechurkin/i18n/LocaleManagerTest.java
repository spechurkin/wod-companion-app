package io.github.spechurkin.i18n;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocaleManagerTest {
    @TempDir
    Path tempDir;

    @Test
    void enforcesEnAndRuKeyParity() {
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            Set<String> enKeys = mgr.resolvedBundle("en").messages().keySet();
            Set<String> ruKeys = mgr.resolvedBundle("ru").messages().keySet();
            assertEquals(enKeys, ruKeys, "en.json and ru.json must stay in key parity");
        }
    }

    @Test
    void formatsRussianPluralsAndFallsBackGracefully() {
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Осталось 1 свободное очко", mgr.format("ru-RU", "assistant.freebieRemaining", Map.of("count", 1)));
            assertEquals("Осталось 3 свободных очка", mgr.format("ru", "assistant.freebieRemaining", Map.of("count", 3)));
            assertEquals("Осталось 5 свободных очков", mgr.format("ru", "assistant.freebieRemaining", Map.of("count", 5)));
            assertEquals("Vampire: The Masquerade V20", mgr.format("xx-ZZ", "systems.vtm_v20.title", Map.of()));
            assertEquals("non.existent.key", mgr.format("ru", "non.existent.key", Map.of()));
        }
    }

    @Test
    void discoversUserLocaleAutomatically() throws Exception {
        Files.writeString(tempDir.resolve("de.json"), """
            {
              "_meta": { "code": "de", "nativeName": "Deutsch", "englishName": "German", "direction": "ltr" },
              "systems": { "vtm_v20": { "title": "Vampire: Die Maskerade V20" } }
            }
            """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertTrue(mgr.availableLocales().stream().anyMatch(m -> m.code().equals("de")));
            assertEquals("Vampire: Die Maskerade V20", mgr.format("de", "systems.vtm_v20.title", Map.of()));
            // Missing key falls back to English.
            assertEquals("Light", mgr.format("de", "app.themes.light", Map.of()));
        }
    }
}
