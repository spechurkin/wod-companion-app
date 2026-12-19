package io.github.spechurkin.interop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.workspace.CharacterDocument;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lossless JSON import/export codec compatible with vtmcl-style character sheets.
 * Unknown top-level keys are preserved inside CharacterDocument.extraFields.
 */
public final class InteropCodec {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> KNOWN_KEYS = Set.of(
        "id", "system", "systemId", "schemaVersion", "mode",
        "name", "player", "chronicle", "nature", "demeanor", "concept",
        "clan", "generation", "sire", "portrait",
        "attributes", "attributeSpecialties", "abilities", "abilitySpecialties",
        "customAbilities", "disciplines", "backgrounds", "virtues",
        "merits", "flaws", "pathName", "pathBearing",
        "humanity", "willpowerPermanent", "willpowerTemporary", "willpower",
        "bloodPool", "health", "experienceTotal", "experience", "notes",
        "extraFields"
    );

    private final SystemRegistry systems;
    private final MediaStore mediaStore;

    public InteropCodec(SystemRegistry systems, MediaStore mediaStore) {
        this.systems = systems;
        this.mediaStore = mediaStore;
    }

    public CharacterDocument importJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("Empty character JSON");
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(rawJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid JSON format", e);
        }
        if (!root.isObject()) {
            throw new IllegalArgumentException("Character JSON root must be an object");
        }

        String systemKey = text(root, "systemId", text(root, "system", "vtm_v20"));
        SystemManifest manifest = systems.find(systemKey)
            .or(() -> systems.findByVtmclKey(systemKey))
            .orElseGet(() -> systems.require("vtm-v20"));

        String newId = UUID.randomUUID().toString();
        CharacterDocument base = CharacterDocument.newVampireV20(newId, text(root, "name", ""));

        Map<String, Integer> attributes = new LinkedHashMap<>(base.attributes());
        mergeIntMap(root.path("attributes"), attributes);

        Map<String, String> attrSpecs = new LinkedHashMap<>();
        mergeStringMap(root.path("attributeSpecialties"), attrSpecs);

        Map<String, Integer> abilities = new LinkedHashMap<>(base.abilities());
        mergeIntMap(root.path("abilities"), abilities);

        Map<String, String> abilSpecs = new LinkedHashMap<>();
        mergeStringMap(root.path("abilitySpecialties"), abilSpecs);

        Map<String, Integer> virtues = new LinkedHashMap<>(base.virtues());
        mergeIntMap(root.path("virtues"), virtues);

        List<CharacterDocument.NamedTrait> customAbilities = readNamedList(root.path("customAbilities"));
        List<CharacterDocument.NamedTrait> disciplines = readNamedList(root.path("disciplines"));
        List<CharacterDocument.NamedTrait> backgrounds = readNamedList(root.path("backgrounds"));
        List<CharacterDocument.CostedTrait> merits = readCostedList(root.path("merits"));
        List<CharacterDocument.CostedTrait> flaws = readCostedList(root.path("flaws"));

        MediaRef portrait = null;
        JsonNode portraitNode = root.path("portrait");
        if (portraitNode.isTextual() && portraitNode.asText().startsWith("data:")) {
            portrait = mediaStore.storeDataUri(portraitNode.asText()).orElse(null);
        }

        int wpPerm = root.has("willpowerPermanent")
            ? root.path("willpowerPermanent").asInt(1)
            : (root.path("willpower").isObject()
                ? root.path("willpower").path("permanent").asInt(1)
                : Math.max(1, virtues.getOrDefault("courage", 1)));
        int wpTemp = root.has("willpowerTemporary")
            ? root.path("willpowerTemporary").asInt(wpPerm)
            : (root.path("willpower").isObject()
                ? root.path("willpower").path("temporary").asInt(wpPerm)
                : wpPerm);

        List<String> health = new ArrayList<>();
        JsonNode healthNode = root.path("health");
        if (healthNode.isArray()) {
            for (int i = 0; i < CharacterDocument.HEALTH_LEVELS; i++) {
                String state = i < healthNode.size() ? healthNode.get(i).asText("none") : "none";
                health.add(switch (state) {
                    case "bashing", "lethal", "aggravated" -> state;
                    default -> "none";
                });
            }
        } else {
            health.addAll(base.health());
        }

