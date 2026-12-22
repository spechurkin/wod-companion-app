package io.github.spechurkin.systems.calculators;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.workspace.CharacterDocument.NamedTrait;

import java.io.IOException;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Clan-specific V20 creation rules; unknown or variable lineages require a user choice.
 */
final class ClanDisciplines {

    private static final ClanDisciplines INSTANCE = load();
    private final Map<String, Clan> clans;
    private final Map<String, String> disciplines;

    private ClanDisciplines(Map<String, Clan> clans, Map<String, String> disciplines) {
        this.clans = clans;
        this.disciplines = disciplines;
    }

    static ClanDisciplines instance() {
        return INSTANCE;
    }

    private static ClanDisciplines load() {
        try (var input = ClanDisciplines.class
                .getResourceAsStream("/systems/vtm-clan-disciplines.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing Vampire clan disciplines");
            }
            JsonNode root = new ObjectMapper().readTree(input);
            Map<String, String> disciplines = new HashMap<>();
            for (JsonNode discipline : root.path("disciplines")) {
                String name = normalize(discipline.path("name").asText());
                for (JsonNode alias : discipline.path("aliases")) {
                    disciplines.put(normalize(alias.asText()), name);
                }
            }
            Map<String, Clan> clans = new HashMap<>();
            for (JsonNode entry : root.path("clans")) {
                if (entry.path("manual").asBoolean()) {
                    continue;
                }
                Set<String> names = new HashSet<>();
                for (JsonNode discipline : entry.path("disciplines")) {
                    names.add(normalize(discipline.asText()));
                }
                Clan clan = new Clan(Set.copyOf(names), entry.path("freeChoice").asBoolean(),
                        normalize(entry.path("freeFirstDot").asText()));
                for (JsonNode alias : entry.path("aliases")) {
                    clans.put(normalize(alias.asText()), clan);
                }
            }
            return new ClanDisciplines(Map.copyOf(clans), Map.copyOf(disciplines));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load V20 clan disciplines", e);
        }
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]", "");
    }

    Classification classify(String clanName, NamedTrait trait) {
        if (trait.clanDiscipline() != null) {
            return trait.clanDiscipline() ? Classification.CLAN : Classification.OTHER;
        }
        return classifyAutomatically(clanName, trait);
    }

    Classification classifyAutomatically(String clanName, NamedTrait trait) {
        if (clanName == null || trait.name() == null || trait.name().isBlank()) {
            return Classification.UNKNOWN;
        }
        Clan clan = clans.get(normalize(clanName));
        if (clan == null) {
            return Classification.UNKNOWN;
        }
        if (clan.freeChoice()) {
            return Classification.CLAN;
        }
        String discipline = disciplines.get(normalize(trait.name()));
        if (discipline == null) {
            return Classification.UNKNOWN;
        }
        return clan.disciplines().contains(discipline) ? Classification.CLAN : Classification.OTHER;
    }

    int freeDots(String clanName, NamedTrait trait) {
        Clan clan = clanName == null ? null : clans.get(normalize(clanName));
        String discipline = trait.name() == null ? null : disciplines.get(normalize(trait.name()));
        return clan != null && discipline != null && discipline.equals(clan.freeFirstDot())
                && classify(clanName, trait) == Classification.CLAN && trait.value() > 0 ? 1 : 0;
    }

    boolean hasFreeStartingDot(String clanName) {
        Clan clan = clanName == null ? null : clans.get(normalize(clanName));
        return clan != null && !clan.freeFirstDot().isEmpty();
    }

    boolean usesCaitiffExperienceCosts(String clanName) {
        Clan clan = clanName == null ? null : clans.get(normalize(clanName));
        return clan != null && clan.freeChoice();
    }

    enum Classification {
        CLAN, OTHER, UNKNOWN
    }

    private record Clan(Set<String> disciplines, boolean freeChoice, String freeFirstDot) {

    }
}
