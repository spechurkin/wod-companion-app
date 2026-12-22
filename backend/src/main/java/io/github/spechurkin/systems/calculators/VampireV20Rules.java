package io.github.spechurkin.systems.calculators;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.systems.AssistantReport;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.FreebieBaseline;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Vampire: The Masquerade V20 rules calculator for creation assistant and validation.
 */
public final class VampireV20Rules {

    private static final List<Integer> DEFAULT_ATTR_PRIORITIES = List.of(7, 5, 3);
    private static final List<Integer> DEFAULT_ABIL_PRIORITIES = List.of(13, 9, 5);
    private static final Map<String, Integer> ATTRIBUTE_MINIMUMS = Map.of("appearance", 0);
    private static final Map<Integer, AssistantReport.GenerationFlaw> GENERATION_FLAWS =
            loadGenerationFlaws();
    private static final Set<String> ZERO_APPEARANCE_CLANS = Set.of(
            "nosferatu", "носферату", "nosferatuantitribu", "антитрибуносферату",
            "samedi", "самеди", "gargoyles", "горгульи", "горгулья", "harbingersofskulls",
            "предвестникичерепов");
    private static final Map<Integer, Integer> BLOOD_POOL_LIMITS = IntStream.rangeClosed(4, 15)
            .boxed().collect(Collectors.toUnmodifiableMap(generation -> generation,
                    VampireV20Rules::bloodPoolMax));
    private static final Map<Integer, Integer> TRAIT_LIMITS = IntStream.rangeClosed(4, 15)
            .boxed().collect(Collectors.toUnmodifiableMap(generation -> generation,
                    VampireV20Rules::traitMaxForGeneration));
    private static final Map<Integer, Integer> BLOOD_PER_TURN_LIMITS = IntStream.rangeClosed(4, 15)
            .boxed().collect(Collectors.toUnmodifiableMap(generation -> generation,
                    VampireV20Rules::bloodPerTurn));

    private VampireV20Rules() {
    }

    public static int bloodPoolMax(int generation) {
        return switch (Math.clamp(generation, 4, 15)) {
            case 4 -> 50;
            case 5 -> 40;
            case 6 -> 30;
            case 7 -> 20;
            case 8 -> 15;
            case 9 -> 14;
            case 10 -> 13;
            case 11 -> 12;
            case 12 -> 11;
            default -> 10;
        };
    }

    public static int bloodPerTurn(int generation) {
        return switch (Math.clamp(generation, 4, 15)) {
            case 4 -> 10;
            case 5 -> 8;
            case 6 -> 6;
            case 7 -> 4;
            case 8 -> 3;
            case 9 -> 2;
            default -> 1;
        };
    }

    public static int traitMaxForGeneration(int generation) {
        return switch (Math.clamp(generation, 4, 15)) {
            case 4 -> 9;
            case 5 -> 8;
            case 6 -> 7;
            case 7 -> 6;
            default -> 5;
        };
    }

    public static int attributeMinimum(String attribute) {
        return ATTRIBUTE_MINIMUMS.getOrDefault(attribute, 1);
    }

