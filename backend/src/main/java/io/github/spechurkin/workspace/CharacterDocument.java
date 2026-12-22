package io.github.spechurkin.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.systems.SystemManifest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Canonical mutable-snapshot document persisted as payload_json in SQLite. Unknown vtmcl fields are
 * preserved verbatim in extraFields for lossless round-trip.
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
        Map<String, String> virtueKinds,
        Map<String, Integer> initialVirtues,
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
        String experienceText,
        String notes,
        CharacterDetails details,
        Map<String, Object> extraFields
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final int HEALTH_LEVELS = 7;
    public static final int EXTRA_BRUISED_INDEX = HEALTH_LEVELS;

    public CharacterDocument {
        if (health == null || health.size() < HEALTH_LEVELS) {
            health = health == null ? new ArrayList<>() : new ArrayList<>(health);
            while (health.size() < HEALTH_LEVELS) {
                health.add("none");
            }
        }
        Map<String, String> selectedVirtues = new LinkedHashMap<>();
        if (virtueKinds != null) {
            if ("conviction".equals(virtueKinds.get("conscience"))) {
                selectedVirtues.put("conscience", "conviction");
            }
            if ("instinct".equals(virtueKinds.get("self_control"))) {
                selectedVirtues.put("self_control", "instinct");
            }
        }
        virtueKinds = Map.copyOf(selectedVirtues);
        Map<String, Integer> startingVirtues = new LinkedHashMap<>();
        if (initialVirtues != null) {
            for (String key : List.of("conscience", "self_control", "courage")) {
                Integer value = initialVirtues.get(key);
                if (value != null && value >= 0 && value <= 5) {
                    startingVirtues.put(key, value);
                }
            }
        }
        initialVirtues = Map.copyOf(startingVirtues);
        if (experienceText == null) {
            Object sheet = extraFields == null ? null : extraFields.get("Charsheet");
            Object state = sheet instanceof Map<?, ?> map ? map.get("state") : null;
            Object original = state instanceof Map<?, ?> map ? map.get("experience") : null;
            experienceText =
                    original instanceof String text && numericExperience(text) == experienceTotal
                            ? text : Integer.toString(experienceTotal);
        }
        details = details == null ? CharacterDetails.EMPTY : details;
    }

    public CharacterDocument(
            String id, String systemId, int schemaVersion, String mode, String name, String player,
            String chronicle, String nature, String demeanor, String concept, String clan,
            int generation, String sire, MediaRef portrait, Map<String, Integer> attributes,
            Map<String, String> attributeSpecialties, Map<String, Integer> abilities,
            Map<String, String> abilitySpecialties, List<NamedTrait> customAbilities,
            List<NamedTrait> disciplines, List<NamedTrait> backgrounds,
            Map<String, Integer> virtues, Map<String, String> virtueKinds,
            Map<String, Integer> initialVirtues, List<CostedTrait> merits, List<CostedTrait> flaws,
            String pathName, String pathBearing, int humanity, int willpowerPermanent,
            int willpowerTemporary, int bloodPool, List<String> health, int experienceTotal,
            String experienceText, String notes, Map<String, Object> extraFields
    ) {
        this(id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor, concept,
                clan, generation, sire, portrait, attributes, attributeSpecialties, abilities,
                abilitySpecialties, customAbilities, disciplines, backgrounds, virtues, virtueKinds,
                initialVirtues, merits, flaws, pathName, pathBearing, humanity, willpowerPermanent,
                willpowerTemporary, bloodPool, health, experienceTotal, experienceText, notes,
                CharacterDetails.EMPTY, extraFields);
    }

    public static int numericExperience(String text) {
        try {
            return Math.max(0, Integer.parseInt(text.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static CharacterDocument newForManifest(String id, String initialName,
            SystemManifest manifest) {
        Map<String, Integer> attrs = new LinkedHashMap<>();
        for (String key : sectionItems(manifest, "attributes")) {
            attrs.put(key, 1);
        }
        if (attrs.isEmpty()) {
            for (String key : List.of(
                    "strength", "dexterity", "stamina",
                    "charisma", "manipulation", "appearance",
                    "perception", "intelligence", "wits"
            )) {
                attrs.put(key, 1);
            }
        }

        Map<String, Integer> abils = new LinkedHashMap<>();
        for (String key : sectionItems(manifest, "abilities")) {
            abils.put(key, 0);
        }
        if (abils.isEmpty()) {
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
        }

        Map<String, Integer> virtues = new LinkedHashMap<>();
        for (String key : groupItems(manifest, "advantages", "virtues")) {
            virtues.put(key, 1);
        }
        if (virtues.isEmpty()) {
            virtues.put("conscience", 1);
            virtues.put("self_control", 1);
            virtues.put("courage", 1);
        }

        int defaultGeneration = manifest.sections() == null ? 13 : manifest.sections().stream()
                .filter(s -> s.fields() != null)
                .flatMap(s -> s.fields().stream())
                .filter(f -> "generation".equals(f.id()) && f.defaultValue() != null)
                .map(SystemManifest.FieldDef::defaultValue)
                .findFirst().orElse(13);

        List<String> health = new ArrayList<>();
        for (int i = 0; i < HEALTH_LEVELS; i++) {
            health.add("none");
        }

        return new CharacterDocument(
                id,
                manifest.id(),
                CURRENT_SCHEMA_VERSION,
                "creation",
                initialName == null ? "" : initialName,
                "",
                "",
                "",
                "",
                "",
                "",
                defaultGeneration,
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
                Map.of(),
                Map.of(),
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
                "0",
                "",
                new LinkedHashMap<>()
        );
    }

    private static List<String> sectionItems(SystemManifest manifest, String sectionId) {
        if (manifest == null || manifest.sections() == null) {
            return List.of();
        }
        return manifest.sections().stream()
                .filter(s -> sectionId.equals(s.id()) && s.groups() != null)
                .flatMap(s -> s.groups().stream())
                .filter(g -> g.items() != null)
                .flatMap(g -> g.items().stream())
                .toList();
    }

    private static List<String> groupItems(SystemManifest manifest, String sectionId,
            String groupId) {
        if (manifest == null || manifest.sections() == null) {
            return List.of();
        }
        return manifest.sections().stream()
                .filter(s -> sectionId.equals(s.id()) && s.groups() != null)
                .flatMap(s -> s.groups().stream())
                .filter(g -> groupId.equals(g.id()) && g.items() != null)
                .flatMap(g -> g.items().stream())
                .toList();
    }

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
                Map.of(),
                Map.of(),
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
                "0",
                "",
                new LinkedHashMap<>()
        );
    }

    public CharacterDocument withPortrait(MediaRef newPortrait) {
        Map<String, Object> updatedExtras = extraFields;
        if (hasLegacyPortraitReference()) {
            updatedExtras = new LinkedHashMap<>(extraFields);
            Map<?, ?> reference = (Map<?, ?>) extraFields.get("portrait");
            Map<Object, Object> remaining = new LinkedHashMap<>(reference);
            for (String key : List.of("assetId", "sha256", "mimeType", "remoteUrl")) {
                remaining.remove(key);
            }
            if (remaining.isEmpty()) {
                updatedExtras.remove("portrait");
            } else {
                updatedExtras.put("portrait", remaining);
            }
        }
        if (extraFields != null && extraFields.get("Charsheet") instanceof Map<?, ?> sheet
                && sheet.containsKey("characterImage")) {
            if (updatedExtras == extraFields) {
                updatedExtras = new LinkedHashMap<>(extraFields);
            }
            Map<Object, Object> updatedSheet = new LinkedHashMap<>(sheet);
            updatedSheet.remove("characterImage");
            updatedExtras.put("Charsheet", updatedSheet);
        }
        return new CharacterDocument(
                id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor,
                concept, clan, generation, sire, newPortrait, attributes, attributeSpecialties,
                abilities, abilitySpecialties, customAbilities, disciplines, backgrounds,
                virtues, virtueKinds, initialVirtues, merits, flaws, pathName, pathBearing,
                humanity, willpowerPermanent,
                willpowerTemporary, bloodPool, health, experienceTotal, experienceText, notes,
                details, updatedExtras
        );
    }

    public boolean hasLegacyPortraitReference() {
        return extraFields != null && extraFields.get("portrait") instanceof Map<?, ?> ref
                && ref.get("assetId") instanceof String id && !id.isBlank()
                && ref.get("sha256") instanceof String hash && !hash.isBlank();
    }

    CharacterDocument withExtraFields(Map<String, Object> fields) {
        return new CharacterDocument(
                id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor,
                concept, clan, generation, sire, portrait, attributes, attributeSpecialties,
                abilities, abilitySpecialties, customAbilities, disciplines, backgrounds,
                virtues, virtueKinds, initialVirtues, merits, flaws, pathName, pathBearing,
                humanity, willpowerPermanent,
                willpowerTemporary, bloodPool, health, experienceTotal, experienceText, notes,
                details, fields
        );
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NamedTrait(String id, String name, int value, String specialty,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String abilityGroup,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Boolean clanDiscipline) {

        public NamedTrait {
            name = name == null ? "" : name;
            specialty = specialty == null ? "" : specialty;
        }

        public NamedTrait(String id, String name, int value, String specialty) {
            this(id, name, value, specialty, null, null);
        }

        public NamedTrait(String id, String name, int value, String specialty,
                String abilityGroup) {
            this(id, name, value, specialty, abilityGroup, null);
        }

    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CostedTrait(String id, String name, int cost,
                              @JsonInclude(JsonInclude.Include.NON_EMPTY) String detail) {

        public CostedTrait {
            name = name == null ? "" : name;
            detail = detail == null ? "" : detail;
        }

        public CostedTrait(String id, String name, int cost) {
            this(id, name, cost, "");
        }

    }
}