        Map<String, Object> extraFields = new LinkedHashMap<>();
        if (root.path("extraFields").isObject()) {
            Map<String, Object> existingExtras = MAPPER.convertValue(
                root.path("extraFields"),
                MAPPER.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Object.class)
            );
            extraFields.putAll(existingExtras);
        }
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (!KNOWN_KEYS.contains(entry.getKey())) {
                Object val = MAPPER.convertValue(entry.getValue(), Object.class);
                extraFields.put(entry.getKey(), val);
            }
        }

        int gen = Math.clamp(root.path("generation").asInt(13), 4, 15);
        int exp = root.has("experienceTotal")
            ? root.path("experienceTotal").asInt(0)
            : root.path("experience").asInt(0);

        return new CharacterDocument(
            newId,
            manifest.id(),
            CharacterDocument.CURRENT_SCHEMA_VERSION,
            "experience".equals(text(root, "mode", "creation")) ? "experience" : "creation",
            text(root, "name", ""),
            text(root, "player", ""),
            text(root, "chronicle", ""),
            text(root, "nature", ""),
            text(root, "demeanor", ""),
            text(root, "concept", ""),
            text(root, "clan", ""),
            gen,
            text(root, "sire", ""),
            portrait,
            attributes,
            attrSpecs,
            abilities,
            abilSpecs,
            customAbilities,
            disciplines,
            backgrounds,
            virtues,
            merits,
            flaws,
            text(root, "pathName", "Humanity"),
            text(root, "pathBearing", ""),
            Math.clamp(root.path("humanity").asInt(virtues.getOrDefault("conscience", 1) + virtues.getOrDefault("self_control", 1)), 0, 10),
            Math.clamp(wpPerm, 0, 10),
            Math.clamp(wpTemp, 0, 10),
            Math.max(0, root.path("bloodPool").asInt(10)),
            health,
            Math.max(0, exp),
            text(root, "notes", ""),
            extraFields
        );
    }

    public String exportJson(CharacterDocument doc, boolean embedPortrait) {
        SystemManifest manifest = systems.require(doc.systemId());
        ObjectNode root = MAPPER.createObjectNode();

        String systemKey = manifest.interopProfile() != null && manifest.interopProfile().vtmclSystemKey() != null
            ? manifest.interopProfile().vtmclSystemKey()
            : doc.systemId();

        root.put("system", systemKey);
        root.put("systemId", doc.systemId());
        root.put("schemaVersion", doc.schemaVersion());
        root.put("mode", doc.mode() == null ? "creation" : doc.mode());
        root.put("name", doc.name());
        root.put("player", doc.player());
        root.put("chronicle", doc.chronicle());
        root.put("nature", doc.nature());
        root.put("demeanor", doc.demeanor());
        root.put("concept", doc.concept());
        root.put("clan", doc.clan());
        root.put("generation", doc.generation());
        root.put("sire", doc.sire());

        if (embedPortrait && doc.portrait() != null) {
            mediaStore.toDataUri(doc.portrait().assetId()).ifPresent(uri -> root.put("portrait", uri));
        }

        root.set("attributes", MAPPER.valueToTree(doc.attributes()));
        root.set("attributeSpecialties", MAPPER.valueToTree(doc.attributeSpecialties()));
        root.set("abilities", MAPPER.valueToTree(doc.abilities()));
        root.set("abilitySpecialties", MAPPER.valueToTree(doc.abilitySpecialties()));
        root.set("customAbilities", MAPPER.valueToTree(doc.customAbilities()));
        root.set("disciplines", MAPPER.valueToTree(doc.disciplines()));
        root.set("backgrounds", MAPPER.valueToTree(doc.backgrounds()));
        root.set("virtues", MAPPER.valueToTree(doc.virtues()));
        root.set("merits", MAPPER.valueToTree(doc.merits()));
        root.set("flaws", MAPPER.valueToTree(doc.flaws()));
        root.put("pathName", doc.pathName());
        root.put("pathBearing", doc.pathBearing());
        root.put("humanity", doc.humanity());
        root.put("willpowerPermanent", doc.willpowerPermanent());
        root.put("willpowerTemporary", doc.willpowerTemporary());
        root.put("bloodPool", doc.bloodPool());
        root.set("health", MAPPER.valueToTree(doc.health()));
        root.put("experienceTotal", doc.experienceTotal());
        root.put("notes", doc.notes());

        // Re-emit unknown fields preserved from import verbatim at root level.
        if (doc.extraFields() != null) {
            doc.extraFields().forEach((k, v) -> {
                if (!KNOWN_KEYS.contains(k)) {
                    root.set(k, MAPPER.valueToTree(v));
                }
            });
        }

        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize character JSON", e);
        }
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode v = node.path(field);
        return v.isTextual() ? v.asText() : fallback;
    }

    private static void mergeIntMap(JsonNode node, Map<String, Integer> target) {
        if (!node.isObject()) return;
        node.fields().forEachRemaining(e -> {
            if (e.getValue().isNumber()) {
                target.put(e.getKey(), e.getValue().asInt());
            }
        });
    }

    private static void mergeStringMap(JsonNode node, Map<String, String> target) {
        if (!node.isObject()) return;
        node.fields().forEachRemaining(e -> {
            if (e.getValue().isTextual()) {
                target.put(e.getKey(), e.getValue().asText());
            }
        });
    }

    private static List<CharacterDocument.NamedTrait> readNamedList(JsonNode node) {
        List<CharacterDocument.NamedTrait> list = new ArrayList<>();
        if (!node.isArray()) return list;
        ArrayNode arr = (ArrayNode) node;
        for (JsonNode item : arr) {
            if (!item.isObject()) continue;
            String id = text(item, "id", UUID.randomUUID().toString());
            list.add(new CharacterDocument.NamedTrait(
                id,
                text(item, "name", ""),
                Math.max(0, item.path("value").asInt(0)),
                text(item, "specialty", "")
            ));
        }
        return list;
    }

    private static List<CharacterDocument.CostedTrait> readCostedList(JsonNode node) {
        List<CharacterDocument.CostedTrait> list = new ArrayList<>();
        if (!node.isArray()) return list;
        ArrayNode arr = (ArrayNode) node;
        for (JsonNode item : arr) {
            if (!item.isObject()) continue;
            String id = text(item, "id", UUID.randomUUID().toString());
            list.add(new CharacterDocument.CostedTrait(
                id,
                text(item, "name", ""),
                Math.max(0, item.path("cost").asInt(0))
            ));
        }
        return list;
    }
}
