package io.github.spechurkin.interop;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDetails;
import io.github.spechurkin.workspace.CharacterDetails.CombatEntry;
import io.github.spechurkin.workspace.CharacterDetails.RitualEntry;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterDocument.CostedTrait;
import io.github.spechurkin.workspace.CharacterDocument.NamedTrait;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Maps the shared vtmcl envelope and legacy flat desktop files to editable documents.
 */
public final class InteropCodec {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ObjectNode TEMPLATE = loadTemplate();
    private static final DefaultIndenter INDENT = new DefaultIndenter("  ", "\n");
    private static final ObjectWriter WRITER = MAPPER.writer(new DefaultPrettyPrinter()
            .withSeparators(Separators.createDefaultInstance()
                    .withObjectFieldValueSpacing(Separators.Spacing.AFTER)
                    .withArrayEmptySeparator("").withObjectEmptySeparator(""))
            .withObjectIndenter(INDENT).withArrayIndenter(INDENT));
    private static final Pattern GENERATION = Pattern.compile("^\\s*(\\d{1,2})(?!\\d)");
    private static final Pattern COST = Pattern.compile(
            "\\s*\\((\\d+)\\s*(?:points?|pts?\\.?|пункт(?:а|ов)?|очк(?:о|а|ов))\\s*\\)\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final List<String> DAMAGE = List.of("none", "bashing", "lethal", "aggravated");
    private static final List<String> LEVELS = List.of(
            "bruised", "hurt", "injured", "wounded", "mauled", "crippled", "incapacitated");
    private static final String EXTRA_BRUISED_KEY = "_wodV20ExtraBruised";
    private static final String SLOT_SPECIALTIES_KEY = "_wodV20SlotSpecialties";
    private static final String CLAN_DISCIPLINE_KEY = "_wodV20ClanDiscipline";
    private static final String ABILITY_GROUP_KEY = "_wodV20AbilityGroup";
    private static final String MODE_KEY = "_wodV20Mode";
    private static final String INITIAL_VIRTUES_KEY = "_wodV20InitialVirtues";
    private static final String VIRTUE_KINDS_KEY = "_wodV20VirtueKinds";
    private static final String DETAILS_EXT_KEY = "_wodV20Details";
    private static final List<String> DETAILS_EXT_TEXT_FIELDS = List.of(
            "dateOfBirth", "dateOfDeath", "race", "hair", "eyes",
            "heightWeight", "build", "nationality"
    );
    private static final List<String> SLOTS = List.of(
            "talent1", "talent2", "skill1", "skill2", "knowledge1", "knowledge2");
    private static final Map<String, String> FLAT_SYSTEM_PRESETS = Map.of(
            "da-vampire", "vampire_da_v20",
            "vtm-revised", "vampire_v3_revised",
            "hh2", "hunter_v20",
            "ctd-v20", "changeling_v20",
            "mta-v20", "mage_v20"
    );
    private static final Set<String> KNOWN_KEYS = Set.of(
            "id", "system", "systemId", "schemaVersion", "mode",
            "name", "player", "chronicle", "nature", "demeanor", "concept",
            "clan", "generation", "sire", "portrait",
            "attributes", "attributeSpecialties", "abilities", "abilitySpecialties",
            "abilitiesExtension",
            "customAbilities", "disciplines", "backgrounds", "virtues",
            "merits", "flaws", "pathName", "pathBearing",
            "humanity", "willpowerPermanent", "willpowerTemporary", "willpower",
            "bloodPool", "health", "experienceTotal", "experienceText", "experience", "notes",
            "details", "extraFields"
    );

    private final SystemRegistry systems;
    private final MediaStore mediaStore;

    public InteropCodec(SystemRegistry systems, MediaStore mediaStore) {
        this.systems = systems;
        this.mediaStore = mediaStore;
    }

    private static ObjectNode loadTemplate() {
        String path = "/interop/vtmcl.json";
        try (InputStream input = InteropCodec.class.getResourceAsStream(path)) {
            return MAPPER.readValue(input, ObjectNode.class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load vtmcl export template", e);
        }
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode v = node.path(field);
        return v.isTextual() ? v.asText() : fallback;
    }

    private static boolean isV20System(String system) {
        return system == null || system.isBlank()
                || Set.of("vtm-v20", "vtm_v20", "vampire_v20")
                .contains(system.trim().toLowerCase(Locale.ROOT));
    }

    private static String validMode(JsonNode value) {
        return value.isTextual() && Set.of("creation", "freebie", "experience")
                .contains(value.textValue())
                ? value.textValue() : null;
    }

    private static String modeKey(JsonNode root) {
        String key = MODE_KEY;
        while (root.has(key) && validMode(root.path(key)) == null) {
            key += ":";
        }
        return key;
    }

    private static void mergeIntMap(JsonNode node, Map<String, Integer> target) {
        if (!node.isObject()) {
            return;
        }
        node.properties().forEach(e -> {
            JsonNode value = e.getValue();
            boolean known = target.containsKey(e.getKey())
                    || ("animalken".equals(e.getKey()) && target.containsKey("animal_ken"));
            Integer parsed = null;
            if (value.isIntegralNumber() && value.canConvertToInt()) {
                parsed = value.intValue();
            } else if (value.isTextual() && known) {
                try {
                    parsed = Integer.valueOf(value.textValue().trim());
                } catch (NumberFormatException ignored) {
                    // Unknown extension values remain in the imported JSON.
                }
            }
            if (parsed != null) {
                target.put(e.getKey(), parsed);
            } else if (!value.isNull() && known) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        });
    }

    private static void validateContainers(JsonNode sheet, boolean nativeFile) {
        List<String> objects = new ArrayList<>(List.of("attributes", "abilities", "virtues",
                "attributeSpecialties", "abilitySpecialties", "abilitiesExtension"));
        if (nativeFile) {
            objects.addAll(List.of("profile", "state"));
        }
        for (String key : objects) {
            if (sheet.hasNonNull(key) && !sheet.path(key).isObject()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        for (String key : List.of("customAbilities", "disciplines", "backgrounds",
                "merits", "flaws", "otherTraits", "rituals")) {
            if (sheet.hasNonNull(key) && !sheet.path(key).isArray()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        JsonNode profile = nativeFile ? sheet.path("profile") : sheet;
        JsonNode state = nativeFile ? sheet.path("state") : sheet;
        for (String key : List.of("name", "player", "chronicle", "nature", "demeanor", "concept",
                "clan", "sire")) {
            if (profile.hasNonNull(key) && !profile.path(key).isTextual()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        JsonNode generation = profile.path("generation");
        if (!generation.isMissingNode() && !generation.isNull() && !generation.isTextual()
                && !(generation.isIntegralNumber() && generation.canConvertToInt())) {
            throw new IllegalArgumentException("JSON_SHEET_INVALID");
        }
        for (String key : nativeFile ? List.of("pathName", "bearingName")
                : List.of("pathName", "pathBearing")) {
            if (state.hasNonNull(key) && !state.path(key).isTextual()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        if (sheet.hasNonNull("notes") && !sheet.path("notes").isTextual()
                || nativeFile && sheet.hasNonNull("characterImage") && !sheet.path("characterImage")
                .isTextual()) {
            throw new IllegalArgumentException("JSON_SHEET_INVALID");
        }
        if (nativeFile) {
            for (String key : List.of("charHistory", "goals", "appearanceDescription",
                    "alliesAndContacts", "possessions")) {
                if (sheet.hasNonNull(key) && !sheet.path(key).isTextual()) {
                    throw new IllegalArgumentException("JSON_SHEET_INVALID");
                }
            }
            if (profile.hasNonNull("sex") && !profile.path("sex").isTextual()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
            JsonNode age = profile.path("age");
            if (!age.isMissingNode() && !age.isNull() && !age.isTextual()
                    && !(age.isIntegralNumber() && age.canConvertToInt())) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        for (String key : nativeFile
                ? List.of("humanity", "willpowerRating", "willpowerPool")
                : List.of("humanity", "willpowerPermanent", "willpowerTemporary")) {
            validateRating(state, key, 10);
        }
        validateRating(state, nativeFile ? "bloodpool" : "bloodPool", Integer.MAX_VALUE);
        if (!nativeFile && state.hasNonNull("willpower")) {
            JsonNode willpower = state.path("willpower");
            if (!willpower.isObject()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
            if (!state.hasNonNull("willpowerPermanent")) {
                validateRating(willpower, "permanent", 10);
            }
            if (!state.hasNonNull("willpowerTemporary")) {
                validateRating(willpower, "temporary", 10);
            }
        }
        for (String key : List.of("experience", "experienceText", "experienceTotal")) {
            if (state.hasNonNull(key) && !state.path(key).isTextual() && !state.path(key)
                    .isNumber()) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
        }
        JsonNode extension = sheet.path("abilitiesExtension");
        if (extension.isObject()) {
            for (String slot : SLOTS) {
                String name = slotField(slot, "Name");
                String value = slotField(slot, "Value");
                if ((extension.hasNonNull(name) && !extension.path(name).isTextual())
                        || (extension.hasNonNull(value) && !optionalInteger(extension, value,
                        false))) {
                    throw new IllegalArgumentException("JSON_SHEET_INVALID");
                }
            }
        }
        JsonNode health = sheet.path("health");
        if (!health.isMissingNode() && !health.isNull() && !health.isObject()
                && !health.isArray()) {
            throw new IllegalArgumentException("JSON_SHEET_INVALID");
        }
        if (health.isArray()) {
            if (health.size() > LEVELS.size() + 1) {
                throw new IllegalArgumentException("JSON_SHEET_INVALID");
            }
            for (JsonNode level : health) {
                damageLevel(level);
            }
        } else if (health.isObject()) {
            for (String key : LEVELS) {
                damageLevel(health.path(key));
            }
        }
    }

    private static void validateRating(JsonNode node, String key, int max) {
        if (!node.hasNonNull(key)) {
            return;
        }
        if (!optionalNonnegativeInteger(node, key) || node.path(key).asInt() > max) {
            throw new IllegalArgumentException("JSON_SHEET_INVALID");
        }
    }

    private static int damageLevel(JsonNode level) {
        if (level.isMissingNode() || level.isNull()) {
            return 0;
        }
        if (level.isIntegralNumber() && level.canConvertToInt()
                && level.intValue() >= 0 && level.intValue() < DAMAGE.size()) {
            return level.intValue();
        }
        if (level.isTextual()) {
            String value = level.textValue();
            if (value.isEmpty()) {
                return 0;
            }
            int named = DAMAGE.indexOf(value);
            if (named >= 0) {
                return named;
            }
            if (value.length() == 1 && value.charAt(0) >= '0' && value.charAt(0) <= '3') {
                return value.charAt(0) - '0';
            }
        }
        throw new IllegalArgumentException("JSON_SHEET_INVALID");
    }

    private static String extraBruisedKey(JsonNode health) {
        String key = EXTRA_BRUISED_KEY;
        while (health.has(key)) {
            try {
                if (health.path(key).isNull()) {
                    key += ":";
                    continue;
                }
                damageLevel(health.path(key));
                return key;
            } catch (IllegalArgumentException ignored) {
                key += ":";
            }
        }
        return key;
    }

    private static void mergeStringMap(JsonNode node, Map<String, String> target) {
        if (!node.isObject()) {
            return;
        }
        node.properties().forEach(e -> {
            if (e.getValue().isTextual()) {
                target.put(e.getKey(), e.getValue().asText());
            }
        });
    }

    private static List<NamedTrait> namedList(JsonNode items, String key) {
        List<NamedTrait> list = new ArrayList<>();
        for (int i = 0; items.isArray() && i < items.size(); i++) {
            JsonNode item = items.get(i);
            if (isNamedTrait(item)) {
                list.add(new NamedTrait(uniqueImportedId(items, i, key, false),
                        text(item, "name", ""),
                        item.path("value").asInt(), text(item, "specialty", ""), null,
                        "disciplines".equals(key) ? clanDisciplineOverride(item) : null));
            }
        }
        return list;
    }

    private static List<NamedTrait> customAbilities(JsonNode sheet) {
        JsonNode extension = sheet.path("abilitiesExtension");
        List<NamedTrait> list = new ArrayList<>();
        for (String slot : SLOTS) {
            String name = text(extension, slotField(slot, "Name"), "");
            int value = extension.path(slotField(slot, "Value")).asInt();
            String specialty = slotSpecialty(extension, slot);
            if (!name.isEmpty() || value != 0 || !specialty.isEmpty()) {
                list.add(new NamedTrait(slot, name, value, specialty));
            }
        }
        JsonNode custom = sheet.path("customAbilities");
        for (int i = 0; custom.isArray() && i < custom.size(); i++) {
            JsonNode item = custom.get(i);
            if (isNamedTrait(item)) {
                String originalId = text(item, "id", "");
                boolean legacySlot = SLOTS.contains(originalId)
                        && list.stream().noneMatch(trait -> originalId.equals(trait.id()))
                        && item.properties().stream().allMatch(field ->
                        Set.of("id", "name", "value", "specialty").contains(field.getKey()));
                list.add(new NamedTrait(legacySlot ? originalId : customAbilityId(custom, i),
                        text(item, "name", ""),
                        item.path("value").asInt(), text(item, "specialty", ""),
                        readAbilityGroup(item)));
            }
        }
        return list;
    }

    private static String abilityGroup(String value) {
        return Set.of("talents", "skills", "knowledges").contains(value) ? value : null;
    }

    private static String readAbilityGroup(JsonNode item) {
        String key = ABILITY_GROUP_KEY;
        while (item.has(key)) {
            String group = abilityGroup(text(item, key, ""));
            if (group != null) {
                return group;
            }
            key += ":";
        }
        return abilityGroup(text(item, "abilityGroup", ""));
    }

    private static void writeAbilityGroup(ObjectNode item, String group) {
        boolean direct = abilityGroup(text(item, "abilityGroup", "")) != null;
        if (direct) {
            if (group == null) {
                item.remove("abilityGroup");
            } else {
                item.put("abilityGroup", group);
            }
        }
        String key = ABILITY_GROUP_KEY;
        String available = null;
        while (item.has(key)) {
            if (abilityGroup(text(item, key, "")) != null) {
                item.remove(key);
                if (available == null) {
                    available = key;
                }
            }
            key += ":";
        }
        if (group != null && !direct) {
            item.put(available == null ? key : available, group);
        }
    }

    private static String customAbilityId(JsonNode items, int index) {
        return uniqueImportedId(items, index, "custom", true);
    }

    private static String uniqueImportedId(JsonNode items, int index, String key,
            boolean reserveSlots) {
        String original = importedId(items, index, key);
        boolean used = reserveSlots && SLOTS.contains(original);
        for (int i = 0; i < index && !used; i++) {
            used = original.equals(importedId(items, i, key));
        }
        if (!used) {
            return original;
        }
        StringBuilder id = new StringBuilder(key + ":" + index + ":" + original);
        boolean collision;
        do {
            collision = false;
            for (int i = 0; i < items.size(); i++) {
                if (id.toString().equals(importedId(items, i, key))) {
                    id.append(":");
                    collision = true;
                    break;
                }
            }
        } while (collision);
        return id.toString();
    }

    private static String importedId(JsonNode items, int index, String key) {
        String id = text(items.get(index), "id", "");
        return id.isBlank() ? key + index : id;
    }

    private static String slotField(String slot, String field) {
        return slot.substring(0, slot.length() - 1) + field + slot.charAt(slot.length() - 1);
    }

    private static Boolean clanDisciplineOverride(JsonNode item) {
        String key = CLAN_DISCIPLINE_KEY;
        while (item.has(key)) {
            if (item.path(key).isBoolean()) {
                return item.path(key).booleanValue();
            }
            key += ":";
        }
        return item.path("clanDiscipline").isBoolean() ? item.path("clanDiscipline").booleanValue()
                : null;
    }

    private static void writeClanDisciplineOverride(ObjectNode item, Boolean value) {
        boolean direct = item.path("clanDiscipline").isBoolean();
        if (direct) {
            if (value == null) {
                item.remove("clanDiscipline");
            } else {
                item.put("clanDiscipline", value);
            }
        }
        String key = CLAN_DISCIPLINE_KEY;
        String available = null;
        while (item.has(key)) {
            if (item.path(key).isBoolean()) {
                item.remove(key);
                if (available == null) {
                    available = key;
                }
            }
            key += ":";
        }
        if (value != null && !direct) {
            item.put(available == null ? key : available, value);
        }
    }

    private static String slotSpecialty(JsonNode extension, String slot) {
        String key = SLOT_SPECIALTIES_KEY;
        while (extension.has(key)) {
            JsonNode value = extension.path(key).path(slot);
            if (value.isTextual()) {
                return value.textValue();
            }
            key += ":";
        }
        return "";
    }

    private static boolean alternateVirtue(String key, String value) {
        return "conscience".equals(key) && "conviction".equals(value)
                || "self_control".equals(key) && "instinct".equals(value);
    }

    private static Map<String, String> virtueKinds(JsonNode sheet, boolean nativeFile) {
        Map<String, String> result = new LinkedHashMap<>();
        String extensionKey = VIRTUE_KINDS_KEY;
        while (nativeFile && sheet.has(extensionKey)) {
            JsonNode extension = sheet.path(extensionKey);
            for (String key : List.of("conscience", "self_control")) {
                String value = extension.path(key).asText("");
                if (!result.containsKey(key) && alternateVirtue(key, value)) {
                    result.put(key, value);
                }
            }
            extensionKey += ":";
        }
        if (!nativeFile) {
            JsonNode extension = sheet.path("virtueKinds");
            for (String key : List.of("conscience", "self_control")) {
                String value = extension.path(key).asText("");
                if (alternateVirtue(key, value)) {
                    result.put(key, value);
                }
            }
        }
        return result;
    }

    private static Map<String, Integer> initialVirtues(JsonNode sheet, boolean nativeFile) {
        Map<String, Integer> result = new LinkedHashMap<>();
        String key = nativeFile ? INITIAL_VIRTUES_KEY : "initialVirtues";
        while (sheet.has(key)) {
            JsonNode values = sheet.path(key);
            for (String virtue : List.of("conscience", "self_control", "courage")) {
                JsonNode value = values.path(virtue);
                if (!result.containsKey(virtue) && value.isIntegralNumber()
                        && value.canConvertToInt() && value.intValue() >= 0
                        && value.intValue() <= 5) {
                    result.put(virtue, value.intValue());
                }
            }
            if (!nativeFile) {
                break;
            }
            key += ":";
        }
        return result;
    }

    private static void writeInitialVirtues(ObjectNode sheet, Map<String, Integer> virtues) {
        String key = INITIAL_VIRTUES_KEY;
        while (sheet.has(key)) {
            if (sheet.get(key) instanceof ObjectNode existing) {
                for (String virtue : List.of("conscience", "self_control", "courage")) {
                    JsonNode value = existing.path(virtue);
                    if (value.isIntegralNumber() && value.canConvertToInt()
                            && value.intValue() >= 0 && value.intValue() <= 5) {
                        existing.remove(virtue);
                    }
                }
            }
            key += ":";
        }
        for (var entry : virtues.entrySet()) {
            key = INITIAL_VIRTUES_KEY;
            while (sheet.has(key) && (!(sheet.get(key) instanceof ObjectNode existing)
                    || existing.has(entry.getKey()))) {
                key += ":";
            }
            ObjectNode target = sheet.path(key) instanceof ObjectNode existing ? existing
                    : sheet.putObject(key);
            target.put(entry.getKey(), entry.getValue());
        }
    }

    private static void removeFlatVirtueFields(ObjectNode root) {
        if (root.path("initialVirtues") instanceof ObjectNode initial) {
            boolean removed = false;
            for (String key : List.of("conscience", "self_control", "courage")) {
                JsonNode old = initial.path(key);
                if (old.isIntegralNumber() && old.canConvertToInt()
                        && old.intValue() >= 0 && old.intValue() <= 5) {
                    initial.remove(key);
                    removed = true;
                }
            }
            if (removed && initial.isEmpty()) {
                root.remove("initialVirtues");
            }
        }
        if (root.path("virtueKinds") instanceof ObjectNode kinds) {
            boolean removed = false;
            for (String key : List.of("conscience", "self_control")) {
                JsonNode old = kinds.path(key);
                if (old.isTextual()
                        && (key.equals(old.textValue()) || alternateVirtue(key, old.textValue()))) {
                    kinds.remove(key);
                    removed = true;
                }
            }
            if (removed && kinds.isEmpty()) {
                root.remove("virtueKinds");
            }
        }
    }

    private static void writeVirtueKinds(ObjectNode sheet, Map<String, String> kinds) {
        String extensionKey = VIRTUE_KINDS_KEY;
        while (sheet.has(extensionKey)) {
            if (sheet.get(extensionKey) instanceof ObjectNode extension) {
                for (String key : List.of("conscience", "self_control")) {
                    if (alternateVirtue(key, extension.path(key).asText(""))) {
                        extension.remove(key);
                    }
                }
            }
            extensionKey += ":";
        }
        for (var entry : kinds.entrySet()) {
            if (!alternateVirtue(entry.getKey(), entry.getValue())) {
                continue;
            }
            extensionKey = VIRTUE_KINDS_KEY;
            while (sheet.has(extensionKey) && (
                    !(sheet.get(extensionKey) instanceof ObjectNode extension)
                            || extension.has(entry.getKey()))) {
                extensionKey += ":";
            }
            ObjectNode extension = sheet.path(extensionKey) instanceof ObjectNode existing
                    ? existing : sheet.putObject(extensionKey);
            extension.put(entry.getKey(), entry.getValue());
        }
    }

    private static void clearSlotSpecialties(ObjectNode extension) {
        String key = SLOT_SPECIALTIES_KEY;
        while (extension.has(key)) {
            if (extension.get(key) instanceof ObjectNode specialties) {
                for (String slot : SLOTS) {
                    if (specialties.path(slot).isTextual()) {
                        specialties.remove(slot);
                    }
                }
            }
            key += ":";
        }
    }

    private static void writeSlotSpecialty(ObjectNode extension, String slot, String specialty) {
        if (specialty.isEmpty()) {
            return;
        }
        String key = SLOT_SPECIALTIES_KEY;
        while (extension.has(key) && (!(extension.get(key) instanceof ObjectNode object)
                || (object.has(slot) && !object.path(slot).isTextual()))) {
            key += ":";
        }
        ObjectNode specialties = extension.path(key) instanceof ObjectNode object
                ? object : extension.putObject(key);
        specialties.put(slot, specialty);
    }

    private static List<CostedTrait> costedList(JsonNode items, String key, boolean v20) {
        List<CostedTrait> list = new ArrayList<>();
        for (int i = 0; items.isArray() && i < items.size(); i++) {
            JsonNode item = items.get(i);
            String id = uniqueImportedId(items, i, key, false);
            if (item.isTextual()) {
                String label = item.asText();
                Matcher match = COST.matcher(label);
                if (match.find()) {
                    try {
                        list.add(new CostedTrait(id, label.substring(0, match.start()),
                                Integer.parseInt(match.group(1))));
                        continue;
                    } catch (NumberFormatException ignored) {
                        // Keep unrepresentable external values as their original text.
                    }
                }
                list.add(new CostedTrait(id, label, v20 ? CostedTraitCatalog.cost(key, label) : 0));
            } else if (isCostedTrait(item)) {
                String name = text(item, "name", "");
                int cost = item.has("cost") ? Math.max(0, item.path("cost").asInt())
                        : v20 ? CostedTraitCatalog.cost(key, name) : 0;
                list.add(new CostedTrait(id, name, cost, text(item, "detail", "")));
            }
        }
        return list;
    }

    private static boolean hasCostExtensions(JsonNode items) {
        for (JsonNode item : items) {
            if (!isCostedTrait(item) || item.isObject() && item.properties().stream()
                    .anyMatch(field -> !Set.of("id", "name", "cost").contains(field.getKey()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNamedTrait(JsonNode item) {
        return item.isObject()
                && (item.path("name").isTextual() || item.has("value"))
                && optionalText(item, "name") && optionalText(item, "specialty")
                && optionalInteger(item, "value", false);
    }

    private static boolean isCostedTrait(JsonNode item) {
        return item.isTextual() || item.isObject()
                && (item.path("name").isTextual() || item.has("cost"))
                && optionalText(item, "name") && optionalNonnegativeInteger(item, "cost");
    }

    private static boolean optionalText(JsonNode item, String key) {
        return !item.has(key) || item.path(key).isTextual();
    }

    private static boolean optionalNonnegativeInteger(JsonNode item, String key) {
        return optionalInteger(item, key, true);
    }

    private static boolean optionalInteger(JsonNode item, String key, boolean nonnegative) {
        if (!item.has(key)) {
            return true;
        }
        JsonNode value = item.path(key);
        if (value.isIntegralNumber() && value.canConvertToInt()) {
            return !nonnegative || value.intValue() >= 0;
        }
        if (value.isTextual()) {
            try {
                int parsed = Integer.parseInt(value.textValue().trim());
                return !nonnegative || parsed >= 0;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    private static void preserveOpaqueItems(JsonNode original, ArrayNode result,
            Predicate<JsonNode> isTrait, Set<String> retainedIds,
            String key, boolean reserveSlots) {
        if (!original.isArray()) {
            return;
        }
        int knownBefore = 0;
        int inserted = 0;
        for (int index = 0; index < original.size(); index++) {
            JsonNode item = original.get(index);
            if (isTrait.test(item)) {
                if (retainedIds.contains(uniqueImportedId(original, index, key, reserveSlots))) {
                    knownBefore++;
                }
            } else {
                result.insert(Math.min(knownBefore + inserted, result.size()), item.deepCopy());
                inserted++;
            }
        }
    }

    private static int generation(JsonNode profile) {
        Matcher match = GENERATION.matcher(profile.path("generation").asText());
        return match.find() ? Math.clamp(Integer.parseInt(match.group(1)), 4, 15) : 13;
    }

    private static boolean isRitualItem(JsonNode item) {
        return item.isObject()
                && (item.path("name").isTextual() || item.has("level"))
                && optionalText(item, "name")
                && (!item.has("level") || item.path("level").isTextual()
                || (item.path("level").isIntegralNumber() && item.path("level").canConvertToInt()));
    }

    private static List<RitualEntry> ritualList(JsonNode items) {
        List<RitualEntry> list = new ArrayList<>();
        for (int i = 0; items.isArray() && i < items.size(); i++) {
            JsonNode item = items.get(i);
            if (isRitualItem(item)) {
                JsonNode levelNode = item.path("level");
                String level = levelNode.isMissingNode() || levelNode.isNull()
                        ? "" : levelNode.asText();
                list.add(new RitualEntry(
                        uniqueImportedId(items, i, "rituals", false),
                        text(item, "name", ""),
                        level));
            }
        }
        return list;
    }

    private static void writeRituals(ObjectNode sheet, List<RitualEntry> entries) {
        JsonNode original = sheet.path("rituals");
        ArrayNode result = sheet.putArray("rituals");
        Map<String, ObjectNode> byId = new LinkedHashMap<>();
        for (int i = 0; i < original.size(); i++) {
            if (original.get(i) instanceof ObjectNode item && isRitualItem(item)) {
                byId.put(uniqueImportedId(original, i, "rituals", false), item);
            }
        }
        for (RitualEntry entry : entries) {
            ObjectNode item = byId.remove(entry.id());
            if (item == null) {
                item = MAPPER.createObjectNode();
            }
            item.put("name", entry.name()).put("level", entry.level());
            result.add(item);
        }
        preserveOpaqueItems(original, result, InteropCodec::isRitualItem,
                entries.stream().map(RitualEntry::id).collect(Collectors.toSet()),
                "rituals", false);
    }

    private static boolean isDetailsExtension(JsonNode node) {
        return node.isObject() && "details-v1".equals(text(node, "format", ""));
    }

    private static String latestDetailsExtensionKey(JsonNode sheet) {
        String key = DETAILS_EXT_KEY;
        String latest = null;
        while (sheet.has(key)) {
            if (isDetailsExtension(sheet.path(key))) {
                latest = key;
            }
            key += ":";
        }
        return latest;
    }

    private static String nextDetailsExtensionKey(JsonNode sheet) {
        String latest = latestDetailsExtensionKey(sheet);
        if (latest != null) {
            return latest;
        }
        String key = DETAILS_EXT_KEY;
        while (sheet.has(key)) {
            key += ":";
        }
        return key;
    }

    private static List<CombatEntry> readCombatEntries(JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        List<CombatEntry> out = new ArrayList<>();
        for (int i = 0; i < node.size(); i++) {
            JsonNode item = node.get(i);
            if (!item.isObject()) {
                continue;
            }
            out.add(new CombatEntry(
                    uniqueImportedId(node, i, "combat", false),
                    text(item, "name", ""),
                    text(item, "difficulty", ""),
                    text(item, "damage", ""),
                    text(item, "range", ""),
                    text(item, "rate", ""),
                    text(item, "clip", ""),
                    text(item, "size", "")));
        }
        return out;
    }

    private static CharacterDetails readDetails(JsonNode root, JsonNode sheet, JsonNode profile,
            boolean nativeFile) {
        JsonNode flat = nativeFile ? MAPPER.createObjectNode() : root.path("details");
        String extKey = nativeFile ? latestDetailsExtensionKey(sheet) : null;
        JsonNode ext = extKey != null ? sheet.path(extKey) : flat;
        String history = nativeFile ? text(sheet, "charHistory", "") : text(flat, "history", "");
        String goals = nativeFile ? text(sheet, "goals", "") : text(flat, "goals", "");
        String description = nativeFile ? text(sheet, "appearanceDescription", "")
                : text(flat, "appearanceDescription", "");
        String apparentAge = nativeFile
                ? (profile.hasNonNull("age") && (profile.path("age").isTextual()
                || profile.path("age").isIntegralNumber()) ? profile.path("age").asText() : "")
                : text(flat, "apparentAge", "");
        String sex = nativeFile ? text(profile, "sex", "") : text(flat, "sex", "");
        String allies = nativeFile ? text(sheet, "alliesAndContacts", "")
                : text(flat, "alliesAndContacts", "");
        String possessions = nativeFile ? text(sheet, "possessions", "")
                : text(flat, "possessions", "");
        JsonNode otherNode = nativeFile ? sheet.path("otherTraits") : flat.path("otherTraits");
        JsonNode ritualNode = nativeFile ? sheet.path("rituals") : flat.path("rituals");
        return new CharacterDetails(
                history,
                goals,
                description,
                text(ext, "dateOfBirth", ""),
                apparentAge,
                text(ext, "dateOfDeath", ""),
                sex,
                text(ext, "race", ""),
                text(ext, "hair", ""),
                text(ext, "eyes", ""),
                text(ext, "heightWeight", ""),
                text(ext, "build", ""),
                text(ext, "nationality", ""),
                allies,
                possessions,
                namedList(otherNode, "otherTraits"),
                ritualList(ritualNode),
                readCombatEntries(ext.path("combat"))
        );
    }

    private static void writeDetails(ObjectNode sheet, ObjectNode profile,
            CharacterDetails details) {
        sheet.put("charHistory", details.history());
        sheet.put("goals", details.goals());
        sheet.put("appearanceDescription", details.appearanceDescription());
        sheet.put("alliesAndContacts", details.alliesAndContacts());
        sheet.put("possessions", details.possessions());
        profile.put("age", details.apparentAge()).put("sex", details.sex());
        writeNamed(sheet, "otherTraits", details.otherTraits());
        writeRituals(sheet, details.rituals());
        String existingKey = latestDetailsExtensionKey(sheet);
        if (!details.hasExtensionFields() && existingKey == null) {
            return;
        }
        String key = existingKey != null ? existingKey : nextDetailsExtensionKey(sheet);
        if (!details.hasExtensionFields()) {
            sheet.remove(key);
            return;
        }
        ObjectNode ext = sheet.putObject(key);
        ext.put("format", "details-v1");
        for (String field : DETAILS_EXT_TEXT_FIELDS) {
            String value = details.textField(field);
            if (value != null && !value.isEmpty()) {
                ext.put(field, value);
            }
        }
        if (!details.combat().isEmpty()) {
            ArrayNode combatArray = ext.putArray("combat");
            for (CombatEntry entry : details.combat()) {
                combatArray.addObject()
                        .put("id", entry.id())
                        .put("name", entry.name())
                        .put("difficulty", entry.difficulty())
                        .put("damage", entry.damage())
                        .put("range", entry.range())
                        .put("rate", entry.rate())
                        .put("clip", entry.clip())
                        .put("size", entry.size());
            }
        }
    }

    private static void writeNamed(ObjectNode sheet, String key, List<NamedTrait> traits) {
        JsonNode original = sheet.path(key);
        ArrayNode result = sheet.putArray(key);
        Map<String, ObjectNode> byId = new LinkedHashMap<>();
        for (int i = 0; i < original.size(); i++) {
            if (original.get(i) instanceof ObjectNode item && isNamedTrait(item)) {
                byId.put(uniqueImportedId(original, i, key, false), item);
            }
        }
        for (NamedTrait trait : traits) {
            ObjectNode item = byId.remove(trait.id());
            if (item == null) {
                item = MAPPER.createObjectNode();
            }
            item.put("name", trait.name()).put("value", trait.value());
            if (!trait.specialty().isEmpty() || item.has("specialty")) {
                item.put("specialty", trait.specialty());
            }
            if ("disciplines".equals(key)) {
                writeClanDisciplineOverride(item, trait.clanDiscipline());
            }
            result.add(item);
        }
        preserveOpaqueItems(original, result, InteropCodec::isNamedTrait,
                traits.stream().map(NamedTrait::id).collect(Collectors.toSet()), key, false);
    }

    private static String costedDetailsKey(String kind) {
        return "merits".equals(kind) ? "_wodV20MeritDetails" : "_wodV20FlawDetails";
    }

    private static boolean isCostedDetails(JsonNode node) {
        return node.isObject() && "costed-details-v2".equals(text(node, "format", ""))
                && node.path("items").isArray() && node.path("items").valueStream()
                .allMatch(value -> value.isNull() || value.isObject()
                        && value.path("name").isTextual() && value.path("detail").isTextual()
                        && value.path("cost").isIntegralNumber() && value.path("cost")
                        .canConvertToInt()
                        && value.properties().stream().allMatch(field ->
                        Set.of("name", "cost", "detail").contains(field.getKey())));
    }

    private static void removeFlatCostedDetails(ObjectNode root, JsonNode original, String kind,
            boolean v20) {
        String key = costedDetailsKey(kind);
        while (root.has(key)) {
            if (isCostedDetails(root.path(key))
                    && costedDetailsMatchOriginal(root.path(key), original.path(kind), kind, v20)) {
                ObjectNode extension = (ObjectNode) root.path(key);
                extension.remove(List.of("format", "items"));
                if (extension.isEmpty()) {
                    root.remove(key);
                }
            }
            key += ":";
        }
    }

    private static List<CostedTrait> readCostedDetails(JsonNode sheet, String kind,
            List<CostedTrait> traits) {
        String key = costedDetailsKey(kind);
        List<CostedTrait> result = new ArrayList<>(traits);
        JsonNode items = sheet.path(kind);
        while (sheet.has(key)) {
            if (isCostedDetails(sheet.path(key))) {
                JsonNode details = sheet.path(key).path("items");
                Map<CostedIdentity, Long> currentCounts = traits.stream()
                        .collect(Collectors.groupingBy(
                                trait -> new CostedIdentity(trait.name(), trait.cost()),
                                Collectors.counting()));
                Map<CostedIdentity, Long> detailCounts = details.valueStream()
                        .filter(JsonNode::isObject)
                        .collect(Collectors.groupingBy(
                                entry -> new CostedIdentity(entry.path("name").textValue(),
                                        entry.path("cost").intValue()), Collectors.counting()));
                Map<CostedIdentity, JsonNode> reordered = new LinkedHashMap<>();
                if (currentCounts.equals(detailCounts)) {
                    details.valueStream().filter(JsonNode::isObject).forEach(entry -> {
                        var identity = new CostedIdentity(entry.path("name").textValue(),
                                entry.path("cost").intValue());
                        if (currentCounts.get(identity) == 1L) {
                            reordered.put(identity, entry);
                        }
                    });
                }
                int traitIndex = 0;
                for (int i = 0; items.isArray() && i < items.size(); i++) {
                    if (!isCostedTrait(items.get(i))) {
                        continue;
                    }
                    CostedTrait trait = result.get(traitIndex);
                    JsonNode entry = details.path(i);
                    if (!costedDetailsMatch(entry, trait)) {
                        entry = reordered.getOrDefault(
                                new CostedIdentity(trait.name(), trait.cost()), entry);
                    }
                    if (costedDetailsMatch(entry, trait)) {
                        result.set(traitIndex,
                                new CostedTrait(trait.id(), trait.name(), trait.cost(),
                                        entry.path("detail").textValue()));
                    } else {
                        result.set(traitIndex,
                                new CostedTrait(trait.id(), trait.name(), trait.cost(),
                                        traits.get(traitIndex).detail()));
                    }
                    traitIndex++;
                }
            }
            key += ":";
        }
        return result;
    }

    private static boolean costedDetailsMatch(JsonNode entry, CostedTrait trait) {
        return entry.isObject() && trait.name().equals(entry.path("name").asText())
                && trait.cost() == entry.path("cost").intValue();
    }

    private static boolean costedDetailsMatchOriginal(JsonNode extension, JsonNode original,
            String kind, boolean v20) {
        List<CostedTrait> traits = costedList(original, kind, v20);
        JsonNode details = extension.path("items");
        int traitIndex = 0;
        for (int i = 0; original.isArray() && i < original.size(); i++) {
            JsonNode entry = details.path(i);
            if (isCostedTrait(original.get(i))) {
                if (entry.isObject() && !costedDetailsMatch(entry, traits.get(traitIndex))) {
                    return false;
                }
                traitIndex++;
            } else if (entry.isObject()) {
                return false;
            }
        }
        for (int i = original.isArray() ? original.size() : 0; i < details.size(); i++) {
            if (details.path(i).isObject()) {
                return false;
            }
        }
        return true;
    }

    private static void writeCostedDetails(ObjectNode sheet, String kind, JsonNode original,
            ArrayNode items,
            List<CostedTrait> traits, boolean v20) {
        String key = costedDetailsKey(kind);
        String latestDetails = null;
        while (sheet.has(key)) {
            if (isCostedDetails(sheet.path(key))) {
                latestDetails = key;
            }
            key += ":";
        }
        if (latestDetails != null && costedDetailsMatchOriginal(sheet.path(latestDetails), original,
                kind, v20)) {
            key = latestDetails;
        }
        if (!sheet.has(key) && latestDetails == null && traits.stream()
                .allMatch(trait -> trait.detail().isEmpty())) {
            return;
        }
        ObjectNode extension = sheet.path(key) instanceof ObjectNode existing
                ? existing : sheet.putObject(key).put("format", "costed-details-v2");
        ArrayNode details = extension.putArray("items");
        int traitIndex = 0;
        for (JsonNode item : items) {
            if (!isCostedTrait(item)) {
                details.addNull();
            } else {
                CostedTrait trait = traits.get(traitIndex++);
                CostedTrait serialized = costedList(MAPPER.createArrayNode().add(item), kind,
                        v20).getFirst();
                details.addObject().put("name", serialized.name()).put("cost", serialized.cost())
                        .put("detail", trait.detail());
            }
        }
    }

    private static void writeCosts(ObjectNode sheet, String key, List<CostedTrait> traits,
            boolean v20) {
        JsonNode original = sheet.path(key);
        Map<String, JsonNode> originals = new LinkedHashMap<>();
        for (int i = 0; original.isArray() && i < original.size(); i++) {
            JsonNode item = original.get(i);
            if (isCostedTrait(item)) {
                String id = uniqueImportedId(original, i, key, false);
                originals.put(id, item);
            }
        }
        ArrayNode result = sheet.putArray(key);
        for (CostedTrait trait : traits) {
            JsonNode item = originals.remove(trait.id());
            if (item instanceof ObjectNode object) {
                ObjectNode updated = object.deepCopy().put("name", trait.name())
                        .put("cost", trait.cost());
                if (updated.path("detail").isTextual()) {
                    updated.put("detail", trait.detail());
                }
                result.add(updated);
            } else if (item != null && costedList(MAPPER.createArrayNode().add(item), key, v20)
                    .stream().anyMatch(parsed -> parsed.name().equals(trait.name())
                            && parsed.cost() == trait.cost())) {
                result.add(item);
            } else {
                boolean unambiguousZero = trait.cost() == 0
                        && costedList(MAPPER.createArrayNode().add(trait.name()), key, v20).stream()
                        .anyMatch(
                                parsed -> parsed.name().equals(trait.name()) && parsed.cost() == 0);
                result.add(unambiguousZero ? trait.name()
                        : trait.name() + " (" + trait.cost() + "pt)");
            }
        }
        preserveOpaqueItems(original, result, InteropCodec::isCostedTrait,
                traits.stream().map(CostedTrait::id).collect(Collectors.toSet()), key, false);
        writeCostedDetails(sheet, key, original, result, traits, v20);
    }

    private static void writeCustomAbilities(ObjectNode sheet, List<NamedTrait> traits) {
        ObjectNode extension = sheet.withObject("/abilitiesExtension");
        Map<String, ObjectNode> originals = new LinkedHashMap<>();
        JsonNode originalTraits = sheet.path("customAbilities");
        for (int i = 0; originalTraits.isArray() && i < originalTraits.size(); i++) {
            if (originalTraits.get(i) instanceof ObjectNode item && isNamedTrait(item)) {
                originals.put(customAbilityId(originalTraits, i), item.deepCopy());
            }
        }
        clearSlotSpecialties(extension);
        for (String slot : SLOTS) {
            extension.put(slotField(slot, "Name"), "").put(slotField(slot, "Value"), 0);
        }
        sheet.remove("customAbilities");
        for (NamedTrait trait : traits) {
            ObjectNode original = originals.get(trait.id());
            if (original != null) {
                original.put("name", trait.name()).put("value", trait.value());
                writeAbilityGroup(original, trait.abilityGroup());
                if (original.has("specialty") || !trait.specialty().isEmpty()) {
                    original.put("specialty", trait.specialty());
                }
                sheet.withArray("customAbilities").add(original);
            } else if (SLOTS.contains(trait.id())) {
                String slot = trait.id();
                extension.put(slotField(slot, "Name"), trait.name());
                extension.put(slotField(slot, "Value"), trait.value());
                writeSlotSpecialty(extension, slot, trait.specialty());
            } else {
                ObjectNode item = MAPPER.valueToTree(trait);
                item.remove("abilityGroup");
                writeAbilityGroup(item, trait.abilityGroup());
                sheet.withArray("customAbilities").add(item);
            }
        }
        if (originalTraits.isArray() && originalTraits.valueStream()
                .anyMatch(item -> !isNamedTrait(item))) {
            preserveOpaqueItems(originalTraits, sheet.withArray("customAbilities"),
                    InteropCodec::isNamedTrait,
                    traits.stream().map(NamedTrait::id).collect(Collectors.toSet()), "custom",
                    true);
        }
    }

    // Keep image-bearing branches after text without changing paths or array positions.
    private static boolean moveImagesLast(JsonNode node) {
        if (node instanceof ObjectNode object) {
            List<String> images = new ArrayList<>();
            for (Map.Entry<String, JsonNode> entry : object.properties()) {
                String key = entry.getKey();
                if (moveImagesLast(entry.getValue()) || "characterImage".equals(key)
                        || "charsheetBackImage_v2".equals(key)) {
                    images.add(key);
                }
            }
            for (String key : images) {
                object.set(key, object.remove(key));
            }
            return !images.isEmpty();
        }
        if (node.isArray()) {
            boolean hasImages = false;
            for (JsonNode item : node) {
                hasImages |= moveImagesLast(item);
            }
            return hasImages;
        }
        return node.isTextual() && node.asText().regionMatches(true, 0, "data:image/", 0, 11);
    }

    public CharacterDocument importJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("JSON_EMPTY");
        }
        JsonNode root;
        try {
            root = MAPPER.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(rawJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("JSON_INVALID", e);
        }
        if (!root.isObject()) {
            throw new IllegalArgumentException("JSON_ROOT_INVALID");
        }

        boolean nativeFile = root.has("Charsheet");
        JsonNode sheet = nativeFile ? root.path("Charsheet") : root;
        if (!sheet.isObject()) {
            throw new IllegalArgumentException("JSON_SHEET_INVALID");
        }
        validateContainers(sheet, nativeFile);
        JsonNode profile = nativeFile ? sheet.path("profile") : sheet;
        JsonNode state = nativeFile ? sheet.path("state") : sheet;
        String systemKey = nativeFile ? sheet.path("preset").asText()
                : text(root, "systemId", text(root, "system", "vtm_v20"));
        SystemManifest manifest = systems.find(systemKey)
                .or(() -> systems.findByVtmclKey(systemKey))
                .orElseGet(() -> systems.require("vtm-v20"));

        String newId = UUID.randomUUID().toString();
        CharacterDocument base = CharacterDocument.newForManifest(newId, text(profile, "name", ""),
                manifest);
        Map<String, Integer> attributes = new LinkedHashMap<>(base.attributes());
        mergeIntMap(sheet.path("attributes"), attributes);
        Map<String, String> attrSpecs = new LinkedHashMap<>();
        mergeStringMap(sheet.path("attributeSpecialties"), attrSpecs);
        Map<String, Integer> abilities = new LinkedHashMap<>(base.abilities());
        mergeIntMap(sheet.path("abilities"), abilities);
        if (abilities.containsKey("animalken")) {
            abilities.put("animal_ken", abilities.remove("animalken"));
        }
        Map<String, String> abilSpecs = new LinkedHashMap<>();
        mergeStringMap(sheet.path("abilitySpecialties"), abilSpecs);
        if (abilSpecs.containsKey("animalken")) {
            abilSpecs.put("animal_ken", abilSpecs.remove("animalken"));
        }
        Map<String, Integer> virtues = new LinkedHashMap<>(base.virtues());
        mergeIntMap(sheet.path("virtues"), virtues);

        MediaRef portrait = null;
        String image = text(sheet, nativeFile ? "characterImage" : "portrait", "");
        if (image.regionMatches(true, 0, "data:", 0, 5)) {
            try {
                portrait = mediaStore.storeDataUri(image)
                        .orElseThrow(
                                () -> new IllegalArgumentException("Invalid portrait data URI"));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("JSON_PORTRAIT_INVALID", e);
            }
        }
        JsonNode legacyPortrait = root.path("portrait");
        boolean hasLegacyPortrait = legacyPortrait.isObject()
                && !text(legacyPortrait, "assetId", "").isBlank()
                && !text(legacyPortrait, "sha256", "").isBlank();
        if (portrait == null && hasLegacyPortrait && mediaStore != null) {
            portrait = mediaStore.findReference(text(legacyPortrait, "assetId", ""),
                    text(legacyPortrait, "sha256", "")).orElse(null);
        }

        int wpPerm = state.path(nativeFile ? "willpowerRating" : "willpowerPermanent")
                .asInt(state.at("/willpower/permanent").asInt(virtues.get("courage")));
        int wpTemp = state.path(nativeFile ? "willpowerPool" : "willpowerTemporary")
                .asInt(state.at("/willpower/temporary").asInt(wpPerm));
        List<String> health = new ArrayList<>();
        JsonNode damage = sheet.path("health");
        for (int i = 0; i < LEVELS.size(); i++) {
            JsonNode level = damage.isObject() ? damage.path(LEVELS.get(i)) : damage.path(i);
            health.add(DAMAGE.get(damageLevel(level)));
        }
        JsonNode extra = damage.isObject() ? damage.path(extraBruisedKey(damage))
                : damage.path(LEVELS.size());
        if (!extra.isMissingNode()) {
            health.add(DAMAGE.get(damageLevel(extra)));
        }

        // Retain original spellings, uneditable sections and extensions across SQLite saves.
        ObjectNode extras = (ObjectNode) root;
        if (nativeFile) {
            if (portrait != null) {
                ((ObjectNode) sheet).remove("characterImage");
            }
            if (root.at("/Settings/charsheetBackImage_v2")
                    .equals(TEMPLATE.at("/Settings/charsheetBackImage_v2"))) {
                ((ObjectNode) root.get("Settings")).remove("charsheetBackImage_v2");
            }
        } else {
            extras = extras.deepCopy().without(KNOWN_KEYS);
            if (legacyPortrait.isObject()) {
                extras.set("portrait", legacyPortrait.deepCopy());
            }
            removeFlatVirtueFields(extras);
            removeFlatCostedDetails(extras, root, "merits", isV20System(systemKey));
            removeFlatCostedDetails(extras, root, "flaws", isV20System(systemKey));
            if (root.get("extraFields") instanceof ObjectNode fields) {
                extras = fields.deepCopy().setAll(extras);
            }
            if (portrait == null && !image.isEmpty()) {
                extras.withObject("/Charsheet").put("characterImage", image);
            }
            String normalizedSystem = systemKey.trim().toLowerCase(Locale.ROOT);
            if (!normalizedSystem.isEmpty()
                    && !Set.of("vtm-v20", "vtm_v20", "vampire_v20").contains(normalizedSystem)
                    && !extras.at("/Charsheet/preset").isTextual()) {
                extras.withObject("/Charsheet").put("preset",
                        FLAT_SYSTEM_PRESETS.getOrDefault(normalizedSystem, systemKey));
            }
            for (String key : List.of("attributes", "attributeSpecialties", "abilities",
                    "abilitySpecialties", "abilitiesExtension", "customAbilities", "disciplines",
                    "backgrounds",
                    "virtues", "merits", "flaws", "health")) {
                boolean costs = "merits".equals(key) || "flaws".equals(key);
                if (root.has(key) && (!costs || hasCostExtensions(root.path(key)))) {
                    extras.withObject("/Charsheet").set(key, root.get(key).deepCopy());
                }
            }
        }
        Map<String, Object> extraFields = MAPPER.convertValue(extras, MAPPER.getTypeFactory()
                .constructMapType(LinkedHashMap.class, String.class, Object.class));
        String expText = state.hasNonNull("experienceText") ? state.path("experienceText").asText()
                : state.hasNonNull("experience") ? state.path("experience").asText()
                        : state.path("experienceTotal").asText("0");
        int exp = CharacterDocument.numericExperience(expText);

        return new CharacterDocument(
                newId,
                manifest.id(),
                CharacterDocument.CURRENT_SCHEMA_VERSION,
                Objects.requireNonNullElse(validMode(root.path(modeKey(root))),
                        Objects.requireNonNullElse(validMode(root.path("mode")), "creation")),
                text(profile, "name", ""),
                text(profile, "player", ""),
                text(profile, "chronicle", ""),
                text(profile, "nature", ""),
                text(profile, "demeanor", ""),
                text(profile, "concept", ""),
                text(profile, "clan", ""),
                generation(profile),
                text(profile, "sire", ""),
                portrait,
                attributes,
                attrSpecs,
                abilities,
                abilSpecs,
                customAbilities(sheet),
                namedList(sheet.path("disciplines"), "disciplines"),
                namedList(sheet.path("backgrounds"), "backgrounds"),
                virtues,
                virtueKinds(sheet, nativeFile),
                initialVirtues(sheet, nativeFile),
                readCostedDetails(sheet, "merits",
                        costedList(sheet.path("merits"), "merits", isV20System(systemKey))),
                readCostedDetails(sheet, "flaws",
                        costedList(sheet.path("flaws"), "flaws", isV20System(systemKey))),
                text(state, "pathName", "Humanity"),
                text(state, nativeFile ? "bearingName" : "pathBearing", ""),
                Math.clamp(state.path("humanity")
                        .asInt((int) Math.clamp((long) virtues.getOrDefault("conscience", 1)
                                + virtues.getOrDefault("self_control", 1), 0L, 10L)), 0, 10),
                Math.clamp(wpPerm, 0, 10),
                Math.clamp(wpTemp, 0, 10),
                Math.max(0, state.path(nativeFile ? "bloodpool" : "bloodPool").asInt(10)),
                health,
                Math.max(0, exp),
                expText,
                text(sheet, "notes", ""),
                readDetails(root, sheet, profile, nativeFile),
                extraFields
        );
    }

    private String preset(CharacterDocument doc) {
        if (doc.extraFields() != null
                && doc.extraFields().get("Charsheet") instanceof Map<?, ?> sheet
                && sheet.get("preset") instanceof String original) {
            return original;
        }
        SystemManifest.InteropProfile profile = systems.require(doc.systemId()).interopProfile();
        return profile == null ? doc.systemId() : profile.vtmclSystemKey();
    }

    public String fileName(CharacterDocument doc) {
        String name = preset(doc) + "_" + doc.name();
        name = name.replaceAll("[/\\\\?<>:*|\"\\x00-\\x1f\\x80-\\x9f]", "");
        int end = Math.min(250, name.length());
        if (end > 0 && end < name.length() && Character.isHighSurrogate(name.charAt(end - 1))
                && Character.isLowSurrogate(name.charAt(end))) {
            end--;
        }
        return name.substring(0, end).stripTrailing() + ".json";
    }

    public String exportJson(CharacterDocument doc, boolean embedPortrait) {
        ObjectNode root = TEMPLATE.deepCopy();
        try {
            if (doc.extraFields() != null) {
                MAPPER.updateValue(root, doc.extraFields());
            }
            root.set("Version", TEMPLATE.get("Version"));
            String mode = Objects.requireNonNullElse(validMode(MAPPER.valueToTree(doc.mode())),
                    "creation");
            String modeKey = modeKey(root);
            if (!"creation".equals(mode) || root.has(modeKey)
                    || validMode(root.path("mode")) != null) {
                root.put(modeKey, mode);
            }
            ObjectNode sheet = root.withObject("/Charsheet");
            ObjectNode profile = sheet.withObject("/profile");
            ObjectNode state = sheet.withObject("/state");
            boolean imported = doc.extraFields() != null
                    && doc.extraFields().containsKey("Charsheet");
            Object originalSheet = imported ? doc.extraFields().get("Charsheet") : null;
            JsonNode originalSheetNode = MAPPER.valueToTree(originalSheet);
            Object originalProfile =
                    originalSheet instanceof Map<?, ?> map ? map.get("profile") : null;
            Object originalState = originalSheet instanceof Map<?, ?> map ? map.get("state") : null;
            boolean hasOriginalGeneration =
                    originalProfile instanceof Map<?, ?> map && map.get("generation") != null;
            boolean hasOriginalBloodRate =
                    originalState instanceof Map<?, ?> map && map.get("bloodPerTurn") != null;
            sheet.put("preset", preset(doc));
            profile.put("name", doc.name()).put("player", doc.player());
            profile.put("chronicle", doc.chronicle()).put("nature", doc.nature());
            profile.put("demeanor", doc.demeanor()).put("concept", doc.concept());
            profile.put("clan", doc.clan()).put("sire", doc.sire());
            boolean generationChanged = !imported || generation(profile) != doc.generation();
            if (generationChanged || !hasOriginalGeneration) {
                profile.put("generation", doc.generation() + "th");
            }
            if (generationChanged || !hasOriginalBloodRate) {
                state.put("bloodPerTurn",
                        Integer.toString(VampireV20Rules.bloodPerTurn(doc.generation())));
            }
            doc.attributes().forEach(sheet.withObject("/attributes")::put);
            ObjectNode abilities = sheet.withObject("/abilities");
            doc.abilities().forEach((key, value) ->
                    abilities.put("animal_ken".equals(key) ? "animalken" : key, value));
            JsonNode originalAnimalKen = originalSheetNode.path("abilities").path("animalken");
            if (abilities.has("animal_ken") && doc.abilities().containsKey("animal_ken")
                    && (originalAnimalKen.isMissingNode() || originalAnimalKen.isNull()
                    || originalAnimalKen.asInt() != doc.abilities().get("animal_ken"))) {
                abilities.put("animal_ken", doc.abilities().get("animal_ken"));
            }
            doc.virtues().forEach(sheet.withObject("/virtues")::put);
            writeVirtueKinds(sheet, doc.virtueKinds());
            writeInitialVirtues(sheet, doc.initialVirtues());
            if (!doc.attributeSpecialties().isEmpty()) {
                ObjectNode specialties =
                        sheet.path("attributeSpecialties") instanceof ObjectNode existing
                                ? existing : sheet.putObject("attributeSpecialties");
                doc.attributeSpecialties().forEach(specialties::put);
            }
            if (!doc.abilitySpecialties().isEmpty()) {
                ObjectNode specialties =
                        sheet.path("abilitySpecialties") instanceof ObjectNode existing
                                ? existing : sheet.putObject("abilitySpecialties");
                doc.abilitySpecialties().forEach(specialties::put);
                JsonNode originalSpecialty = originalSheetNode.path("abilitySpecialties")
                        .path("animalken");
                JsonNode originalAlternateSpecialty = originalSheetNode.path("abilitySpecialties")
                        .path("animal_ken");
                if (originalSpecialty.isTextual() && originalAlternateSpecialty.isTextual()
                        && originalSpecialty.asText()
                        .equals(doc.abilitySpecialties().get("animal_ken"))) {
                    specialties.set("animal_ken", originalAlternateSpecialty.deepCopy());
                } else if (specialties.path("animalken").isTextual()
                        && doc.abilitySpecialties().containsKey("animal_ken")
                        && (!originalSpecialty.isTextual()
                        || !originalSpecialty.asText()
                        .equals(doc.abilitySpecialties().get("animal_ken")))) {
                    specialties.put("animalken", doc.abilitySpecialties().get("animal_ken"));
                }
            }
            writeCustomAbilities(sheet, doc.customAbilities());
            writeNamed(sheet, "disciplines", doc.disciplines());
            writeNamed(sheet, "backgrounds", doc.backgrounds());
            writeDetails(sheet, profile, doc.details());
            writeCosts(sheet, "merits", doc.merits(), isV20System(preset(doc)));
            writeCosts(sheet, "flaws", doc.flaws(), isV20System(preset(doc)));
            sheet.put("notes", doc.notes());
            state.put("pathName", doc.pathName()).put("bearingName", doc.pathBearing());
            state.put("humanity", doc.humanity()).put("bloodpool", doc.bloodPool());
            state.put("willpowerRating", doc.willpowerPermanent());
            state.put("willpowerPool", doc.willpowerTemporary());
            state.put("experience", doc.experienceText());
            if (state.has("experienceText")) {
                state.put("experienceText", doc.experienceText());
            }
            ObjectNode health = sheet.path("health") instanceof ObjectNode existingHealth
                    ? existingHealth : sheet.putObject("health");
            for (int i = 0; i < LEVELS.size(); i++) {
                health.put(LEVELS.get(i), Math.max(0, DAMAGE.indexOf(doc.health().get(i))));
            }
            if (doc.health().size() > CharacterDocument.EXTRA_BRUISED_INDEX) {
                String key = extraBruisedKey(health);
                health.put(key, Math.max(0, DAMAGE.indexOf(
                        doc.health().get(CharacterDocument.EXTRA_BRUISED_INDEX))));
            }

            String image = text(sheet, "characterImage", "");
            if (embedPortrait && doc.portrait() == null && image.isEmpty()
                    && doc.hasLegacyPortraitReference()) {
                throw new IllegalArgumentException("PORTRAIT_MISSING");
            }
            if (doc.portrait() != null && embedPortrait) {
                image = mediaStore.toDataUri(doc.portrait().assetId())
                        .orElseThrow(() -> new IllegalArgumentException("PORTRAIT_MISSING"));
            }
            sheet.put("characterImage", embedPortrait ? image : "");
            moveImagesLast(root);
            return WRITER.writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize character JSON", e);
        }
    }

    private record CostedIdentity(String name, int cost) {

    }
}
