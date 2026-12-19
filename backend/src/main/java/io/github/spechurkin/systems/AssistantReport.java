package io.github.spechurkin.systems;

import java.util.List;
import java.util.Map;

public record AssistantReport(
    String mode,
    int generation,
    int traitMax,
    int bloodPoolMax,
    int bloodPerTurn,
    int baselineHumanity,
    int baselineWillpower,
    List<PriorityAllocation> attributePriorities,
    List<PriorityAllocation> abilityPriorities,
    PoolStatus disciplines,
    PoolStatus backgrounds,
    PoolStatus virtues,
    FreebieBreakdown freebies,
    int totalXp,
    List<ValidationIssue> issues
) {
    public record PriorityAllocation(String groupId, int spent, int target, String rank) {}

    public record PoolStatus(int spent, int allowed, int overage) {}

    public record FreebieBreakdown(
        int baseBudget,
        int flawBonus,
        int flawBonusRaw,
        int meritCost,
        int spentOnTraits,
        int totalSpent,
        int totalBudget,
        int remaining
    ) {}

    public record ValidationIssue(String severity, String code, String messageKey, Map<String, Object> params) {}
}
