package io.github.spechurkin.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ibm.icu.text.MessagePattern;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocaleManagerTest {

    @TempDir
    Path tempDir;

    private static Map<String, String> bundledMessages(String code) throws IOException {
        try (InputStream input = LocaleManagerTest.class.getResourceAsStream(
                "/locales/" + code + ".json")) {
            JsonNode root = new ObjectMapper().readTree(input);
            Map<String, String> messages = new LinkedHashMap<>();
            flatten(root, "", messages);
            return messages;
        }
    }

    private static void flatten(JsonNode node, String prefix, Map<String, String> messages) {
        node.properties().forEach(entry -> {
            if (prefix.isEmpty() && "_meta".equals(entry.getKey())) {
                return;
            }
            String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            if (entry.getValue().isObject()) {
                flatten(entry.getValue(), key, messages);
            } else if (entry.getValue().isValueNode() && !entry.getValue().isNull()) {
                messages.put(key, entry.getValue().asText());
            }
        });
    }

    private static Set<String> placeholders(String text) {
        MessagePattern pattern = new MessagePattern(text);
        Set<String> result = new TreeSet<>();
        for (int i = 0; i < pattern.countParts(); i++) {
            MessagePattern.Part part = pattern.getPart(i);
            if (part.getType() == MessagePattern.Part.Type.ARG_NAME
                    || part.getType() == MessagePattern.Part.Type.ARG_NUMBER) {
                result.add(pattern.getSubstring(part));
            }
        }
        return result;
    }

    @Test
    void enforcesEnAndRuKeyAndPlaceholderParity() throws IOException {
        Map<String, String> en = bundledMessages("en");
        Map<String, String> ru = bundledMessages("ru");
        assertEquals(en.keySet(), ru.keySet(), "en.json and ru.json must stay in key parity");
        for (String key : en.keySet()) {
            assertEquals(placeholders(en.get(key)), placeholders(ru.get(key)), key);
        }
    }

    @Test
    void formatsRussianPluralsAndFallsBackGracefully() {
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Остался 1 свободный пункт",
                    mgr.format("ru-RU", "assistant.freebieRemaining", Map.of("count", 1)));
            assertEquals("Осталось 3 свободных пункта",
                    mgr.format("ru", "assistant.freebieRemaining", Map.of("count", 3)));
            assertEquals("Осталось 5 свободных пунктов",
                    mgr.format("ru", "assistant.freebieRemaining", Map.of("count", 5)));
            assertEquals("Vampire: The Masquerade V20",
                    mgr.format("xx-ZZ", "systems.vtm_v20.title", Map.of()));
            assertEquals("non.existent.key", mgr.format("ru", "non.existent.key", Map.of()));
            assertEquals("Удалить персонажа «Анна»?",
                    mgr.format("ru", "app.drawer.confirmDelete", Map.of("name", "Анна")));
            assertEquals("Delete character: Anna",
                    mgr.format("en", "app.drawer.deleteCharacter", Map.of("name", "Anna")));
        }
    }

    @Test
    void discoversUserLocaleAutomatically() throws Exception {
        Files.writeString(tempDir.resolve("de.json"), """
                {
                  "_meta": {
                    "code": "de", "nativeName": "Deutsch", "englishName": "German",
                    "direction": "ltr"
                  },
                  "systems": { "vtm_v20": { "title": "Vampire: Die Maskerade V20" } }
                }
                """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertTrue(mgr.availableLocales().stream().anyMatch(m -> m.code().equals("de")));
            assertEquals("Vampire: Die Maskerade V20",
                    mgr.format("de", "systems.vtm_v20.title", Map.of()));
            // Missing key falls back to English.
            assertEquals("Light", mgr.format("de", "app.themes.light", Map.of()));
        }
    }

    @Test
    void partialUserOverrideKeepsBundledTranslationsAndMetadata() throws Exception {
        Files.writeString(tempDir.resolve("ru.json"), """
                {"app":{"themes":{"light":"Пользовательская"}}}
                """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Пользовательская", mgr.format("ru", "app.themes.light", Map.of()));
            assertEquals("Тёмная", mgr.format("ru", "app.themes.dark", Map.of()));
            assertEquals("Русский", mgr.resolvedBundle("ru").meta().nativeName());
        }
    }

    @Test
    void blankTranslationsFallBackToTheBundledOrBaseLanguage() throws Exception {
        Files.writeString(tempDir.resolve("en.json"), """
                {"app":{"themes":{"light":""}}}
                """);
        Files.writeString(tempDir.resolve("ru.json"), """
                {"app":{"themes":{"dark":"   "}}}
                """);
        Files.writeString(tempDir.resolve("ru-RU.json"), """
                {"app":{"themes":{"dark":""}}}
                """);
        Files.writeString(tempDir.resolve("de.json"), """
                {"app":{"themes":{"light":""}}}
                """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Light", mgr.format("en", "app.themes.light", Map.of()));
            assertEquals("Light", mgr.format("de", "app.themes.light", Map.of()));
            assertEquals("Тёмная", mgr.format("ru-RU", "app.themes.dark", Map.of()));
        }
    }

    @Test
    void regionalLocaleInheritsBaseLanguageThenEnglish() throws Exception {
        Files.writeString(tempDir.resolve("en.json"), """
                {"test":{"englishOnly":"English fallback"}}
                """);
        Files.writeString(tempDir.resolve("ru-region.json"), """
                {"_meta":{"code":"ru-RU"},"app":{"themes":{"light":"Региональная"}}}
                """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Региональная", mgr.format("ru_RU", "app.themes.light", Map.of()));
            assertEquals("Тёмная", mgr.format("ru-RU", "app.themes.dark", Map.of()));
            assertEquals("English fallback", mgr.format("ru-RU", "test.englishOnly", Map.of()));
        }
    }

    @Test
    void ignoresEmptyAndNonObjectLocaleFiles() throws Exception {
        Files.writeString(tempDir.resolve("empty.json"), "");
        Files.writeString(tempDir.resolve("array.json"), "[]");
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals(Set.of("en", "ru"), mgr.availableLocales().stream()
                    .map(LocaleManager.LocaleMeta::code)
                    .collect(java.util.stream.Collectors.toSet()));
        }
    }

    @Test
    void ignoresLocaleFileWithTrailingJson() throws Exception {
        Files.writeString(tempDir.resolve("ru.json"), """
                {"app":{"themes":{"light":"Ошибочный текст"}}} {"unexpected":true}
                """);
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals("Светлая", mgr.format("ru", "app.themes.light", Map.of()));
        }
    }

    @Test
    void normalizesLocaleCodesAndSkipsInvalidTags() throws Exception {
        Files.writeString(tempDir.resolve("ru_RU.json"), """
                {"app":{"themes":{"light":"Региональная"}}}
                """);
        Files.writeString(tempDir.resolve("invalid.json"), """
                {"_meta":{"code":"not a locale"}}
                """);
        Files.writeString(tempDir.resolve("private.json"), """
                {"_meta":{"code":"x-custom"}}
                """);
        Files.writeString(tempDir.resolve("root.json"), "{}");
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            assertEquals(Set.of("en", "ru", "ru-RU"), mgr.availableLocales().stream()
                    .map(LocaleManager.LocaleMeta::code)
                    .collect(java.util.stream.Collectors.toSet()));
            assertEquals("ru-RU", mgr.resolveCode("RU_ru"));
            assertEquals("Региональная", mgr.format("ru_RU", "app.themes.light", Map.of()));
            assertEquals("Тёмная", mgr.format("ru_RU", "app.themes.dark", Map.of()));
            assertEquals("en", mgr.resolveCode("not a locale"));
        }
    }

    @Test
    void hotReloadsPartialOverrideWithoutLosingBundledTranslations() throws Exception {
        try (LocaleManager mgr = new LocaleManager(tempDir)) {
            CountDownLatch reloaded = new CountDownLatch(1);
            mgr.addReloadListener(available -> reloaded.countDown());
            mgr.startHotReload();
            Files.writeString(tempDir.resolve("ru.json"), """
                    {"app":{"themes":{"light":"Обновлённая"}}}
                    """);
            assertTrue(reloaded.await(5, TimeUnit.SECONDS), "Locale watcher did not reload");
            assertEquals("Обновлённая", mgr.format("ru", "app.themes.light", Map.of()));
            assertEquals("Тёмная", mgr.format("ru", "app.themes.dark", Map.of()));
        }
    }
}
