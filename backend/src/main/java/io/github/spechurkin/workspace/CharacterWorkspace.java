package io.github.spechurkin.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.media.MediaRef;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.AssistantReport;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.systems.calculators.VampireV20Rules;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Coordinates character lifecycle, patch application, rule evaluation, and persistence.
 */
public final class CharacterWorkspace {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int HISTORY_LIMIT = 50;
    private final StorageEngine storage;
    private final SystemRegistry systems;
    private final Map<HistoryKey, EditHistory> histories = new HashMap<>();

    public CharacterWorkspace(StorageEngine storage, SystemRegistry systems) {
        this.storage = storage;
        this.systems = systems;
    }

    private static List<CharacterDocument.NamedTrait> sanitizeNamedList(
            List<CharacterDocument.NamedTrait> input,
            List<CharacterDocument.NamedTrait> existing,
            int min,
            int max
    ) {
        if (input == null) {
            return new ArrayList<>();
        }
        List<CharacterDocument.NamedTrait> out = new ArrayList<>();
        for (CharacterDocument.NamedTrait item : input) {
            if (item == null) {
                continue;
            }
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString()
                    : item.id();
            boolean unchangedOutOfRange =
                    (item.value() < min || item.value() > max) && existing.stream()
                            .anyMatch(old -> id.equals(old.id()) && item.value() == old.value());
            out.add(new CharacterDocument.NamedTrait(
                    id,
                    nullToEmpty(item.name()),
                    unchangedOutOfRange ? item.value() : Math.clamp(item.value(), min, max),
                    nullToEmpty(item.specialty()),
                    validAbilityGroup(item.abilityGroup()),
                    item.clanDiscipline()
            ));
        }
        return out;
    }

