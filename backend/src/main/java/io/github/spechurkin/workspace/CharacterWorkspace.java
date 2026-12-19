package io.github.spechurkin.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.AssistantReport;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.systems.calculators.VampireV20Rules;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates character lifecycle, patch application, rule evaluation, and persistence.
 */
public final class CharacterWorkspace {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record CharacterState(CharacterDocument character, AssistantReport report, int revision, String updatedAt) {}

    private final StorageEngine storage;
    private final SystemRegistry systems;

    public CharacterWorkspace(StorageEngine storage, SystemRegistry systems) {
        this.storage = storage;
        this.systems = systems;
    }

    public CharacterState create(String systemId, String initialName) {
        SystemManifest manifest = systems.require(systemId);
        String id = UUID.randomUUID().toString();
        CharacterDocument doc = CharacterDocument.newVampireV20(id, initialName);
        return save(doc, manifest);
    }

    public CharacterState save(CharacterDocument doc) {
        SystemManifest manifest = systems.require(doc.systemId());
        return save(doc, manifest);
    }

    public CharacterState save(CharacterDocument doc, SystemManifest manifest) {
        try {
            String json = MAPPER.writeValueAsString(doc);
            String portraitId = doc.portrait() != null ? doc.portrait().assetId() : null;
            StorageEngine.StoredCharacter stored = storage.upsertCharacter(
                doc.id(),
                doc.systemId(),
                doc.name(),
                doc.player(),
                doc.chronicle(),
                portraitId,
                json,
                doc.schemaVersion(),
                "DIRTY"
            );
            AssistantReport report = VampireV20Rules.evaluate(doc, manifest);
            return new CharacterState(doc, report, stored.revision(), stored.updatedAt());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize character " + doc.id(), e);
        }
    }

    public Optional<CharacterState> load(String characterId) {
        return storage.findCharacter(characterId).map(stored -> {
            CharacterDocument doc = readDocument(stored.payloadJson());
            SystemManifest manifest = systems.require(doc.systemId());
            AssistantReport report = VampireV20Rules.evaluate(doc, manifest);
            return new CharacterState(doc, report, stored.revision(), stored.updatedAt());
        });
    }

    public CharacterState applyPatches(String characterId, List<TraitPatch> patches) {
        StorageEngine.StoredCharacter stored = storage.findCharacter(characterId)
            .orElseThrow(() -> new IllegalArgumentException("Character not found: " + characterId));
        CharacterDocument current = readDocument(stored.payloadJson());
        SystemManifest manifest = systems.require(current.systemId());

        MutableDoc m = MutableDoc.from(current);
        if (patches != null) {
            for (TraitPatch patch : patches) {
                applyPatch(m, patch, manifest);
            }
        }
        return save(m.toDocument(), manifest);
    }

    public CharacterState setPortrait(String characterId, MediaRef portrait) {
        StorageEngine.StoredCharacter stored = storage.findCharacter(characterId)
            .orElseThrow(() -> new IllegalArgumentException("Character not found: " + characterId));
        CharacterDocument updated = readDocument(stored.payloadJson()).withPortrait(portrait);
        return save(updated);
    }

    public boolean delete(String characterId) {
        return storage.softDeleteCharacter(characterId);
    }

    public List<StorageEngine.CharacterSummaryRow> listSummaries() {
        return storage.listCharacters();
    }

    private CharacterDocument readDocument(String json) {
        try {
            return MAPPER.readValue(json, CharacterDocument.class);
        } catch (IOException e) {
            throw new IllegalStateException("Corrupted character payload JSON", e);
        }
    }

