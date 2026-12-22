package io.github.spechurkin.workspace;

import io.github.spechurkin.systems.SystemManifest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Stores a creation snapshot without overwriting foreign JSON extensions.
 */
public final class FreebieBaseline {

    private static final String KEY = "_wodV20FreebieBaseline";
    private static final String FORMAT = "wod-v20-freebie-totals-v1";
    private static final List<String> FIELDS = List.of("attribute", "ability", "discipline",
            "background",
            "virtue", "humanity", "willpower");
    private static final List<String> ATTRIBUTES = List.of("strength", "dexterity", "stamina",
            "charisma",
            "manipulation", "appearance", "perception", "intelligence", "wits");
    private static final List<String> ABILITIES = List.of("alertness", "athletics", "awareness",
            "brawl",
            "empathy", "expression", "intimidation", "leadership", "streetwise", "subterfuge",
            "animal_ken",
            "crafts", "drive", "etiquette", "firearms", "larceny", "melee", "performance",
            "stealth",
            "survival", "academics", "computer", "finance", "investigation", "law", "medicine",
            "occult",
            "politics", "science", "technology");

    private FreebieBaseline() {
    }

    public static Map<String, Long> totals(CharacterDocument doc) {
        return totals(doc, null);
    }

    public static Map<String, Long> totals(CharacterDocument doc, SystemManifest manifest) {
        List<String> attributeKeys = sectionTraitKeys(manifest, "attributes", ATTRIBUTES);
        List<String> abilityKeys = sectionTraitKeys(manifest, "abilities", ABILITIES);
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("attribute",
                attributeKeys.stream().mapToLong(k -> doc.attributes().getOrDefault(k, 1)).sum());
        result.put("ability",
                abilityKeys.stream().mapToLong(k -> doc.abilities().getOrDefault(k, 0)).sum()
                        + doc.customAbilities().stream()
                        .mapToLong(CharacterDocument.NamedTrait::value).sum());
        result.put("discipline",
                doc.disciplines().stream().mapToLong(CharacterDocument.NamedTrait::value).sum());
        result.put("background",
                doc.backgrounds().stream().mapToLong(CharacterDocument.NamedTrait::value).sum());
        result.put("virtue", Stream.of("conscience", "self_control", "courage")
                .mapToLong(k -> doc.virtues().getOrDefault(k, 1)).sum());
        result.put("humanity", (long) doc.humanity());
        result.put("willpower", (long) doc.willpowerPermanent());
        return result;
    }

    private static List<String> sectionTraitKeys(SystemManifest manifest, String sectionId,
            List<String> fallback) {
        if (manifest == null || manifest.sections() == null) {
            return fallback;
        }
        List<String> keys = manifest.sections().stream()
                .filter(section -> sectionId.equals(section.id()) && section.groups() != null)
                .flatMap(section -> section.groups().stream())
                .filter(group -> group.items() != null)
                .flatMap(group -> group.items().stream())
                .toList();
        return keys.isEmpty() ? fallback : keys;
    }

    public static Map<String, Long> read(Map<String, Object> extras) {
        if (extras == null) {
            return Map.of();
        }
        String key = KEY;
        while (extras.containsKey(key)) {
            if (extras.get(key) instanceof Map<?, ?> entry && FORMAT.equals(entry.get("format"))
                    && entry.get("totals") instanceof Map<?, ?> values
                    && FIELDS.stream().allMatch(field -> values.get(field) instanceof Number)) {
                Map<String, Long> result = new LinkedHashMap<>();
                FIELDS.forEach(
                        field -> result.put(field, ((Number) values.get(field)).longValue()));
                return result;
            }
            key += ":";
        }
        return Map.of();
    }

    public static void start(Map<String, Object> extras, CharacterDocument doc) {
        start(extras, doc, null);
    }

    public static void start(Map<String, Object> extras, CharacterDocument doc,
            SystemManifest manifest) {
        if (!read(extras).isEmpty()) {
            return;
        }
        String key = KEY;
        while (extras.containsKey(key)) {
            key += ":";
        }
        extras.put(key, Map.of("format", FORMAT, "totals", totals(doc, manifest)));
    }

    public static void clear(Map<String, Object> extras) {
        String key = KEY;
        while (extras.containsKey(key)) {
            if (extras.get(key) instanceof Map<?, ?> entry && FORMAT.equals(entry.get("format"))
                    && entry.get("totals") instanceof Map<?, ?> values
                    && FIELDS.stream().allMatch(field -> values.get(field) instanceof Number)) {
                extras.remove(key);
                return;
            }
            key += ":";
        }
    }
}