    private static List<CharacterDocument.CostedTrait> sanitizeCostedList(
            List<CharacterDocument.CostedTrait> input,
            List<CharacterDocument.CostedTrait> existing) {
        if (input == null) {
            return new ArrayList<>();
        }
        List<CharacterDocument.CostedTrait> out = new ArrayList<>();
        for (CharacterDocument.CostedTrait item : input) {
            if (item == null) {
                continue;
            }
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString()
                    : item.id();
            boolean unchangedOverCap = item.cost() > 15 && existing.stream()
                    .anyMatch(old -> id.equals(old.id()) && item.cost() == old.cost());
            out.add(new CharacterDocument.CostedTrait(
                    id,
                    nullToEmpty(item.name()),
                    unchangedOverCap ? item.cost() : Math.clamp(item.cost(), 0, 15),
                    item.detail()
            ));
        }
        return out;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String validAbilityGroup(String group) {
        return "talents".equals(group) || "skills".equals(group) || "knowledges".equals(group)
                ? group : null;
    }

    private static List<CharacterDocument.NamedTrait> mergeNamed(
            List<CharacterDocument.NamedTrait> current, List<CharacterDocument.NamedTrait> base,
            List<CharacterDocument.NamedTrait> edited, boolean force, boolean acceptRemote,
            boolean discipline) {
        if (base == null || edited == null) {
            return edited;
        }
        Map<String, CharacterDocument.NamedTrait> result = indexTraits(current,
                CharacterDocument.NamedTrait::id);
        Map<String, CharacterDocument.NamedTrait> before = indexTraits(base,
                CharacterDocument.NamedTrait::id);
        Map<String, CharacterDocument.NamedTrait> after = indexTraits(edited,
                CharacterDocument.NamedTrait::id);
        before.keySet().stream().filter(id -> !after.containsKey(id)).forEach(id -> {
            if (!force && result.containsKey(id) && !Objects.equals(before.get(id),
                    result.get(id))) {
                if (acceptRemote) {
                    return;
                }
                throw new IllegalArgumentException("TRAIT_CONFLICT");
            }
            result.remove(id);
        });
        after.forEach((id, item) -> {
            var old = before.get(id);
            if (Objects.equals(old, item)) {
                return;
            }
            var latest = result.get(id);
            if (!force && old != null && latest == null) {
                if (acceptRemote) {
                    return;
                }
                throw new IllegalArgumentException("TRAIT_CONFLICT");
            }
            if (latest == null) {
                result.put(id, item);
            } else {
                if (old == null) {
                    old = new CharacterDocument.NamedTrait(id, "", 0, "");
                }
                boolean localRename = !Objects.equals(old.name(), item.name());
                boolean remoteRename = !Objects.equals(old.name(), latest.name());
                boolean localDetails = namedDetailsChanged(old, item);
                boolean remoteDetails = namedDetailsChanged(old, latest);
                if (!Objects.equals(item.name(), latest.name())
                        && (localRename && remoteDetails || remoteRename && localDetails)) {
                    if (force) {
                        result.put(id, item);
                        return;
                    }
                    if (acceptRemote) {
                        return;
                    }
                    throw new IllegalArgumentException("TRAIT_CONFLICT");
                }
                DisciplineIdentity identity = discipline
                        ? mergeField(
                                new DisciplineIdentity(old.name(), old.clanDiscipline()),
                                new DisciplineIdentity(latest.name(), latest.clanDiscipline()),
                                new DisciplineIdentity(item.name(), item.clanDiscipline()),
                                force, acceptRemote)
                        : new DisciplineIdentity(
                                mergeField(old.name(), latest.name(), item.name(), force,
                                        acceptRemote),
                                mergeField(old.clanDiscipline(), latest.clanDiscipline(),
                                        item.clanDiscipline(), force, acceptRemote));
                result.put(id, new CharacterDocument.NamedTrait(id,
                        identity.name(),
                        mergeField(old.value(), latest.value(), item.value(), force, acceptRemote),
                        mergeField(old.specialty(), latest.specialty(), item.specialty(), force,
                                acceptRemote),
                        mergeField(old.abilityGroup(), latest.abilityGroup(), item.abilityGroup(),
                                force, acceptRemote),
                        identity.clanDiscipline()));
            }
        });
        return new ArrayList<>(result.values());
    }

    private static boolean namedDetailsChanged(CharacterDocument.NamedTrait before,
            CharacterDocument.NamedTrait after) {
        return before.value() != after.value()
                || !Objects.equals(before.specialty(), after.specialty())
                || !Objects.equals(before.abilityGroup(), after.abilityGroup())
                || !Objects.equals(before.clanDiscipline(), after.clanDiscipline());
    }

    private static List<CharacterDetails.RitualEntry> sanitizeRitualList(
            List<CharacterDetails.RitualEntry> input) {
        if (input == null) {
            return List.of();
        }
        List<CharacterDetails.RitualEntry> out = new ArrayList<>();
        for (CharacterDetails.RitualEntry item : input) {
            if (item == null) {
                continue;
            }
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString()
                    : item.id();
            out.add(new CharacterDetails.RitualEntry(id, item.name(), item.level()));
        }
        return out;
    }

    private static List<CharacterDetails.CombatEntry> sanitizeCombatList(
            List<CharacterDetails.CombatEntry> input) {
        if (input == null) {
            return List.of();
        }
        List<CharacterDetails.CombatEntry> out = new ArrayList<>();
        for (CharacterDetails.CombatEntry item : input) {
            if (item == null) {
                continue;
            }
            String id = (item.id() == null || item.id().isBlank()) ? UUID.randomUUID().toString()
                    : item.id();
            out.add(new CharacterDetails.CombatEntry(id, item.name(), item.difficulty(),
                    item.damage(), item.range(), item.rate(), item.clip(), item.size()));
        }
        return out;
    }

    private static <T> List<T> mergeAtomic(
            List<T> current, List<T> base, List<T> edited,
            Function<T, String> idOf, Function<String, T> blank,
            boolean force, boolean acceptRemote) {
        if (base == null || edited == null) {
            return edited;
        }
        Map<String, T> result = indexTraits(current, idOf);
        Map<String, T> before = indexTraits(base, idOf);
        Map<String, T> after = indexTraits(edited, idOf);
        before.keySet().stream().filter(id -> !after.containsKey(id)).forEach(id -> {
            if (!force && result.containsKey(id) && !Objects.equals(before.get(id),
                    result.get(id))) {
                if (acceptRemote) {
                    return;
                }
                throw new IllegalArgumentException("TRAIT_CONFLICT");
            }
            result.remove(id);
        });
        after.forEach((id, item) -> {
            var old = before.get(id);
            if (Objects.equals(old, item)) {
                return;
            }
            var latest = result.get(id);
            if (!force && old != null && latest == null) {
                if (acceptRemote) {
                    return;
                }
                throw new IllegalArgumentException("TRAIT_CONFLICT");
            }
            if (latest == null) {
                result.put(id, item);
            } else {
                if (old == null) {
                    old = blank.apply(id);
                }
                result.put(id, mergeField(old, latest, item, force, acceptRemote));
            }
        });
        return new ArrayList<>(result.values());
    }

    private static List<CharacterDocument.CostedTrait> mergeCosted(
            List<CharacterDocument.CostedTrait> current, List<CharacterDocument.CostedTrait> base,
            List<CharacterDocument.CostedTrait> edited, boolean force, boolean acceptRemote) {
        return mergeAtomic(current, base, edited, CharacterDocument.CostedTrait::id,
                id -> new CharacterDocument.CostedTrait(id, "", 0), force, acceptRemote);
    }

    private static <T> T mergeField(T before, T latest, T edited, boolean force,
            boolean acceptRemote) {
        if (Objects.equals(before, edited)) {
            return latest;
        }
        if (force || Objects.equals(before, latest) || Objects.equals(latest, edited)) {
            return edited;
        }
        if (acceptRemote) {
            return latest;
        }
        throw new IllegalArgumentException("TRAIT_CONFLICT");
    }

    private static <T> Map<String, T> indexTraits(List<T> traits, Function<T, String> idOf) {
        Map<String, T> indexed = new LinkedHashMap<>();
        for (T trait : traits) {
            String id = trait == null ? null : idOf.apply(trait);
            if (id == null || id.isBlank() || indexed.putIfAbsent(id, trait) != null) {
                throw new IllegalArgumentException("Invalid or duplicate trait identifier");
            }
        }
        return indexed;
    }

    private static PortraitIdentity portraitIdentity(CharacterDocument doc) {
        if (doc.portrait() != null) {
            return new PortraitIdentity(doc.portrait().assetId(), doc.portrait().sha256(), null);
        }
        if (doc.hasLegacyPortraitReference()) {
            Map<?, ?> ref = (Map<?, ?>) doc.extraFields().get("portrait");
            return new PortraitIdentity((String) ref.get("assetId"), (String) ref.get("sha256"),
                    null);
        }
        if (doc.extraFields() != null && doc.extraFields()
                .get("Charsheet") instanceof Map<?, ?> sheet
                && sheet.get("characterImage") instanceof String image && !image.isEmpty()) {
            return new PortraitIdentity(null, null, image);
        }
        return null;
    }

    private static void updateOriginalAnimalKen(MutableDoc d, String section, Object value) {
        if (!(d.extraFields.get("Charsheet") instanceof Map<?, ?> sheet)
                || !(sheet.get(section) instanceof Map<?, ?> entries)
                || !entries.containsKey("animal_ken") || !entries.containsKey("animalken")) {
            return;
        }
        Map<Object, Object> updatedEntries = new LinkedHashMap<>(entries);
        updatedEntries.put("animal_ken", value);
        Map<Object, Object> updatedSheet = new LinkedHashMap<>(sheet);
        updatedSheet.put(section, updatedEntries);
        d.extraFields.put("Charsheet", updatedSheet);
    }

    private static void spendExperience(MutableDoc d, TraitPatch p, SystemManifest manifest) {
        if (!"experience".equals(d.mode) || !FreebieBaseline.read(d.extraFields).isEmpty()
                || p.key() == null || p.stringValue() == null || p.intValue() == null
                || p.baseIntValue() == null || p.baseStringValue() == null) {
            throw new IllegalArgumentException("XP_PURCHASE_INVALID");
        }
        // The base values are the price and balance shown when the purchase was requested.
        if (!d.experienceText.equals(p.baseStringValue())) {
            throw new IllegalArgumentException("XP_PURCHASE_CHANGED");
        }
        String kind = p.key();
        String id = p.stringValue();
        CharacterDocument doc = d.toDocument();
        AssistantReport report = VampireV20Rules.evaluate(doc, manifest);
        String quoteKind = kind;
        int current;
        int listIndex = -1;
        List<CharacterDocument.NamedTrait> list = null;
        switch (kind) {
            case "attribute", "ability" -> {
                if (!manifestHasTrait(manifest,
                        kind.equals("attribute") ? "attributes" : "abilities", id)) {
                    throw new IllegalArgumentException("XP_PURCHASE_INVALID");
                }
                current = (kind.equals("attribute") ? d.attributes : d.abilities)
                        .getOrDefault(id, kind.equals("attribute") ? 1 : 0);
            }
            case "customAbility", "discipline" -> {
                list = kind.equals("discipline") ? d.disciplines : d.customAbilities;
                for (int i = 0; i < list.size(); i++) {
                    if (id.equals(list.get(i).id())) {
                        if (listIndex >= 0) {
                            throw new IllegalArgumentException("XP_PURCHASE_INVALID");
                        }
                        listIndex = i;
                    }
                }
                if (listIndex < 0 || list.get(listIndex).name() == null || list.get(listIndex)
                        .name().isBlank()) {
                    throw new IllegalArgumentException("XP_PURCHASE_INVALID");
                }
                if (p.baseNamedList() == null || p.baseNamedList().size() != 1
                        || !Objects.equals(list.get(listIndex), p.baseNamedList().getFirst())) {
                    throw new IllegalArgumentException("XP_PURCHASE_CHANGED");
                }
                current = list.get(listIndex).value();
                if (kind.equals("customAbility")) {
                    quoteKind = "ability";
                } else if (report.xpQuotes().containsKey("caitiffDiscipline")) {
                    quoteKind = "caitiffDiscipline";
                } else {
                    Boolean override = list.get(listIndex).clanDiscipline();
                    String classification = override == null ? report.disciplineClassifications()
                            .getOrDefault(id, "unknown")
                            : override ? "clan" : "other";
                    quoteKind = switch (classification) {
                        case "clan" -> "clanDiscipline";
                        case "other" -> "otherDiscipline";
                        default -> throw new IllegalArgumentException("XP_PURCHASE_INVALID");
                    };
                }
            }
            case "virtue" -> {
                if (!List.of("conscience", "self_control", "courage").contains(id)) {
                    throw new IllegalArgumentException("XP_PURCHASE_INVALID");
                }
                current = d.virtues.getOrDefault(id, 1);
            }
            case "humanity" -> current = d.humanity;
            case "willpower" -> current = d.willpowerPermanent;
            default -> throw new IllegalArgumentException("XP_PURCHASE_INVALID");
        }
        if (current != p.intValue()) {
            throw new IllegalArgumentException("XP_PURCHASE_CHANGED");
        }
        int cost = report.xpQuotes().getOrDefault(quoteKind, List.of()).stream()
                .filter(quote -> quote.current() == current).mapToInt(AssistantReport.XpQuote::cost)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("XP_PURCHASE_INVALID"));
        if (cost != p.baseIntValue()) {
            throw new IllegalArgumentException("XP_PURCHASE_CHANGED");
        }
        if (!d.experienceText.trim().matches("[0-9]+") || d.experienceTotal < cost) {
            throw new IllegalArgumentException("XP_PURCHASE_BALANCE");
        }
        switch (kind) {
            case "attribute" -> d.attributes.put(id, current + 1);
            case "ability" -> d.abilities.put(id, current + 1);
            case "virtue" -> d.virtues.put(id, current + 1);
            case "humanity" -> d.humanity = current + 1;
            case "willpower" -> d.willpowerPermanent = current + 1;
            default -> {
                CharacterDocument.NamedTrait trait = list.get(listIndex);
                list.set(listIndex,
                        new CharacterDocument.NamedTrait(trait.id(), trait.name(), current + 1,
                                trait.specialty(), trait.abilityGroup(), trait.clanDiscipline()));
            }
        }
        d.experienceTotal -= cost;
        d.experienceText = Integer.toString(d.experienceTotal);
    }

