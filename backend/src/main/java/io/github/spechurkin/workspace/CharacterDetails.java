package io.github.spechurkin.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.spechurkin.workspace.CharacterDocument.NamedTrait;

import java.util.List;
import java.util.Set;

/**
 * Page-two descriptive profile fields and auxiliary lists persisted inside CharacterDocument.
 * Native vtmcl fields are mapped directly during import/export; desktop-only fields live in a
 * versioned _wodV20Details extension block.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CharacterDetails(
        String history,
        String goals,
        String appearanceDescription,
        String dateOfBirth,
        String apparentAge,
        String dateOfDeath,
        String sex,
        String race,
        String hair,
        String eyes,
        String heightWeight,
        String build,
        String nationality,
        String alliesAndContacts,
        String possessions,
        List<NamedTrait> otherTraits,
        List<RitualEntry> rituals,
        List<CombatEntry> combat
) {

    public static final Set<String> TEXT_FIELDS = Set.of(
            "history", "goals", "appearanceDescription",
            "dateOfBirth", "apparentAge", "dateOfDeath", "sex", "race",
            "hair", "eyes", "heightWeight", "build", "nationality",
            "alliesAndContacts", "possessions"
    );

    public static final CharacterDetails EMPTY = new CharacterDetails(
            "", "", "", "", "", "", "", "", "", "", "", "", "", "", "",
            List.of(), List.of(), List.of()
    );

    public CharacterDetails {
        history = clean(history);
        goals = clean(goals);
        appearanceDescription = clean(appearanceDescription);
        dateOfBirth = clean(dateOfBirth);
        apparentAge = clean(apparentAge);
        dateOfDeath = clean(dateOfDeath);
        sex = clean(sex);
        race = clean(race);
        hair = clean(hair);
        eyes = clean(eyes);
        heightWeight = clean(heightWeight);
        build = clean(build);
        nationality = clean(nationality);
        alliesAndContacts = clean(alliesAndContacts);
        possessions = clean(possessions);
        otherTraits = otherTraits == null ? List.of() : List.copyOf(otherTraits);
        rituals = rituals == null ? List.of() : List.copyOf(rituals);
        combat = combat == null ? List.of() : List.copyOf(combat);
    }

    private static String clean(String value) {
        return value == null ? "" : value;
    }

    public boolean hasExtensionFields() {
        return !dateOfBirth.isEmpty() || !dateOfDeath.isEmpty() || !race.isEmpty()
                || !hair.isEmpty() || !eyes.isEmpty() || !heightWeight.isEmpty()
                || !build.isEmpty() || !nationality.isEmpty() || !combat.isEmpty();
    }

    public String textField(String key) {
        if (key == null) {
            return null;
        }
        return switch (key) {
            case "history" -> history;
            case "goals" -> goals;
            case "appearanceDescription" -> appearanceDescription;
            case "dateOfBirth" -> dateOfBirth;
            case "apparentAge" -> apparentAge;
            case "dateOfDeath" -> dateOfDeath;
            case "sex" -> sex;
            case "race" -> race;
            case "hair" -> hair;
            case "eyes" -> eyes;
            case "heightWeight" -> heightWeight;
            case "build" -> build;
            case "nationality" -> nationality;
            case "alliesAndContacts" -> alliesAndContacts;
            case "possessions" -> possessions;
            default -> null;
        };
    }

    public CharacterDetails withTextField(String key, String raw) {
        if (key == null) {
            return this;
        }
        String value = clean(raw);
        return switch (key) {
            case "history" -> new CharacterDetails(value, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "goals" -> new CharacterDetails(history, value, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "appearanceDescription" -> new CharacterDetails(history, goals, value,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "dateOfBirth" -> new CharacterDetails(history, goals, appearanceDescription,
                    value, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "apparentAge" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, value, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "dateOfDeath" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, value, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "sex" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, value, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "race" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, value, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "hair" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, value, eyes, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "eyes" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, value, heightWeight,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "heightWeight" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, value,
                    build, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "build" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    value, nationality, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "nationality" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, value, alliesAndContacts, possessions,
                    otherTraits, rituals, combat);
            case "alliesAndContacts" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, value, possessions,
                    otherTraits, rituals, combat);
            case "possessions" -> new CharacterDetails(history, goals, appearanceDescription,
                    dateOfBirth, apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight,
                    build, nationality, alliesAndContacts, value,
                    otherTraits, rituals, combat);
            default -> this;
        };
    }

    public CharacterDetails withOtherTraits(List<NamedTrait> traits) {
        return new CharacterDetails(history, goals, appearanceDescription, dateOfBirth,
                apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight, build, nationality,
                alliesAndContacts, possessions, traits, rituals, combat);
    }

    public CharacterDetails withRituals(List<RitualEntry> entries) {
        return new CharacterDetails(history, goals, appearanceDescription, dateOfBirth,
                apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight, build, nationality,
                alliesAndContacts, possessions, otherTraits, entries, combat);
    }

    public CharacterDetails withCombat(List<CombatEntry> entries) {
        return new CharacterDetails(history, goals, appearanceDescription, dateOfBirth,
                apparentAge, dateOfDeath, sex, race, hair, eyes, heightWeight, build, nationality,
                alliesAndContacts, possessions, otherTraits, rituals, entries);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RitualEntry(String id, String name, String level) {

        public RitualEntry {
            name = clean(name);
            level = clean(level);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CombatEntry(
            String id,
            String name,
            String difficulty,
            String damage,
            String range,
            String rate,
            String clip,
            String size
    ) {

        public CombatEntry {
            name = clean(name);
            difficulty = clean(difficulty);
            damage = clean(damage);
            range = clean(range);
            rate = clean(rate);
            clip = clean(clip);
            size = clean(size);
        }
    }
}
