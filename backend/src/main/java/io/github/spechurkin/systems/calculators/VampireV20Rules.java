package io.github.spechurkin.systems.calculators;

import io.github.spechurkin.systems.AssistantReport;
import io.github.spechurkin.systems.SystemManifest;
import io.github.spechurkin.workspace.CharacterDocument;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Vampire: The Masquerade V20 rules calculator for creation assistant and validation.
 */
public final class VampireV20Rules {
    private static final List<Integer> DEFAULT_ATTR_PRIORITIES = List.of(7, 5, 3);
    private static final List<Integer> DEFAULT_ABIL_PRIORITIES = List.of(13, 9, 5);

    private VampireV20Rules() {}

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
        int freebieBase = rules != null ? rules.freebiePoints() : 15;
        int maxFlawBonus = rules != null ? rules.maxFlawBonus() : 7;

        Map<String, Integer> pools = rules != null && rules.pools() != null ? rules.pools() : Map.of();
        int discPool = pools.getOrDefault("disciplines", 3);
        int bgPool = pools.getOrDefault("backgrounds", 5);
        int virtPool = pools.getOrDefault("virtues", 7);

        Map<String, Integer> costs = rules != null && rules.freebieCosts() != null ? rules.freebieCosts() : Map.of();
        int attrCost = costs.getOrDefault("attribute", 5);
        int abilCost = costs.getOrDefault("ability", 2);
        int discCost = costs.getOrDefault("discipline", 7);
        int bgCost = costs.getOrDefault("background", 1);
        int virtCost = costs.getOrDefault("virtue", 2);
        int humCost = costs.getOrDefault("humanity", 1);
        int wpCost = costs.getOrDefault("willpower", 1);

        List<AssistantReport.ValidationIssue> issues = new ArrayList<>();