    private static Map<Integer, AssistantReport.GenerationFlaw> loadGenerationFlaws() {
        try (var input = VampireV20Rules.class
                .getResourceAsStream("/systems/vtm-costed-traits.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing Vampire costed traits");
            }
            var flaws = new ObjectMapper().readTree(input).path("flaws");
            return Map.of(
                    14, generationFlaw(flaws, 14,
                            "Четырнадцатое поколение", "Fourteenth Generation"),
                    15, generationFlaw(flaws, 15, "Пятнадцатое поколение", "Fifteenth Generation"));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load V20 costed traits", e);
        }
    }

    private static AssistantReport.GenerationFlaw generationFlaw(
            JsonNode flaws, int generation, String name, String english) {
        var costs = flaws.path(name);
        if (!costs.isArray() || costs.size() != 1 || !costs.get(0).isIntegralNumber()
                || !costs.get(0).canConvertToInt() || costs.get(0).asInt() <= 0) {
            throw new IllegalStateException("Invalid generation flaw cost: " + name);
        }
        return new AssistantReport.GenerationFlaw("generation-flaw-" + generation,
                name, costs.get(0).asInt(), List.of(name, english));
    }

    public static List<CharacterDocument.CostedTrait> withGenerationFlaw(
            List<CharacterDocument.CostedTrait> flaws, int previousGeneration, int generation,
            String generatedId) {
        var target = GENERATION_FLAWS.get(generation);
        var previous = GENERATION_FLAWS.get(previousGeneration);
        List<CharacterDocument.CostedTrait> result = new ArrayList<>();
        CharacterDocument.CostedTrait matching = null;
        boolean removedPrevious = false;
        for (var flaw : flaws) {
            var definition = GENERATION_FLAWS.values().stream()
                    .filter(candidate -> matchesFlaw(flaw, candidate))
                    .findFirst().orElse(null);
            if (!removedPrevious && definition != null && definition.equals(previous)
                    && !definition.equals(target)) {
                removedPrevious = true;
                continue;
            }
            if (matching == null && definition != null && definition.equals(target)) {
                matching = new CharacterDocument.CostedTrait(flaw.id(), flaw.name(), target.cost(),
                        flaw.detail());
                result.add(matching);
            } else {
                result.add(flaw);
            }
        }
        if (target != null && matching == null) {
            String id = generatedId != null
                    && generatedId.matches("generation-flaw-[a-zA-Z0-9:-]{1,100}")
                    ? generatedId : "generation-flaw-" + UUID.randomUUID();
            while (containsFlawId(flaws, id)) {
                id += ":";
            }
            result.add(new CharacterDocument.CostedTrait(id, target.name(), target.cost()));
        }
        return result;
    }

    private static boolean containsFlawId(List<CharacterDocument.CostedTrait> flaws, String id) {
        return flaws.stream().anyMatch(flaw -> id.equals(flaw.id()));
    }

    private static boolean matchesFlaw(CharacterDocument.CostedTrait flaw,
            AssistantReport.GenerationFlaw definition) {
        return flaw.name() != null && definition.aliases().stream()
                .anyMatch(alias -> normalizeChoice(alias).equals(normalizeChoice(flaw.name())));
    }

    public static AssistantReport evaluate(CharacterDocument doc, SystemManifest manifest) {
        int gen = Math.clamp(doc.generation(), 4, 15);
        int traitMax = traitMaxForGeneration(gen);
        int bloodMax = bloodPoolMax(gen);
        int perTurn = bloodPerTurn(gen);

        SystemManifest.CreationRules rules = manifest.creationRules();
        List<Integer> attrTargets = rules != null && rules.attributePriorities() != null
                ? rules.attributePriorities()
                : DEFAULT_ATTR_PRIORITIES;
        List<Integer> abilTargets = rules != null && rules.abilityPriorities() != null
                ? rules.abilityPriorities()
                : DEFAULT_ABIL_PRIORITIES;

        int baseAttr = rules != null ? rules.baseAttributeValue() : 1;
        int initialAbilCap = rules != null ? rules.initialAbilityCap() : 3;
        List<String> earlySpecialtyAbilities =
                rules != null && rules.earlySpecialtyAbilities() != null
                        ? rules.earlySpecialtyAbilities() : List.of();
        List<String> requiredSpecialtyAbilities =
                rules != null && rules.requiredSpecialtyAbilities() != null
                        ? rules.requiredSpecialtyAbilities() : List.of();
        int freebieBase = rules != null ? rules.freebiePoints() : 15;
        int maxFlawBonus = rules != null ? rules.maxFlawBonus() : 7;

        Map<String, Integer> pools =
                rules != null && rules.pools() != null ? rules.pools() : Map.of();
        int discPool = pools.getOrDefault("disciplines", 3);
        int bgPool = pools.getOrDefault("backgrounds", 5);
        int virtPool = pools.getOrDefault("virtues", 7);

        Map<String, Integer> costs =
                rules != null && rules.freebieCosts() != null ? rules.freebieCosts() : Map.of();
        int attrCost = costs.getOrDefault("attribute", 5);
        int abilCost = costs.getOrDefault("ability", 2);
        int discCost = costs.getOrDefault("discipline", 7);
        int bgCost = costs.getOrDefault("background", 1);
        int virtCost = costs.getOrDefault("virtue", 2);
        int humCost = costs.getOrDefault("humanity", 2);
        int wpCost = costs.getOrDefault("willpower", 1);

        List<AssistantReport.ValidationIssue> issues = new ArrayList<>();
        requiredSpecialtyAbilities.stream().filter(key -> doc.abilities().getOrDefault(key, 0) > 0
                && doc.abilitySpecialties().getOrDefault(key, "").isBlank()).forEach(key ->
                issues.add(new AssistantReport.ValidationIssue("info", "SPECIALTY_REQUIRED",
                        "assistant.warnSpecialtyRequired", Map.of("trait", key))));
        boolean extraBruisedHealth = doc.merits().stream().anyMatch(merit -> merit.name() != null
                && Set.of("hugesize", "гигант").contains(normalizeChoice(merit.name())));
        if (!extraBruisedHealth && doc.health().size() > CharacterDocument.EXTRA_BRUISED_INDEX
                && !"none".equals(doc.health().get(CharacterDocument.EXTRA_BRUISED_INDEX))) {
            issues.add(new AssistantReport.ValidationIssue("info", "EXTRA_HEALTH_WITHOUT_MERIT",
                    "assistant.extraHealthWithoutMerit", Map.of()));
        }
        List<Integer> thinBloodFlaws = doc.flaws().stream()
                .flatMap(flaw -> GENERATION_FLAWS.entrySet().stream()
                        .filter(entry -> matchesFlaw(flaw, entry.getValue()))
                        .map(Map.Entry::getKey))
                .distinct().toList();
        for (var entry : GENERATION_FLAWS.entrySet()) {
            var matches = doc.flaws().stream().filter(flaw -> matchesFlaw(flaw, entry.getValue()))
                    .toList();
            if (matches.size() > 1) {
                issues.add(
                        new AssistantReport.ValidationIssue("warning", "GENERATION_FLAW_DUPLICATE",
                                "assistant.warnGenerationFlawDuplicate",
                                Map.of("generation", entry.getKey(), "count", matches.size())));
            }
            matches.stream().filter(flaw -> flaw.cost() != entry.getValue().cost()).forEach(flaw ->
                    issues.add(
                            new AssistantReport.ValidationIssue("warning", "GENERATION_FLAW_COST",
                                    "assistant.warnGenerationFlawCost",
                                    Map.of("generation", entry.getKey(),
                                            "cost", flaw.cost(), "expected",
                                            entry.getValue().cost()))));
        }
        if (gen >= 14 && rules != null
                && rules.generationBackgroundAliases() != null
                && doc.backgrounds().stream()
                .anyMatch(trait -> trait.value() > 0 && trait.name() != null
                        && rules.generationBackgroundAliases().stream()
                        .anyMatch(alias -> alias != null
                                && normalizeChoice(alias).equals(normalizeChoice(trait.name()))))) {
            issues.add(new AssistantReport.ValidationIssue("warning",
                    "THIN_BLOOD_GENERATION_BACKGROUND",
                    "assistant.warnThinBloodGenerationBackground", Map.of()));
        }
        boolean startingStatus = !"experience".equals(doc.mode())
                && doc.backgrounds().stream()
                .anyMatch(trait -> trait.value() > 0 && trait.name() != null
                        && Set.of("status", "статус", "statuscamarilla", "статусвкамарилье",
                        "statussabbat", "статусвшабаше").contains(normalizeChoice(trait.name())));
        if (gen == 14 && startingStatus) {
            issues.add(
                    new AssistantReport.ValidationIssue("warning", "FOURTEENTH_GENERATION_STATUS",
                            "assistant.warnFourteenthGenerationStatus", Map.of()));
        }
        if (startingStatus && doc.clan() != null
                && Set.of("caitiff", "каитиф", "каитифы").contains(normalizeChoice(doc.clan()))) {
            issues.add(new AssistantReport.ValidationIssue("warning", "CAITIFF_STARTING_STATUS",
                    "assistant.warnCaitiffStartingStatus", Map.of()));
        }
        if (("creation".equals(doc.mode()) || "freebie".equals(doc.mode()))
                && gen >= 14 && !thinBloodFlaws.contains(gen)) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "GENERATION_FLAW_MISSING", "assistant.warnGenerationFlawMissing",
                    Map.of("generation", gen)));
        }
        for (int flawGeneration : thinBloodFlaws) {
            if (gen != flawGeneration) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "GENERATION_FLAW_MISMATCH",
                        "assistant.warnGenerationFlawMismatch",
                        Map.of("flawGeneration", flawGeneration, "generation", gen)));
            }
        }
        if (gen >= 14) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "THIN_BLOOD_RULES", gen == 14
                    ? "assistant.thinBloodFourteenthInfo" : "assistant.thinBloodFifteenthInfo",
                    Map.of()));
            int disciplineCap = gen == 14 ? 4 : 3;
            doc.disciplines().stream().filter(trait -> trait.value() > disciplineCap)
                    .forEach(trait ->
                            issues.add(new AssistantReport.ValidationIssue(
                                    "warning", "THIN_BLOOD_DISCIPLINE_CAP",
                                    "assistant.warnThinBloodDisciplineCap",
                                    Map.of("trait", trait.name() == null ? "" : trait.name(),
                                            "value", trait.value(), "cap", disciplineCap))));
        }
        if (doc.clan() != null && ZERO_APPEARANCE_CLANS.contains(normalizeChoice(doc.clan()))
                && doc.attributes().getOrDefault("appearance", 1) != 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "APPEARANCE_ZERO", "assistant.warnAppearanceZero", Map.of()));
        }
        if (!"experience".equals(doc.mode()) && doc.attributes().getOrDefault("appearance", 1) == 0
                && (doc.clan() == null || !ZERO_APPEARANCE_CLANS.contains(
                normalizeChoice(doc.clan())))
                && doc.flaws().stream().noneMatch(flaw -> flaw.name() != null
                && Set.of("monstrous", "чудовищнаявнешность")
                .contains(normalizeChoice(flaw.name())))) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "APPEARANCE_ZERO_REASON", "assistant.appearanceZeroReason", Map.of()));
        }
        for (CharacterDocument.CostedTrait flaw : doc.flaws()) {
            if (flaw.name() == null) {
                continue;
            }
            int appearance = doc.attributes().getOrDefault("appearance", 1);
            switch (normalizeChoice(flaw.name())) {
                case "disfigured", "уродство" -> warnFlawCap(issues, appearance, 2,
                        "FLAW_DISFIGURED", "assistant.warnDisfigured", "appearance");
                case "permanentfangs", "торчащиеклыки" -> warnFlawCap(issues, appearance, 3,
                        "FLAW_PERMANENT_FANGS", "assistant.warnPermanentFangs", "appearance");
                case "monstrous", "чудовищнаявнешность" -> {
                    warnFlawCap(issues, appearance, 0,
                            "FLAW_MONSTROUS", "assistant.warnMonstrous", "appearance");
                    if (doc.clan() != null && ZERO_APPEARANCE_CLANS.contains(
                            normalizeChoice(doc.clan()))) {
                        issues.add(new AssistantReport.ValidationIssue("warning",
                                "FLAW_MONSTROUS_CLAN",
                                "assistant.warnMonstrousClan", Map.of()));
                    }
                }
                case "child", "ребёнок", "ребенок" -> {
                    if (!"experience".equals(doc.mode())) {
                        for (String trait : List.of("strength", "stamina")) {
                            warnFlawCap(issues, doc.attributes().getOrDefault(trait, 1), 2,
                                    "FLAW_CHILD", "assistant.warnChild", trait);
                        }
                    }
                }
                case "weakwilled", "слабоволие" -> warnFlawCap(issues, doc.willpowerPermanent(), 4,
                        "FLAW_WEAK_WILLED", "assistant.warnWeakWilled", "willpower");
                default -> {
                }
            }
        }
        if (("creation".equals(doc.mode()) || "freebie".equals(doc.mode()))
                && gen >= 8 && gen <= 13 && rules != null
                && rules.generationBackgroundAliases() != null) {
            List<CharacterDocument.NamedTrait> generationBackgrounds = doc.backgrounds().stream()
                    .filter(trait -> trait.name() != null && rules.generationBackgroundAliases()
                            .stream()
                            .anyMatch(alias -> alias != null && normalizeChoice(alias)
                                    .equals(normalizeChoice(trait.name()))))
                    .toList();
            if (generationBackgrounds.size() > 1) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "GENERATION_DUPLICATE", "assistant.warnGenerationDuplicate",
                        Map.of()
                ));
            } else {
                int rating = generationBackgrounds.isEmpty() ? 0
                        : generationBackgrounds.getFirst().value();
                if (rating >= 0 && rating <= 5 && gen != 13 - rating) {
                    issues.add(new AssistantReport.ValidationIssue(
                            "info", "GENERATION_MISMATCH", "assistant.warnGenerationMismatch",
                            Map.of("value", rating, "expected", 13 - rating, "actual", gen)
                    ));
                }
            }
        }
        if (doc.bloodPool() > bloodMax) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "BLOOD_POOL_CAP", "assistant.warnBloodPoolCap",
                    Map.of("value", doc.bloodPool(), "cap", bloodMax)
            ));
        }
        if (doc.willpowerTemporary() > doc.willpowerPermanent()) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "WILLPOWER_POOL_CAP", "assistant.warnWillpowerPoolCap",
                    Map.of("value", doc.willpowerTemporary(), "cap", doc.willpowerPermanent())
            ));
        }

        // Attributes: Physical, Social, Mental (above base 1)
        long phys = sumGroupAboveBase(doc.attributes(), List.of("strength", "dexterity", "stamina"),
                baseAttr);
        long soc = sumGroupAboveBase(doc.attributes(),
                List.of("charisma", "manipulation", "appearance"), baseAttr);
        long men = sumGroupAboveBase(doc.attributes(),
                List.of("perception", "intelligence", "wits"),
                baseAttr);
        List<AssistantReport.PriorityAllocation> attrAllocs = allocatePriorities(
                List.of(new GroupSum("physical", phys), new GroupSum("social", soc),
                        new GroupSum("mental", men)),
                attrTargets
        );
        long attrOverage = attrAllocs.stream().mapToLong(a -> Math.max(0L, a.spent() - a.target()))
                .sum();
        if ("creation".equals(doc.mode()) && attrOverage > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "ATTR_OVER_PRIORITY", "assistant.warnAttributeOver",
                    Map.of("over", attrOverage)
            ));
        }

        // Abilities: Talents, Skills, Knowledges (including custom abilities if tagged)
        List<String> talentKeys = manifestAbilityGroup(manifest, "talents", List.of(
                "alertness", "athletics", "awareness", "brawl", "empathy",
                "expression", "intimidation", "leadership", "streetwise", "subterfuge"
        ));
        List<String> skillKeys = manifestAbilityGroup(manifest, "skills", List.of(
                "animal_ken", "crafts", "drive", "etiquette", "firearms",
                "larceny", "melee", "performance", "stealth", "survival"
        ));
        List<String> knowledgeKeys = manifestAbilityGroup(manifest, "knowledges", List.of(
                "academics", "computer", "finance", "investigation", "law",
                "medicine", "occult", "politics", "science", "technology"
        ));
        List<CharacterDocument.NamedTrait> customAbilities = doc.customAbilities() == null
                ? List.of()
                : doc.customAbilities().stream().filter(java.util.Objects::nonNull).toList();
        List<GroupSum> abilityGroups = List.of(
                abilityGroup("talents", doc.abilities(), talentKeys, customAbilities,
                        "talent1", "talent2", initialAbilCap),
                abilityGroup("skills", doc.abilities(), skillKeys, customAbilities,
                        "skill1", "skill2", initialAbilCap),
                abilityGroup("knowledges", doc.abilities(), knowledgeKeys, customAbilities,
                        "knowledge1", "knowledge2", initialAbilCap));
        List<AssistantReport.PriorityAllocation> abilAllocs = allocatePriorities(
                abilityGroups.stream()
                        .map(group -> new GroupSum(group.groupId(), group.creationSpent()))
                        .toList(), abilTargets);
        long abilPriorityOverage = abilAllocs.stream()
                .mapToLong(allocation -> Math.max(0L, allocation.spent() - allocation.target()))
                .sum();
        long abilOverage = abilPriorityOverage
                + abilityGroups.stream().mapToLong(GroupSum::freebieOnly).sum();
        if ("creation".equals(doc.mode()) && abilPriorityOverage > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "ABIL_OVER_PRIORITY", "assistant.warnAbilityOver",
                    Map.of("over", abilPriorityOverage)
            ));
        }

        // Trait caps validation
        doc.attributes().forEach((k, v) -> {
            if (v < attributeMinimum(k)) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", k, "value", v, "min", attributeMinimum(k))));
            }
            if (v > traitMax) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_CAP", "assistant.warnTraitCap",
                        Map.of("trait", k, "value", v, "cap", traitMax)
                ));
            }
        });
        doc.abilities().forEach((k, v) -> {
            if (v < 0) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", k, "value", v, "min", 0)));
            }
            if ("creation".equals(doc.mode()) && v > initialAbilCap) {
                issues.add(new AssistantReport.ValidationIssue(
                        "info", "ABIL_INIT_CAP", "assistant.warnAbilityCap",
                        Map.of("trait", k, "value", v)
                ));
            }
            if (v > traitMax) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_CAP", "assistant.warnTraitCap",
                        Map.of("trait", k, "value", v, "cap", traitMax)
                ));
            }
        });
        doc.virtues().forEach((k, v) -> {
            if (v < 1) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", k, "value", v, "min", 1)));
            } else if (v > 5) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "VIRTUE_CAP", "assistant.warnVirtueCap",
                        Map.of("trait", k, "value", v, "cap", 5)));
            }
        });
        customAbilities.forEach(trait -> {
            String name = trait.name() == null ? "" : trait.name();
            if (trait.value() < 0) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", name, "value", trait.value(), "min", 0)));
            }
            if (!"experience".equals(doc.mode()) && trait.value() > 0 && isStandardAbilitySlot(
                    trait.id())
                    && (trait.abilityGroup() == null
                    || !List.of("talents", "skills", "knowledges")
                    .contains(trait.abilityGroup()))) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "ABILITY_GROUP_UNSET", "assistant.warnAbilityGroupUnset",
                        Map.of("trait", name, "value", trait.value())
                ));
            }
            if ("creation".equals(doc.mode()) && trait.value() > initialAbilCap) {
                issues.add(new AssistantReport.ValidationIssue(
                        "info", "ABIL_INIT_CAP", "assistant.warnAbilityCap",
                        Map.of("trait", name, "value", trait.value())
                ));
            }
            if (trait.value() > traitMax) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_CAP", "assistant.warnTraitCap",
                        Map.of("trait", name, "value", trait.value(), "cap", traitMax)
                ));
            }
        });
        doc.disciplines().forEach(trait -> {
            if (trait.value() < 0) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", trait.name() == null ? "" : trait.name(),
                                "value", trait.value(), "min", 0)));
            }
            if (trait.value() > traitMax) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_CAP", "assistant.warnTraitCap",
                        Map.of("trait", trait.name() == null ? "" : trait.name(),
                                "value", trait.value(), "cap", traitMax)
                ));
            }
        });
        doc.backgrounds().forEach(trait -> {
            String name = trait.name() == null ? "" : trait.name();
            if (trait.value() < 0) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "TRAIT_MINIMUM", "assistant.warnTraitMinimum",
                        Map.of("trait", name, "value", trait.value(), "min", 0)));
            } else if (trait.value() > 5) {
                issues.add(new AssistantReport.ValidationIssue(
                        "warning", "BACKGROUND_CAP", "assistant.warnBackgroundCap",
                        Map.of("trait", name, "value", trait.value(), "cap", 5)));
            }
        });

        // Advantages pools
        ClanDisciplines clanRules = ClanDisciplines.instance();
        Map<String, String> disciplineClassifications = new LinkedHashMap<>();
        long discSpent = 0;
        long nonClanSpent = 0;
        long unknownSpent = 0;
        boolean usedFreeFlight = false;
        for (CharacterDocument.NamedTrait trait : doc.disciplines()) {
            var classification = clanRules.classify(doc.clan(), trait);
            disciplineClassifications.put(trait.id(),
                    clanRules.classifyAutomatically(doc.clan(), trait)
                            .name().toLowerCase(Locale.ROOT));
            int dots = Math.max(0, trait.value());
            if (!usedFreeFlight && clanRules.freeDots(doc.clan(), trait) > 0) {
                dots--;
                usedFreeFlight = true;
            }
            if (classification == ClanDisciplines.Classification.OTHER) {
                nonClanSpent += dots;
            } else {
                discSpent += dots;
                if (classification == ClanDisciplines.Classification.UNKNOWN) {
                    unknownSpent += dots;
                }
            }
        }
        long bgSpent = doc.backgrounds().stream().mapToLong(t -> Math.max(0, t.value())).sum();
        long virtSpent = Stream.of("conscience", "self_control", "courage")
                .mapToLong(key -> Math.max(0L, (long) doc.virtues().getOrDefault(key, 1)
                        - (doc.virtueKinds().containsKey(key) ? 0 : 1))).sum();

        long discOver = Math.max(0L, discSpent - discPool) + nonClanSpent;
        long bgOver = Math.max(0L, bgSpent - bgPool);
        long virtOver = Math.max(0L, virtSpent - virtPool);
        List<String> virtueKeys = List.of("conscience", "self_control", "courage");
        boolean initialVirtuesValid = virtueKeys.stream().allMatch(key -> {
            Integer value = doc.initialVirtues().get(key);
            int minimum = doc.virtueKinds().containsKey(key) ? 0 : 1;
            return value != null && value >= 1 && value <= 5
                    && value <= doc.virtues().getOrDefault(key, minimum);
        }) && virtueKeys.stream().mapToInt(key -> doc.initialVirtues().getOrDefault(key, 0)
                - (doc.virtueKinds().containsKey(key) ? 0 : 1)).sum() == virtPool;

        if ("creation".equals(doc.mode()) && discSpent > discPool) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "DISC_OVER_POOL", "assistant.warnDisciplinePool",
                    Map.of("spent", discSpent, "pool", discPool)
            ));
        }
        if (!"experience".equals(doc.mode()) && nonClanSpent > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "NON_CLAN_DISCIPLINES", "assistant.warnNonClanDisciplines",
                    Map.of("dots", nonClanSpent, "cost", nonClanSpent * discCost)));
        }
        if (!"experience".equals(doc.mode()) && unknownSpent > 0) {
            issues.add(new AssistantReport.ValidationIssue("warning",
                    "DISCIPLINE_CLASSIFICATION_UNKNOWN",
                    "assistant.warnDisciplineClassificationUnknown", Map.of()));
        }
        if (!"experience".equals(doc.mode()) && usedFreeFlight) {
            issues.add(new AssistantReport.ValidationIssue("info", "GARGOYLE_FLIGHT",
                    "assistant.gargoyleFlight", Map.of()));
        } else if (!"experience".equals(doc.mode()) && clanRules.hasFreeStartingDot(doc.clan())) {
            issues.add(new AssistantReport.ValidationIssue("info", "GARGOYLE_FLIGHT_MISSING",
                    "assistant.gargoyleFlightMissing", Map.of()));
        }
        if ("creation".equals(doc.mode()) && bgOver > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "BG_OVER_POOL", "assistant.warnBackgroundPool",
                    Map.of("spent", bgSpent, "pool", bgPool)
            ));
        }
        if ("creation".equals(doc.mode()) && virtOver > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "info", "VIRT_OVER_POOL", "assistant.warnVirtuePool",
                    Map.of("spent", virtSpent, "pool", virtPool)
            ));
        }
        if (!"experience".equals(doc.mode()) && (virtOver > 0 || !doc.initialVirtues().isEmpty())
                && !initialVirtuesValid) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "VIRTUE_BASELINE_UNCERTAIN", "assistant.warnVirtueBaselineUncertain",
                    Map.of()));
        }

        // Baseline Humanity & Willpower
        int conscience = Math.max(0, doc.virtues().getOrDefault("conscience", 1));
        int selfControl = Math.max(0, doc.virtues().getOrDefault("self_control", 1));
        int courage = Math.max(1, doc.virtues().getOrDefault("courage", 1));
        if (!"experience".equals(doc.mode()) && initialVirtuesValid) {
            conscience = doc.initialVirtues().get("conscience");
            selfControl = doc.initialVirtues().get("self_control");
            courage = doc.initialVirtues().get("courage");
        }
        String path = doc.pathName() == null ? "" : normalizeChoice(doc.pathName());
        Map<String, String> pathVirtues = pathVirtuesFor(doc.pathName());
        if (!pathVirtues.isEmpty() && pathVirtues.entrySet().stream().anyMatch(entry ->
                !entry.getValue()
                        .equals(doc.virtueKinds().getOrDefault(entry.getKey(), entry.getKey())))) {
            issues.add(new AssistantReport.ValidationIssue("warning", "PATH_VIRTUES_MISMATCH",
                    "assistant.warnPathVirtues", Map.of("first", pathVirtues.get("conscience"),
                    "second", pathVirtues.get("self_control"))));
        }
        boolean startingPath = !"experience".equals(doc.mode()) && !path.isEmpty()
                && !Set.of("humanity", "человечность").contains(path);
        int baseHumanity = (int) Math.min(startingPath ? 5L : 10L, (long) conscience + selfControl);
        int baseWillpower = Math.min(10, courage);

        if (startingPath && doc.humanity() > 5) {
            issues.add(new AssistantReport.ValidationIssue("warning", "STARTING_PATH_CAP",
                    "assistant.warnStartingPathCap", Map.of()));
        }
        if (startingPath && doc.willpowerPermanent() < 5) {
            issues.add(new AssistantReport.ValidationIssue("warning", "STARTING_PATH_WILLPOWER",
                    "assistant.warnStartingPathWillpower", Map.of()));
        }

        int humOver = Math.max(0, doc.humanity() - baseHumanity);
        int wpOver = Math.max(0, doc.willpowerPermanent() - baseWillpower);

        // Merits & Flaws
        long meritCost = doc.merits().stream().filter(VampireV20Rules::hasCostedName)
                .mapToLong(m -> Math.max(0, m.cost())).sum();
        long flawBonusRaw = 0;
        boolean generationFlawCounted = false;
        for (var flaw : doc.flaws()) {
            if (!hasCostedName(flaw)) {
                continue;
            }
            var definition = GENERATION_FLAWS.entrySet().stream()
                    .filter(entry -> matchesFlaw(flaw, entry.getValue())).findFirst();
            if (definition.isEmpty()) {
                flawBonusRaw += Math.max(0, flaw.cost());
            } else if (definition.get().getKey() == gen && !generationFlawCounted) {
                flawBonusRaw += definition.get().getValue().cost();
                generationFlawCounted = true;
            }
        }
        int flawBonus = (int) Math.min(maxFlawBonus, flawBonusRaw);
        if (!"experience".equals(doc.mode()) && flawBonusRaw > maxFlawBonus) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "FLAW_CAP", "assistant.warnFlawCap",
                    Map.of("max", maxFlawBonus, "raw", flawBonusRaw)
            ));
        }

        long spentOnTraits = attrOverage * attrCost
                + abilOverage * abilCost
                + discOver * discCost
                + bgOver * bgCost
                + virtOver * virtCost
                + humOver * humCost
                + wpOver * wpCost;
        Map<String, Long> baseline = FreebieBaseline.read(doc.extraFields());
        Map<String, Long> traitCosts = new LinkedHashMap<>();
        if (!baseline.isEmpty()) {
            Map<String, Long> current = FreebieBaseline.totals(doc, manifest);
            Map<String, Integer> rates = Map.of("attribute", attrCost, "ability", abilCost,
                    "discipline", discCost, "background", bgCost, "virtue", virtCost,
                    "humanity", humCost, "willpower", wpCost);
            current.forEach((key, value) -> traitCosts.put(key,
                    (value - baseline.get(key)) * rates.get(key)));
            spentOnTraits = traitCosts.values().stream().mapToLong(Long::longValue).sum();
        }
        long totalSpent = spentOnTraits + meritCost;
        long totalBudget = (long) freebieBase + flawBonus;
        long remaining = totalBudget - totalSpent;

        if ("freebie".equals(doc.mode()) && remaining < 0) {
            issues.add(new AssistantReport.ValidationIssue(
                    "warning", "FREEBIE_OVER", "assistant.warnFreebieNegative",
                    Map.of("remaining", remaining)
            ));
        }

        return new AssistantReport(
                doc.mode() == null ? "creation" : doc.mode(),
                gen,
                GENERATION_FLAWS,
                traitMax,
                ATTRIBUTE_MINIMUMS,
                TRAIT_LIMITS,
                bloodMax,
                BLOOD_POOL_LIMITS,
                perTurn,
                BLOOD_PER_TURN_LIMITS,
                baseHumanity,
                baseWillpower,
                doc.pathName(),
                pathVirtues,
                extraBruisedHealth,
                earlySpecialtyAbilities,
                attrAllocs,
                abilAllocs,
                disciplineClassifications,
                new AssistantReport.PoolStatus(discSpent, discPool,
                        Math.max(0L, discSpent - discPool)),
                new AssistantReport.PoolStatus(bgSpent, bgPool, bgOver),
                new AssistantReport.PoolStatus(virtSpent, virtPool, virtOver),
                new AssistantReport.FreebieBreakdown(
                        !baseline.isEmpty(), traitCosts,
                        freebieBase, flawBonus, flawBonusRaw, meritCost, spentOnTraits, totalSpent,
                        totalBudget, remaining
                ),
                Math.max(0, doc.experienceTotal()),
                xpQuotes(rules, traitMax, disciplineCap(traitMax, gen),
                        clanRules.usesCaitiffExperienceCosts(doc.clan())),
                xpQuotes(rules, traitMaxForGeneration(4),
                        disciplineCap(traitMaxForGeneration(4), gen),
                        clanRules.usesCaitiffExperienceCosts(doc.clan())),
                issues
        );
    }

    private static String normalizeChoice(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static boolean hasCostedName(CharacterDocument.CostedTrait trait) {
        return trait.name() != null && !trait.name().isBlank();
    }

    public static Map<String, String> pathVirtuesFor(String path) {
        return switch (path == null ? "" : normalizeChoice(path)) {
            case "humanity", "человечность", "pathofhonorableaccord", "путьчести",
                    "pathofecstasy", "путьэкстаза", "shariaelsama", "шариаэльсама" ->
                    Map.of("conscience", "conscience", "self_control", "self_control");
            case "pathofblood", "путькрови", "pathofbones", "pathofthebones", "путькостей",
                    "pathofdeathandthesoul", "путьсмертиидуши", "pathoftyphon", "путьтифона",
                    "pathofentelechy", "путьэнтелехии", "pathofthewarrior", "путьвоина",
                    "pathofparadox", "pathofparadoxmayaparisatya", "путьпарадокса",
                    "pathofthescorchedheart", "путьвыжженногосердца" ->
                    Map.of("conscience", "conviction", "self_control", "self_control");
            case "pathofasakku", "pathoftheasakku", "путьасакку",
                    "pathofcaine", "путькаина", "pathofcathari", "путькатаров",
                    "pathoftheferalheart", "путьдикогосердца", "pathoflilith", "путьлилит",
                    "pathofmetamorphosis", "путьпреображения", "pathofnight", "путьночи",
                    "pathofpowerandtheinnervoice", "путьвластиивнутреннегоголоса",
                    "pathofevilrevelations", "путьоткровенийзла", "pathofthehive", "путьулья",
                    "pathoforion", "путьориона", "pathofselffocus", "путьвнутреннегофокуса" ->
                    Map.of("conscience", "conviction", "self_control", "instinct");
            case "pathofharmony", "путьгармонии" ->
                    Map.of("conscience", "conscience", "self_control", "instinct");
            default -> Map.of();
        };
    }

    private static void warnFlawCap(List<AssistantReport.ValidationIssue> issues, int value,
            int cap,
            String code, String messageKey, String trait) {
        if (value > cap) {
            issues.add(new AssistantReport.ValidationIssue("warning", code, messageKey,
                    Map.of("trait", trait, "value", value, "cap", cap)));
        }
    }

    private static int disciplineCap(int traitMax, int generation) {
        if (generation == 15) {
            return Math.min(traitMax, 3);
        }
        return generation == 14 ? Math.min(traitMax, 4) : traitMax;
    }

    private static Map<String, List<AssistantReport.XpQuote>> xpQuotes(
            SystemManifest.CreationRules rules, int traitMax, int disciplineMax, boolean caitiff) {
        if (rules == null || rules.xpCosts() == null) {
            return Map.of();
        }
        Map<String, List<AssistantReport.XpQuote>> quotes = new LinkedHashMap<>();
        List<String> kinds = new ArrayList<>(List.of("attribute", "ability"));
        kinds.addAll(caitiff ? List.of("caitiffDiscipline")
                : List.of("clanDiscipline", "otherDiscipline"));
        kinds.addAll(List.of("secondaryPath", "virtue", "humanity", "willpower"));
        for (String kind : kinds) {
            SystemManifest.XpCost rule = rules.xpCosts().get(kind);
            if (rule == null || rule.formula() == null) {
                continue;
            }
            var matcher = java.util.regex.Pattern.compile("current\\s*\\*\\s*([1-9][0-9]?)")
                    .matcher(rule.formula().trim());
            if (!matcher.matches()) {
                continue;
            }
            int multiplier = Integer.parseInt(matcher.group(1));
            int max = switch (kind) {
                case "virtue" -> 5;
                case "humanity", "willpower" -> 10;
                case "clanDiscipline", "otherDiscipline", "caitiffDiscipline" -> disciplineMax;
                case "secondaryPath" -> Math.min(5, disciplineMax);
                default -> traitMax;
            };
            List<AssistantReport.XpQuote> values = new ArrayList<>();
            if (rule.newCost() != null && rule.newCost() > 0) {
                values.add(new AssistantReport.XpQuote(0, rule.newCost()));
            }
            for (int current = 1; current < max; current++) {
                values.add(new AssistantReport.XpQuote(current, current * multiplier));
            }
            quotes.put(kind, values);
        }
        return quotes;
    }

    private static long sumGroupAboveBase(Map<String, Integer> map, List<String> keys, int base) {
        if (map == null) {
            return 0;
        }
        long total = 0;
        for (String key : keys) {
            total += Math.max(0L, (long) map.getOrDefault(key, base) - base);
        }
        return total;
    }

    private static List<String> manifestAbilityGroup(SystemManifest manifest, String groupId,
            List<String> fallback) {
        if (manifest == null || manifest.sections() == null) {
            return fallback;
        }
        List<String> items = manifest.sections().stream()
                .filter(s -> "abilities".equals(s.id()) && s.groups() != null)
                .flatMap(s -> s.groups().stream())
                .filter(g -> groupId.equals(g.id()) && g.items() != null)
                .flatMap(g -> g.items().stream())
                .toList();
        return items.isEmpty() ? fallback : items;
    }

    private static GroupSum abilityGroup(String id, Map<String, Integer> abilities,
            List<String> keys, List<CharacterDocument.NamedTrait> traits,
            String firstSlot, String secondSlot, int cap) {
        List<Integer> values = new ArrayList<>();
        keys.forEach(key -> values.add(abilities.getOrDefault(key, 0)));
        traits.stream()
                .filter(trait -> firstSlot.equals(trait.id()) || secondSlot.equals(trait.id())
                        || (isStandardAbilitySlot(trait.id()) && id.equals(trait.abilityGroup())))
                .forEach(trait -> values.add(trait.value()));
        long spent = values.stream().mapToLong(value -> Math.max(0, value)).sum();
        long freebieOnly = values.stream().mapToLong(value -> Math.max(0L, (long) value - cap))
                .sum();
        return new GroupSum(id, spent, freebieOnly);
    }

    private static boolean isStandardAbilitySlot(String id) {
        return id == null || !id.matches("(?:talent|skill|knowledge)[12]");
    }

    private static List<AssistantReport.PriorityAllocation> allocatePriorities(
            List<GroupSum> groups,
            List<Integer> targets
    ) {
        List<GroupSum> sorted = new ArrayList<>(groups);
        sorted.sort(Comparator.comparingLong(GroupSum::creationSpent).reversed());
        List<String> ranks = List.of("primary", "secondary", "tertiary");
        List<AssistantReport.PriorityAllocation> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            GroupSum g = sorted.get(i);
            int target = i < targets.size() ? targets.get(i) : 0;
            String rank = i < ranks.size() ? ranks.get(i) : "extra";
            result.add(
                    new AssistantReport.PriorityAllocation(g.groupId(), g.spent(), target, rank));
        }
        return result;
    }

    private record GroupSum(String groupId, long spent, long freebieOnly) {

        GroupSum(String groupId, long spent) {
            this(groupId, spent, 0);
        }

        long creationSpent() {
            return spent - freebieOnly;
        }

    }
}