    private static boolean manifestHasTrait(SystemManifest manifest, String sectionId, String id) {
        return manifest.sections().stream().filter(section -> sectionId.equals(section.id()))
                .filter(section -> section.groups() != null)
                .flatMap(section -> section.groups().stream())
                .filter(group -> group.items() != null)
                .anyMatch(group -> group.items().contains(id));
    }

    private static boolean skipConflictingScalar(Object base, Object current, Object edited,
            TraitPatch patch) {
        if (base == null || current == null || edited == null) {
            return false;
        }
        if (Objects.equals(base, edited)) {
            return true;
        }
        if (Objects.equals(base, current)
                || Objects.equals(current, edited) || patch.forceListConflict()) {
            return false;
        }
        if (patch.acceptRemoteListConflict()) {
            return true;
        }
        throw new IllegalArgumentException("TRAIT_CONFLICT");
    }

    private static void applyPathVirtues(MutableDoc doc, TraitPatch patch) {
        Map<String, String> expected = VampireV20Rules.pathVirtuesFor(patch.stringValue());
        Map<String, String> before = patch.baseVirtueKinds();
        if (expected.isEmpty() || before == null
                || !before.keySet().containsAll(List.of("conscience", "self_control"))) {
            throw new IllegalArgumentException("TRAIT_INVALID");
        }
        boolean conflict = !Objects.equals(doc.pathName, patch.stringValue())
                || expected.entrySet().stream()
                .anyMatch(entry -> virtueConflicts(doc, before, entry));
        if (conflict && !patch.forceListConflict()) {
            if (patch.acceptRemoteListConflict()) {
                return;
            }
            throw new IllegalArgumentException("TRAIT_CONFLICT");
        }
        doc.pathName = patch.stringValue();
        expected.forEach((key, value) -> {
            if (key.equals(value)) {
                doc.virtueKinds.remove(key);
            } else {
                doc.virtueKinds.put(key, value);
            }
        });
    }