    private void applyPatch(MutableDoc d, TraitPatch p, SystemManifest manifest) {
        if (p == null || p.kind() == null) {
            return;
        }
        switch (p.kind()) {
            case "meta" -> applyMeta(d, p.key(), p.stringValue(), p.intValue());
            case "mode" -> {
                String mode = "experience".equals(p.stringValue()) ? "experience" : "creation";
                d.mode = mode;
            }
            case "attribute" -> {
                if (p.key() != null && p.intValue() != null) {
                    int max = VampireV20Rules.traitMaxForGeneration(d.generation);
                    d.attributes.put(p.key(), Math.clamp(p.intValue(), 1, Math.max(5, max)));
                }
            }
            case "attributeSpecialty" -> {
                if (p.key() != null) {
                    d.attributeSpecialties.put(p.key(), nullToEmpty(p.stringValue()));
                }
            }
            case "ability" -> {
                if (p.key() != null && p.intValue() != null) {
                    int max = VampireV20Rules.traitMaxForGeneration(d.generation);
                    d.abilities.put(p.key(), Math.clamp(p.intValue(), 0, Math.max(5, max)));
                }
            }
            case "abilitySpecialty" -> {
                if (p.key() != null) {
                    d.abilitySpecialties.put(p.key(), nullToEmpty(p.stringValue()));
                }
            }
            case "virtue" -> {
                if (p.key() != null && p.intValue() != null) {
                    d.virtues.put(p.key(), Math.clamp(p.intValue(), 1, 5));
                }
            }
            case "customAbilities" -> d.customAbilities = sanitizeNamedList(p.namedList(), 0, 5);
            case "disciplines" -> {
                int max = VampireV20Rules.traitMaxForGeneration(d.generation);
                d.disciplines = sanitizeNamedList(p.namedList(), 0, Math.max(5, max));
            }
            case "backgrounds" -> d.backgrounds = sanitizeNamedList(p.namedList(), 0, 5);
            case "merits" -> d.merits = sanitizeCostedList(p.costedList());
            case "flaws" -> d.flaws = sanitizeCostedList(p.costedList());
            case "humanity" -> {
                if (p.intValue() != null) d.humanity = Math.clamp(p.intValue(), 0, 10);
            }
            case "pathName" -> d.pathName = nullToEmpty(p.stringValue());
            case "pathBearing" -> d.pathBearing = nullToEmpty(p.stringValue());
            case "willpowerPermanent" -> {
                if (p.intValue() != null) {
                    d.willpowerPermanent = Math.clamp(p.intValue(), 0, 10);
                    d.willpowerTemporary = Math.min(d.willpowerTemporary, d.willpowerPermanent);
                }
            }
            case "willpowerTemporary" -> {
                if (p.intValue() != null) {
                    d.willpowerTemporary = Math.clamp(p.intValue(), 0, 10);
                }
            }
            case "bloodPool" -> {
                if (p.intValue() != null) {
                    int max = VampireV20Rules.bloodPoolMax(d.generation);
                    d.bloodPool = Math.clamp(p.intValue(), 0, max);
                }
            }
            case "health" -> {
                if (p.stringList() != null) {
                    List<String> normalized = new ArrayList<>();
                    for (int i = 0; i < CharacterDocument.HEALTH_LEVELS; i++) {
                        String raw = i < p.stringList().size() ? p.stringList().get(i) : "none";
                        normalized.add(switch (raw == null ? "none" : raw) {
                            case "bashing", "lethal", "aggravated" -> raw;
                            default -> "none";
                        });
                    }
                    d.health = normalized;
                }
            }
            case "experienceTotal" -> {
                if (p.intValue() != null) d.experienceTotal = Math.max(0, p.intValue());
            }
            case "notes" -> d.notes = nullToEmpty(p.stringValue());
            default -> {
                // Ignore unknown patch kinds safely.
            }
        }
        // Keep blood pool within generation cap when generation changes.
        int maxBlood = VampireV20Rules.bloodPoolMax(d.generation);
        if (d.bloodPool > maxBlood) {
            d.bloodPool = maxBlood;
        }
    }

    private void applyMeta(MutableDoc d, String key, String strVal, Integer intVal) {
        if (key == null) return;
        switch (key) {
            case "name" -> d.name = nullToEmpty(strVal);
            case "player" -> d.player = nullToEmpty(strVal);
            case "chronicle" -> d.chronicle = nullToEmpty(strVal);
            case "nature" -> d.nature = nullToEmpty(strVal);
            case "demeanor" -> d.demeanor = nullToEmpty(strVal);
            case "concept" -> d.concept = nullToEmpty(strVal);
            case "clan" -> d.clan = nullToEmpty(strVal);
            case "sire" -> d.sire = nullToEmpty(strVal);
            case "generation" -> {
                if (intVal != null) {
                    d.generation = Math.clamp(intVal, 4, 15);
                }
            }
            default -> {
            }
        }
    }

    private static List<CharacterDocument.NamedTrait> sanitizeNamedList(
        List<CharacterDocument.NamedTrait> input,
        int min,
        int max
    ) {
        if (input == null) {
            return new ArrayList<>();
        }
        List<CharacterDocument.NamedTrait> out = new ArrayList<>();
        for (CharacterDocument.NamedTrait item : input) {
            if (item == null) continue;
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString() : item.id();
            out.add(new CharacterDocument.NamedTrait(
                id,
                nullToEmpty(item.name()),
                Math.clamp(item.value(), min, max),
                nullToEmpty(item.specialty())
            ));
        }
        return out;
    }

