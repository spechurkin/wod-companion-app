package io.github.spechurkin.interop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves only unambiguous V20 costs, including localized names.
 */
final class CostedTraitCatalog {

    private static final Map<String, Map<String, Set<Integer>>> COSTS = load();

    private CostedTraitCatalog() {
    }

    static int cost(String kind, String name) {
        Set<Integer> values = COSTS.getOrDefault(kind, Map.of()).get(normalize(name));
        return values != null && values.size() == 1 ? values.iterator().next() : 0;
    }

    private static Map<String, Map<String, Set<Integer>>> load() {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream costsStream = CostedTraitCatalog.class.getResourceAsStream(
                "/systems/vtm-costed-traits.json");
                InputStream aliasesStream = CostedTraitCatalog.class.getResourceAsStream(
                        "/systems/vtm-choice-groups.json")) {
            if (costsStream == null || aliasesStream == null) {
                throw new IllegalStateException("Missing Vampire trait catalog");
            }
            JsonNode costs = mapper.readTree(costsStream);
            JsonNode aliases = mapper.readTree(aliasesStream);
            Map<String, Map<String, Set<Integer>>> result = new HashMap<>();
            for (String kind : List.of("merits", "flaws")) {
                Map<String, Set<Integer>> names = new HashMap<>();
                costs.path(kind).properties().forEach(entry -> {
                    Set<Integer> values = new HashSet<>();
                    entry.getValue().forEach(value -> values.add(value.asInt()));
                    add(names, entry.getKey(), values);
                });
                for (JsonNode alias : aliases.path(kind)) {
                    String name = alias.path("name").asText();
                    String english = alias.path("en").asText();
                    if (!english.isEmpty() && costs.path(kind).has(name)) {
                        Set<Integer> values = new HashSet<>();
                        costs.path(kind).path(name).forEach(value -> values.add(value.asInt()));
                        add(names, english, values);
                    }
                }
                result.put(kind, names);
            }
            return result;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load V20 trait costs", e);
        }
    }

    private static void add(Map<String, Set<Integer>> names, String name, Set<Integer> values) {
        names.computeIfAbsent(normalize(name), ignored -> new HashSet<>()).addAll(values);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