    private static boolean virtueConflicts(MutableDoc doc, Map<String, String> before,
            Map.Entry<String, String> entry) {
        String current = doc.virtueKinds.getOrDefault(entry.getKey(), entry.getKey());
        return !Objects.equals(before.get(entry.getKey()), current)
                && !Objects.equals(entry.getValue(), current);
    }

    private static String currentText(MutableDoc d, TraitPatch p) {
        String key = p.key() == null ? "" : p.key();
        return switch (p.kind()) {
            case "meta" -> switch (key) {
                case "name" -> d.name;
                case "player" -> d.player;
                case "chronicle" -> d.chronicle;
                case "nature" -> d.nature;
                case "demeanor" -> d.demeanor;
                case "concept" -> d.concept;
                case "clan" -> d.clan;
                case "sire" -> d.sire;
                default -> null;
            };
            case "attributeSpecialty" -> d.attributeSpecialties.getOrDefault(key, "");
            case "abilitySpecialty" -> d.abilitySpecialties.getOrDefault(key, "");
            case "virtueKind" -> d.virtueKinds.getOrDefault(key, key);
            case "pathName" -> d.pathName;
            case "pathBearing" -> d.pathBearing;
            case "experienceText" -> d.experienceText;
            case "notes" -> d.notes;
            case "detail" -> d.details.textField(key);
            case "mode" -> d.mode;
            case "healthSlot" -> p.intValue() != null && p.intValue() >= 0
                    && p.intValue() <= CharacterDocument.EXTRA_BRUISED_INDEX
                    ? (p.intValue() < d.health.size() ? d.health.get(p.intValue()) : "none") : null;
            default -> null;
        };
    }

    private static Integer currentNumber(MutableDoc d, TraitPatch p) {
        String key = p.key() == null ? "" : p.key();
        return switch (p.kind()) {
            case "meta" -> "generation".equals(key) ? d.generation : null;
            case "attribute" -> d.attributes.getOrDefault(key, 1);
            case "ability" -> d.abilities.getOrDefault(key, 0);
            case "virtue" -> d.virtues.getOrDefault(key, 1);
            case "initialVirtue" -> d.initialVirtues.getOrDefault(key, -1);
            case "humanity" -> d.humanity;
            case "willpowerPermanent" -> d.willpowerPermanent;
            case "willpowerTemporary" -> d.willpowerTemporary;
            case "bloodPool" -> d.bloodPool;
            default -> null;
        };
    }

    public synchronized CharacterState create(String systemId, String initialName) {
        SystemManifest manifest = systems.require(systemId);
        String id = UUID.randomUUID().toString();
        CharacterDocument doc = CharacterDocument.newForManifest(id, initialName, manifest);
        return save(doc, manifest);
    }