    private static List<CharacterDocument.CostedTrait> sanitizeCostedList(List<CharacterDocument.CostedTrait> input) {
        if (input == null) {
            return new ArrayList<>();
        }
        List<CharacterDocument.CostedTrait> out = new ArrayList<>();
        for (CharacterDocument.CostedTrait item : input) {
            if (item == null) continue;
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString() : item.id();
            out.add(new CharacterDocument.CostedTrait(
                id,
                nullToEmpty(item.name()),
                Math.clamp(item.cost(), 0, 15)
            ));
        }
        return out;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static final class MutableDoc {
        String id;
        String systemId;
        int schemaVersion;
        String mode;
        String name;
        String player;
        String chronicle;
        String nature;
        String demeanor;
        String concept;
        String clan;
        int generation;
        String sire;
        MediaRef portrait;
        Map<String, Integer> attributes;
        Map<String, String> attributeSpecialties;
        Map<String, Integer> abilities;
        Map<String, String> abilitySpecialties;
        List<CharacterDocument.NamedTrait> customAbilities;
        List<CharacterDocument.NamedTrait> disciplines;
        List<CharacterDocument.NamedTrait> backgrounds;
        Map<String, Integer> virtues;
        List<CharacterDocument.CostedTrait> merits;
        List<CharacterDocument.CostedTrait> flaws;
        String pathName;
        String pathBearing;
        int humanity;
        int willpowerPermanent;
        int willpowerTemporary;
        int bloodPool;
        List<String> health;
        int experienceTotal;
        String notes;
        Map<String, Object> extraFields;

        static MutableDoc from(CharacterDocument c) {
            MutableDoc m = new MutableDoc();
            m.id = c.id();
            m.systemId = c.systemId();
            m.schemaVersion = c.schemaVersion();
            m.mode = c.mode() == null ? "creation" : c.mode();
            m.name = nullToEmpty(c.name());
            m.player = nullToEmpty(c.player());
            m.chronicle = nullToEmpty(c.chronicle());
            m.nature = nullToEmpty(c.nature());
            m.demeanor = nullToEmpty(c.demeanor());
            m.concept = nullToEmpty(c.concept());
            m.clan = nullToEmpty(c.clan());
            m.generation = c.generation();
            m.sire = nullToEmpty(c.sire());
            m.portrait = c.portrait();
            m.attributes = new LinkedHashMap<>(c.attributes() == null ? Map.of() : c.attributes());
            m.attributeSpecialties = new LinkedHashMap<>(c.attributeSpecialties() == null ? Map.of() : c.attributeSpecialties());
            m.abilities = new LinkedHashMap<>(c.abilities() == null ? Map.of() : c.abilities());
            m.abilitySpecialties = new LinkedHashMap<>(c.abilitySpecialties() == null ? Map.of() : c.abilitySpecialties());
            m.customAbilities = new ArrayList<>(c.customAbilities() == null ? List.of() : c.customAbilities());
            m.disciplines = new ArrayList<>(c.disciplines() == null ? List.of() : c.disciplines());
            m.backgrounds = new ArrayList<>(c.backgrounds() == null ? List.of() : c.backgrounds());
            m.virtues = new LinkedHashMap<>(c.virtues() == null ? Map.of() : c.virtues());
            m.merits = new ArrayList<>(c.merits() == null ? List.of() : c.merits());
            m.flaws = new ArrayList<>(c.flaws() == null ? List.of() : c.flaws());
            m.pathName = nullToEmpty(c.pathName());
            m.pathBearing = nullToEmpty(c.pathBearing());
            m.humanity = c.humanity();
            m.willpowerPermanent = c.willpowerPermanent();
            m.willpowerTemporary = c.willpowerTemporary();
            m.bloodPool = c.bloodPool();
            m.health = new ArrayList<>(c.health() == null ? List.of() : c.health());
            m.experienceTotal = c.experienceTotal();
            m.notes = nullToEmpty(c.notes());
            m.extraFields = new LinkedHashMap<>(c.extraFields() == null ? Map.of() : c.extraFields());
            return m;
        }

        CharacterDocument toDocument() {
            return new CharacterDocument(
                id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor,
                concept, clan, generation, sire, portrait, attributes, attributeSpecialties,
                abilities, abilitySpecialties, customAbilities, disciplines, backgrounds,
                virtues, merits, flaws, pathName, pathBearing, humanity, willpowerPermanent,
                willpowerTemporary, bloodPool, health, experienceTotal, notes, extraFields
            );
        }
    }
}
