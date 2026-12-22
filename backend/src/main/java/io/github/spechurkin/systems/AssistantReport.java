package io.github.spechurkin.systems;

import java.util.List;
import java.util.Map;

public record AssistantReport(
        String mode,
        int generation,
        Map<Integer, GenerationFlaw> generationFlaws,
        int traitMax,
        Map<String, Integer> attributeMinimums,
        Map<Integer, Integer> traitLimits,
        int bloodPoolMax,
        Map<Integer, Integer> bloodPoolLimits,
        int bloodPerTurn,
        Map<Integer, Integer> bloodPerTurnLimits,
        int baselineHumanity,
        int baselineWillpower,
        String virtuePath,
        Map<String, String> pathVirtues,
        boolean extraBruisedHealth,
        List<String> earlySpecialtyAbilities,
        List<PriorityAllocation> attributePriorities,
        List<PriorityAllocation> abilityPriorities,
        Map<String, String> disciplineClassifications,
        PoolStatus disciplines,
        PoolStatus backgrounds,
        PoolStatus virtues,
        FreebieBreakdown freebies,
        int totalXp,
        Map<String, List<XpQuote>> xpQuotes,
        Map<String, List<XpQuote>> maximumXpQuotes,
        List<ValidationIssue> issues
) {

    public record GenerationFlaw(String id, String name, int cost, List<String> aliases) {

    }

    public record PriorityAllocation(String groupId, long spent, int target, String rank) {

    }

    public record XpQuote(int current, int cost) {

    }

    public record PoolStatus(long spent, int allowed, long overage) {

    }

    public record FreebieBreakdown(
            boolean started,
            Map<String, Long> traitCosts,
            int baseBudget,
            int flawBonus,
            long flawBonusRaw,
            long meritCost,
            long spentOnTraits,
            long totalSpent,
            long totalBudget,
            long remaining
    ) {

    }

    public record ValidationIssue(String severity, String code, String messageKey,
                                  Map<String, Object> params) {

    }
}