    public synchronized void createInitialIfEmpty(String systemId) {
        SystemManifest manifest = systems.require(systemId);
        CharacterDocument doc = CharacterDocument.newForManifest(UUID.randomUUID().toString(), "",
                manifest);
        try {
            storage.createInitialCharacter(doc.id(), doc.systemId(), MAPPER.writeValueAsString(doc),
                    doc.schemaVersion());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize initial character", e);
        }
    }

    public CharacterState save(CharacterDocument doc) {
        SystemManifest manifest = systems.require(doc.systemId());
        return save(doc, manifest);
    }

    public synchronized CharacterState save(CharacterDocument doc, SystemManifest manifest) {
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
        return load(characterId, null);
    }

    public synchronized Optional<CharacterState> load(String characterId, String sessionId) {
        return storage.findCharacter(characterId).map(stored -> {
            CharacterDocument doc = readDocument(stored.payloadJson());
            SystemManifest manifest = systems.require(doc.systemId());
            AssistantReport report = VampireV20Rules.evaluate(doc, manifest);
            CharacterState state = new CharacterState(doc, report, stored.revision(),
                    stored.updatedAt());
            return withHistory(state, sessionId);
        });
    }

    public synchronized CharacterState applyPatches(String characterId, List<TraitPatch> patches) {
        return applyPatches(characterId, patches, null);
    }

    public synchronized CharacterState applyPatches(String characterId, List<TraitPatch> patches,
            String sessionId) {
        for (int attempt = 0; attempt < 10; attempt++) {
            StorageEngine.StoredCharacter stored = storage.findCharacter(characterId)
                    .orElseThrow(
                            () -> new IllegalArgumentException(
                                    "Character not found: " + characterId));
            CharacterDocument current = readDocument(stored.payloadJson());
            SystemManifest manifest = systems.require(current.systemId());

            MutableDoc m = MutableDoc.from(current);
            if (patches != null) {
                for (TraitPatch patch : patches) {
                    applyPatch(m, patch, manifest);
                }
            }
            CharacterDocument updated = m.toDocument();
            boolean changed = !current.equals(updated);
            Optional<CharacterState> saved = changed ? saveIfCurrent(updated, manifest, stored)
                    : unchangedIfCurrent(current, manifest, stored);
            if (saved.isPresent()) {
                if (changed) {
                    remember(sessionId, current, updated, stored.revision(),
                            saved.get().revision());
                }
                return withHistory(saved.get(), sessionId);
            }
        }
        throw new IllegalStateException("Character changed repeatedly while saving " + characterId);
    }

    public synchronized CharacterState setPortrait(String characterId, MediaRef portrait) {
        return setPortrait(characterId, portrait, null);
    }

    public synchronized CharacterState setPortrait(String characterId, MediaRef portrait,
            String sessionId) {
        return setPortrait(characterId, portrait, sessionId, false, null, false, false);
    }

    public synchronized CharacterState setPortrait(String characterId, MediaRef portrait,
            String sessionId,
            boolean guarded, PortraitIdentity base, boolean force, boolean acceptRemote) {
        for (int attempt = 0; attempt < 10; attempt++) {
            StorageEngine.StoredCharacter stored = storage.findCharacter(characterId)
                    .orElseThrow(
                            () -> new IllegalArgumentException(
                                    "Character not found: " + characterId));
            CharacterDocument current = readDocument(stored.payloadJson());
            PortraitIdentity currentPortrait = portraitIdentity(current);
            PortraitIdentity desired = portrait == null ? null
                    : new PortraitIdentity(portrait.assetId(), portrait.sha256(), null);
            if (guarded && !force && !Objects.equals(base, currentPortrait)
                    && !Objects.equals(desired, currentPortrait)) {
                if (!acceptRemote) {
                    throw new IllegalArgumentException("TRAIT_CONFLICT");
                }
                SystemManifest manifest = systems.require(current.systemId());
                Optional<CharacterState> latest = unchangedIfCurrent(current, manifest, stored);
                if (latest.isPresent()) {
                    return withHistory(latest.get(), sessionId);
                }
                continue;
            }
            CharacterDocument updated = current.withPortrait(portrait);
            SystemManifest manifest = systems.require(updated.systemId());
            boolean changed = !current.equals(updated);
            Optional<CharacterState> saved = changed ? saveIfCurrent(updated, manifest, stored)
                    : unchangedIfCurrent(current, manifest, stored);
            if (saved.isPresent()) {
                if (changed) {
                    remember(sessionId, current, updated, stored.revision(),
                            saved.get().revision());
                }
                return withHistory(saved.get(), sessionId);
            }
        }
        throw new IllegalStateException("Character changed repeatedly while saving " + characterId);
    }