        // Attributes: Physical, Social, Mental (above base 1)
        int phys = sumGroupAboveBase(doc.attributes(), List.of("strength", "dexterity", "stamina"), baseAttr);
        int soc = sumGroupAboveBase(doc.attributes(), List.of("charisma", "manipulation", "appearance"), baseAttr);
        int men = sumGroupAboveBase(doc.attributes(), List.of("perception", "intelligence", "wits"), baseAttr);
        List<AssistantReport.PriorityAllocation> attrAllocs = allocatePriorities(
            List.of(new GroupSum("physical", phys), new GroupSum("social", soc), new GroupSum("mental", men)),
            attrTargets
        );
        int attrOverage = attrAllocs.stream().mapToInt(a -> Math.max(0, a.spent() - a.target())).sum();
        if ("creation".equals(doc.mode()) && attrOverage > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                "info", "ATTR_OVER_PRIORITY", "assistant.warnAttributeOver", Map.of("over", attrOverage)
            ));
        }

        // Abilities: Talents, Skills, Knowledges (including custom abilities if tagged)
        int talents = sumGroupAboveBase(doc.abilities(), List.of(
            "alertness", "athletics", "awareness", "brawl", "empathy",
            "expression", "intimidation", "leadership", "streetwise", "subterfuge"
        ), 0);
        int skills = sumGroupAboveBase(doc.abilities(), List.of(
            "animal_ken", "crafts", "drive", "etiquette", "firearms",
            "larceny", "melee", "performance", "stealth", "survival"
        ), 0);
        int knowledges = sumGroupAboveBase(doc.abilities(), List.of(
            "academics", "computer", "finance", "investigation", "law",
            "medicine", "occult", "politics", "science", "technology"
        ), 0);
        List<AssistantReport.PriorityAllocation> abilAllocs = allocatePriorities(
            List.of(new GroupSum("talents", talents), new GroupSum("skills", skills), new GroupSum("knowledges", knowledges)),
            abilTargets
        );
        int abilOverage = abilAllocs.stream().mapToInt(a -> Math.max(0, a.spent() - a.target())).sum();
        if ("creation".equals(doc.mode()) && abilOverage > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                "info", "ABIL_OVER_PRIORITY", "assistant.warnAbilityOver", Map.of("over", abilOverage)
            ));
        }

        // Trait caps validation
        doc.attributes().forEach((k, v) -> {
            if (v > traitMax) {
                issues.add(new AssistantReport.ValidationIssue(
                    "warning", "TRAIT_CAP", "assistant.warnTraitCap",
                    Map.of("trait", k, "value", v, "cap", traitMax)
                ));
            }
        });
        doc.abilities().forEach((k, v) -> {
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

        // Advantages pools
        int discSpent = doc.disciplines().stream().mapToInt(t -> Math.max(0, t.value())).sum();
        int bgSpent = doc.backgrounds().stream().mapToInt(t -> Math.max(0, t.value())).sum();
        int virtSpent = sumGroupAboveBase(doc.virtues(), List.of("conscience", "self_control", "courage"), 1);

        int discOver = Math.max(0, discSpent - discPool);
        int bgOver = Math.max(0, bgSpent - bgPool);
        int virtOver = Math.max(0, virtSpent - virtPool);

        if ("creation".equals(doc.mode()) && discOver > 0) {
            issues.add(new AssistantReport.ValidationIssue(
                "info", "DISC_OVER_POOL", "assistant.warnDisciplinePool",
                Map.of("spent", discSpent, "pool", discPool)
            ));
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

        // Baseline Humanity & Willpower
        int conscience = Math.max(1, doc.virtues().getOrDefault("conscience", 1));
        int selfControl = Math.max(1, doc.virtues().getOrDefault("self_control", 1));
        int courage = Math.max(1, doc.virtues().getOrDefault("courage", 1));
        int baseHumanity = Math.min(10, conscience + selfControl);
        int baseWillpower = Math.min(10, courage);

        int humOver = Math.max(0, doc.humanity() - baseHumanity);
        int wpOver = Math.max(0, doc.willpowerPermanent() - baseWillpower);

        // Merits & Flaws
        int meritCost = doc.merits().stream().mapToInt(m -> Math.max(0, m.cost())).sum();
        int flawBonusRaw = doc.flaws().stream().mapToInt(f -> Math.max(0, f.cost())).sum();
        int flawBonus = Math.min(maxFlawBonus, flawBonusRaw);
        if ("creation".equals(doc.mode()) && flawBonusRaw > maxFlawBonus) {
            issues.add(new AssistantReport.ValidationIssue(
                "warning", "FLAW_CAP", "assistant.warnFlawCap",
                Map.of("max", maxFlawBonus, "raw", flawBonusRaw)
            ));
        }

        int spentOnTraits = attrOverage * attrCost
            + abilOverage * abilCost
            + discOver * discCost
            + bgOver * bgCost
            + virtOver * virtCost
            + humOver * humCost
            + wpOver * wpCost;
        int totalSpent = spentOnTraits + meritCost;
        int totalBudget = freebieBase + flawBonus;
        int remaining = totalBudget - totalSpent;

        if ("creation".equals(doc.mode()) && remaining < 0) {
            issues.add(new AssistantReport.ValidationIssue(
                "warning", "FREEBIE_OVER", "assistant.warnFreebieNegative",
                Map.of("remaining", remaining)
            ));
        }

        return new AssistantReport(
            doc.mode() == null ? "creation" : doc.mode(),
            gen,
            traitMax,
            bloodMax,
            perTurn,
            baseHumanity,
            baseWillpower,
            attrAllocs,
            abilAllocs,
            new AssistantReport.PoolStatus(discSpent, discPool, discOver),
            new AssistantReport.PoolStatus(bgSpent, bgPool, bgOver),
            new AssistantReport.PoolStatus(virtSpent, virtPool, virtOver),
            new AssistantReport.FreebieBreakdown(
                freebieBase, flawBonus, flawBonusRaw, meritCost, spentOnTraits, totalSpent, totalBudget, remaining
            ),
            Math.max(0, doc.experienceTotal()),
            issues
        );
    }

    private record GroupSum(String groupId, int spent) {}

    private static int sumGroupAboveBase(Map<String, Integer> map, List<String> keys, int base) {
        if (map == null) {
            return 0;
        }
        int total = 0;
        for (String key : keys) {
            total += Math.max(0, map.getOrDefault(key, base) - base);
        }
        return total;
    }

    private static List<AssistantReport.PriorityAllocation> allocatePriorities(
        List<GroupSum> groups,
        List<Integer> targets
    ) {
        List<GroupSum> sorted = new ArrayList<>(groups);
        sorted.sort(Comparator.comparingInt(GroupSum::spent).reversed());
        List<String> ranks = List.of("primary", "secondary", "tertiary");
        List<AssistantReport.PriorityAllocation> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            GroupSum g = sorted.get(i);
            int target = i < targets.size() ? targets.get(i) : 0;
            String rank = i < ranks.size() ? ranks.get(i) : "extra";
            result.add(new AssistantReport.PriorityAllocation(g.groupId(), g.spent(), target, rank));
        }
        return result;
    }
}
