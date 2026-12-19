package io.github.spechurkin.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.spechurkin.media.MediaRef;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Canonical mutable-snapshot document persisted as payload_json in SQLite.
 * Unknown vtmcl fields are preserved verbatim in extraFields for lossless round-trip.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CharacterDocument(
    String id,
    String systemId,
    int schemaVersion,
    String mode,
    String name,
    String player,
    String chronicle,
    String nature,
    String demeanor,
    String concept,
    String clan,
    int generation,
    String sire,
    MediaRef portrait,
    Map<String, Integer> attributes,
    Map<String, String> attributeSpecialties,
    Map<String, Integer> abilities,
    Map<String, String> abilitySpecialties,
    List<NamedTrait> customAbilities,
    List<NamedTrait> disciplines,
    List<NamedTrait> backgrounds,
    Map<String, Integer> virtues,
    List<CostedTrait> merits,
    List<CostedTrait> flaws,
    String pathName,
    String pathBearing,
    int humanity,
    int willpowerPermanent,
    int willpowerTemporary,
    int bloodPool,
    List<String> health,
    int experienceTotal,
    String notes,
    Map<String, Object> extraFields
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final int HEALTH_LEVELS = 7;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NamedTrait(String id, String name, int value, String specialty) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CostedTrait(String id, String name, int cost) {}

    public static CharacterDocument newVampireV20(String id, String initialName) {
        Map<String, Integer> attrs = new LinkedHashMap<>();
        for (String key : List.of(
            "strength", "dexterity", "stamina",
            "charisma", "manipulation", "appearance",
            "perception", "intelligence", "wits"
        )) {
            attrs.put(key, 1);
        }

        Map<String, Integer> abils = new LinkedHashMap<>();
        for (String key : List.of(
            "alertness", "athletics", "awareness", "brawl", "empathy",
            "expression", "intimidation", "leadership", "streetwise", "subterfuge",
            "animal_ken", "crafts", "drive", "etiquette", "firearms",
            "larceny", "melee", "performance", "stealth", "survival",
            "academics", "computer", "finance", "investigation", "law",
            "medicine", "occult", "politics", "science", "technology"
        )) {
            abils.put(key, 0);
        }

        Map<String, Integer> virtues = new LinkedHashMap<>();
        virtues.put("conscience", 1);
        virtues.put("self_control", 1);
        virtues.put("courage", 1);

        List<String> health = new ArrayList<>();
        for (int i = 0; i < HEALTH_LEVELS; i++) {
            health.add("none");
        }

        return new CharacterDocument(
            id,
            "vtm-v20",
            CURRENT_SCHEMA_VERSION,
            "creation",
            initialName == null ? "" : initialName,
            "",
            "",
            "",
            "",
            "",
            "",
            13,
            "",
            null,
            attrs,
            new LinkedHashMap<>(),
            abils,
            new LinkedHashMap<>(),
            new ArrayList<>(),
            new ArrayList<>(),
            new ArrayList<>(),
            virtues,
            new ArrayList<>(),
            new ArrayList<>(),
            "Humanity",
            "",
            2,
            1,
            1,
            10,
            health,
            0,
            "",
            new LinkedHashMap<>()
        );
    }

    public CharacterDocument withPortrait(MediaRef newPortrait) {
        return new CharacterDocument(
            id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor,
            concept, clan, generation, sire, newPortrait, attributes, attributeSpecialties,
            abilities, abilitySpecialties, customAbilities, disciplines, backgrounds,
            virtues, merits, flaws, pathName, pathBearing, humanity, willpowerPermanent,
            willpowerTemporary, bloodPool, health, experienceTotal, notes, extraFields
        );
    }
}