    private Optional<CharacterState> saveIfCurrent(CharacterDocument doc, SystemManifest manifest,
            StorageEngine.StoredCharacter stored) {
        try {
            var candidate = new StorageEngine.StoredCharacter(doc.id(), doc.systemId(), doc.name(),
                    doc.player(), doc.chronicle(),
                    doc.portrait() == null ? null : doc.portrait().assetId(),
                    MAPPER.writeValueAsString(doc), doc.schemaVersion(), stored.revision(),
                    stored.createdAt(), stored.updatedAt(), "DIRTY");
            return storage.updateCharacterIfCurrent(candidate).map(saved -> new CharacterState(
                    doc, VampireV20Rules.evaluate(doc, manifest), saved.revision(),
                    saved.updatedAt()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize character " + doc.id(), e);
        }
    }

    private Optional<CharacterState> unchangedIfCurrent(CharacterDocument doc,
            SystemManifest manifest,
            StorageEngine.StoredCharacter stored) {
        return storage.findCharacter(doc.id())
                .filter(latest -> latest.revision() == stored.revision())
                .map(latest -> new CharacterState(doc, VampireV20Rules.evaluate(doc, manifest),
                        latest.revision(), latest.updatedAt()));
    }

    private void remember(String sessionId, CharacterDocument before, CharacterDocument after,
            int beforeRevision, int afterRevision) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        HistoryKey key = new HistoryKey(sessionId, before.id());
        EditHistory history = histories.computeIfAbsent(key, unused -> new EditHistory());
        if (history.revision != beforeRevision) {
            history.undo.clear();
            history.redo.clear();
        }
        if (!before.equals(after)) {
            HistoryEntry previousUndo = history.undo.peekLast();
            HistoryEntry previousRedo = history.redo.peekLast();
            CharacterDocument previous = previousUndo != null ? previousUndo.after()
                    : previousRedo != null ? previousRedo.before() : null;
            if (previous != null && previous.equals(before)) {
                before = previous;
            }
            if (Objects.equals(before.extraFields(), after.extraFields())) {
                after = after.withExtraFields(before.extraFields());
            }
            history.undo.addLast(new HistoryEntry(before, after));
            if (history.undo.size() > HISTORY_LIMIT) {
                history.undo.removeFirst();
            }
            history.redo.clear();
        }
        history.revision = afterRevision;
    }

    private CharacterState withHistory(CharacterState state, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return state;
        }
        EditHistory history = histories.get(new HistoryKey(sessionId, state.character().id()));
        if (history == null) {
            return state;
        }
        if (history.revision != state.revision()) {
            history.undo.clear();
            history.redo.clear();
            history.revision = state.revision();
        }
        return new CharacterState(state.character(), state.report(), state.revision(),
                state.updatedAt(),
                !history.undo.isEmpty(), !history.redo.isEmpty());
    }

    public synchronized CharacterState changeHistory(String characterId, String sessionId,
            String operationId, boolean redo) {
        if (sessionId == null || sessionId.isBlank()
                || operationId == null || operationId.isBlank()) {
            throw new IllegalArgumentException("History session and operation are required");
        }
        var stored = storage.findCharacter(characterId)
                .orElseThrow(
                        () -> new IllegalArgumentException("Character not found: " + characterId));
        HistoryKey key = new HistoryKey(sessionId, characterId);
        EditHistory history = histories.computeIfAbsent(key, unused -> {
            EditHistory created = new EditHistory();
            created.revision = stored.revision();
            return created;
        });
        if (history.completed.contains(operationId)) {
            return load(characterId, sessionId).orElseThrow();
        }
        if (history.revision != stored.revision()) {
            history.undo.clear();
            history.redo.clear();
            history.revision = stored.revision();
            throw new IllegalArgumentException("HISTORY_CONFLICT");
        }
        Deque<HistoryEntry> source = redo ? history.redo : history.undo;
        Deque<HistoryEntry> destination = redo ? history.undo : history.redo;
        CharacterState result;
        if (source.isEmpty()) {
            result = load(characterId, sessionId).orElseThrow();
        } else {
            HistoryEntry entry = source.peekLast();
            CharacterDocument target = redo ? entry.after() : entry.before();
            result = saveIfCurrent(target, systems.require(target.systemId()), stored)
                    .orElseThrow(() -> new IllegalArgumentException("HISTORY_CONFLICT"));
            source.removeLast();
            destination.addLast(entry);
            history.revision = result.revision();
        }
        history.completed.add(operationId);
        if (history.completed.size() > HISTORY_LIMIT * 2) {
            history.completed.remove(history.completed.getFirst());
        }
        return withHistory(result, sessionId);
    }

    public synchronized boolean delete(String characterId) {
        boolean deleted = storage.softDeleteCharacter(characterId);
        if (deleted) {
            histories.keySet().removeIf(key -> key.characterId().equals(characterId));
        }
        return deleted;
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
        if (skipConflictingScalar(p.baseStringValue(), currentText(d, p), p.stringValue(), p)
                || skipConflictingScalar(p.baseIntValue(), currentNumber(d, p), p.intValue(), p)) {
            return;
        }
        switch (p.kind()) {
            case "spendExperience" -> spendExperience(d, p, manifest);
            case "beginFreebies" -> {
                FreebieBaseline.start(d.extraFields, d.toDocument(), manifest);
                d.mode = "freebie";
            }
            case "resetFreebies" -> FreebieBaseline.clear(d.extraFields);
            case "finishFreebies" -> {
                if (!FreebieBaseline.read(d.extraFields).isEmpty()) {
                    FreebieBaseline.clear(d.extraFields);
                    d.mode = "experience";
                }
            }
            case "meta" ->
                    applyMeta(d, p.key(), p.stringValue(), p.intValue(), p.generationFlawId());
            case "mode" -> {
                d.mode = switch (p.stringValue() == null ? "" : p.stringValue()) {
                    case "freebie" -> "freebie";
                    case "experience" -> "experience";
                    default -> "creation";
                };
            }
            case "attribute" -> {
                if (p.key() != null && p.intValue() != null) {
                    int max = VampireV20Rules.traitMaxForGeneration(d.generation);
                    d.attributes.put(p.key(), Math.clamp(p.intValue(),
                            VampireV20Rules.attributeMinimum(p.key()), Math.max(5, max)));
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
                    int value = Math.clamp(p.intValue(), 0, Math.max(5, max));
                    if ("animal_ken".equals(p.key()) && !Objects.equals(d.abilities.get(p.key()),
                            value)) {
                        updateOriginalAnimalKen(d, "abilities", value);
                    }
                    d.abilities.put(p.key(), value);
                }
            }
            case "abilitySpecialty" -> {
                if (p.key() != null) {
                    String value = nullToEmpty(p.stringValue());
                    if ("animal_ken".equals(p.key()) && !Objects.equals(
                            d.abilitySpecialties.get(p.key()), value)) {
                        updateOriginalAnimalKen(d, "abilitySpecialties", value);
                    }
                    d.abilitySpecialties.put(p.key(), value);
                }
            }
            case "virtue" -> {
                if (p.key() != null && p.intValue() != null) {
                    int min = d.virtueKinds.containsKey(p.key()) ? 0 : 1;
                    d.virtues.put(p.key(), Math.clamp(p.intValue(), min, 5));
                }
            }
            case "initialVirtue" -> {
                if (p.key() != null && List.of("conscience", "self_control", "courage")
                        .contains(p.key())
                        && p.intValue() != null) {
                    if (p.intValue() < 0) {
                        d.initialVirtues.remove(p.key());
                    } else {
                        d.initialVirtues.put(p.key(), Math.clamp(p.intValue(), 0, 5));
                    }
                }
            }
            case "virtueKind" -> {
                if ("conscience".equals(p.key()) && "conviction".equals(p.stringValue())
                        || "self_control".equals(p.key()) && "instinct".equals(p.stringValue())) {
                    d.virtueKinds.put(p.key(), p.stringValue());
                } else if (p.key() != null && p.key().equals(p.stringValue())
                        && List.of("conscience", "self_control").contains(p.key())) {
                    d.virtueKinds.remove(p.key());
                }
            }
            case "applyPathVirtues" -> applyPathVirtues(d, p);
            case "customAbilities" -> d.customAbilities = sanitizeNamedList(
                    mergeNamed(d.customAbilities, p.baseNamedList(), p.namedList(),
                            p.forceListConflict(),
                            p.acceptRemoteListConflict(), false),
                    d.customAbilities, 0,
                    VampireV20Rules.traitMaxForGeneration(d.generation));
            case "disciplines" -> {
                int max = VampireV20Rules.traitMaxForGeneration(d.generation);
                d.disciplines = sanitizeNamedList(
                        mergeNamed(d.disciplines, p.baseNamedList(), p.namedList(),
                                p.forceListConflict(),
                                p.acceptRemoteListConflict(), true),
                        d.disciplines, 0, Math.max(5, max));
            }
            case "backgrounds" -> d.backgrounds = sanitizeNamedList(
                    mergeNamed(d.backgrounds, p.baseNamedList(), p.namedList(),
                            p.forceListConflict(),
                            p.acceptRemoteListConflict(), false),
                    d.backgrounds, 0, 5);
            case "merits" -> d.merits = sanitizeCostedList(
                    mergeCosted(d.merits, p.baseCostedList(), p.costedList(), p.forceListConflict(),
                            p.acceptRemoteListConflict()), d.merits);
            case "flaws" -> d.flaws = sanitizeCostedList(
                    mergeCosted(d.flaws, p.baseCostedList(), p.costedList(), p.forceListConflict(),
                            p.acceptRemoteListConflict()), d.flaws);
            case "humanity" -> {
                if (p.intValue() != null) {
                    d.humanity = Math.clamp(p.intValue(), 0, 10);
                }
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
                    d.willpowerTemporary = Math.clamp(p.intValue(), 0,
                            Math.clamp(d.willpowerPermanent, 0, 10));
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
                    if (p.stringList().size() > CharacterDocument.EXTRA_BRUISED_INDEX) {
                        String extra = p.stringList().get(CharacterDocument.EXTRA_BRUISED_INDEX);
                        normalized.add(extra != null && List.of("bashing", "lethal", "aggravated")
                                .contains(extra)
                                ? extra : "none");
                    } else if (d.health.size() > CharacterDocument.EXTRA_BRUISED_INDEX) {
                        normalized.add(d.health.get(CharacterDocument.EXTRA_BRUISED_INDEX));
                    }
                    d.health = normalized;
                }
            }
            case "healthSlot" -> {
                Integer index = p.intValue();
                String state = p.stringValue();
                if (index != null && index >= 0 && index <= CharacterDocument.EXTRA_BRUISED_INDEX
                        && state != null
                        && List.of("none", "bashing", "lethal", "aggravated").contains(state)) {
                    while (d.health.size() <= index) {
                        d.health.add("none");
                    }
                    d.health.set(index, state);
                }
            }
            case "experienceTotal" -> {
                if (p.intValue() != null) {
                    d.experienceTotal = Math.max(0, p.intValue());
                    d.experienceText = Integer.toString(d.experienceTotal);
                }
            }
            case "experienceText" -> {
                d.experienceText = nullToEmpty(p.stringValue());
                d.experienceTotal = CharacterDocument.numericExperience(d.experienceText);
            }
            case "notes" -> d.notes = nullToEmpty(p.stringValue());
            case "detail" -> d.details = d.details.withTextField(p.key(), p.stringValue());
            case "otherTraits" -> d.details = d.details.withOtherTraits(sanitizeNamedList(
                    mergeNamed(d.details.otherTraits(), p.baseNamedList(), p.namedList(),
                            p.forceListConflict(), p.acceptRemoteListConflict(), false),
                    d.details.otherTraits(), 0, 5));
            case "rituals" -> d.details = d.details.withRituals(sanitizeRitualList(
                    mergeAtomic(d.details.rituals(), p.baseRitualList(), p.ritualList(),
                            CharacterDetails.RitualEntry::id,
                            id -> new CharacterDetails.RitualEntry(id, "", ""),
                            p.forceListConflict(), p.acceptRemoteListConflict())));
            case "combat" -> d.details = d.details.withCombat(sanitizeCombatList(
                    mergeAtomic(d.details.combat(), p.baseCombatList(), p.combatList(),
                            CharacterDetails.CombatEntry::id,
                            id -> new CharacterDetails.CombatEntry(
                                    id, "", "", "", "", "", "", ""),
                            p.forceListConflict(), p.acceptRemoteListConflict())));
            default -> {
                // Ignore unknown patch kinds safely.
            }
        }
    }

    private void applyMeta(MutableDoc d, String key, String strVal, Integer intVal,
            String generationFlawId) {
        if (key == null) {
            return;
        }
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
                    int generation = Math.clamp(intVal, 4, 15);
                    if (generation != d.generation) {
                        d.bloodPool = Math.min(d.bloodPool,
                                VampireV20Rules.bloodPoolMax(generation));
                        d.flaws = VampireV20Rules.withGenerationFlaw(
                                d.flaws, d.generation, generation, generationFlawId);
                        d.generation = generation;
                    }
                }
            }
            default -> {
            }
        }
    }

    private record HistoryKey(String sessionId, String characterId) {

    }

    private record HistoryEntry(CharacterDocument before, CharacterDocument after) {

    }

    private static final class EditHistory {

        private final Deque<HistoryEntry> undo = new ArrayDeque<>();
        private final Deque<HistoryEntry> redo = new ArrayDeque<>();
        private final LinkedHashSet<String> completed = new LinkedHashSet<>();
        private int revision;
    }

    private record DisciplineIdentity(String name, Boolean clanDiscipline) {

    }

    public record PortraitIdentity(String assetId, String sha256, String legacyImage) {

    }

    public record CharacterState(CharacterDocument character, AssistantReport report, int revision,
                                 String updatedAt, boolean canUndo, boolean canRedo) {

        public CharacterState(CharacterDocument character, AssistantReport report, int revision,
                String updatedAt) {
            this(character, report, revision, updatedAt, false, false);
        }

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
        Map<String, String> virtueKinds;
        Map<String, Integer> initialVirtues;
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
        String experienceText;
        String notes;
        CharacterDetails details;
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
            m.attributeSpecialties = new LinkedHashMap<>(
                    c.attributeSpecialties() == null ? Map.of() : c.attributeSpecialties());
            m.abilities = new LinkedHashMap<>(c.abilities() == null ? Map.of() : c.abilities());
            m.abilitySpecialties = new LinkedHashMap<>(
                    c.abilitySpecialties() == null ? Map.of() : c.abilitySpecialties());
            m.customAbilities = new ArrayList<>(
                    c.customAbilities() == null ? List.of() : c.customAbilities());
            m.disciplines = new ArrayList<>(c.disciplines() == null ? List.of() : c.disciplines());
            m.backgrounds = new ArrayList<>(c.backgrounds() == null ? List.of() : c.backgrounds());
            m.virtues = new LinkedHashMap<>(c.virtues() == null ? Map.of() : c.virtues());
            m.virtueKinds = new LinkedHashMap<>(c.virtueKinds());
            m.initialVirtues = new LinkedHashMap<>(c.initialVirtues());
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
            m.experienceText = c.experienceText();
            m.notes = nullToEmpty(c.notes());
            m.details = c.details() == null ? CharacterDetails.EMPTY : c.details();
            m.extraFields = new LinkedHashMap<>(
                    c.extraFields() == null ? Map.of() : c.extraFields());
            return m;
        }

        CharacterDocument toDocument() {
            return new CharacterDocument(
                    id, systemId, schemaVersion, mode, name, player, chronicle, nature, demeanor,
                    concept, clan, generation, sire, portrait, attributes, attributeSpecialties,
                    abilities, abilitySpecialties, customAbilities, disciplines, backgrounds,
                    virtues, virtueKinds, initialVirtues, merits, flaws, pathName, pathBearing,
                    humanity, willpowerPermanent,
                    willpowerTemporary, bloodPool, health, experienceTotal, experienceText, notes,
                    details, extraFields
            );
        }
    }
}
