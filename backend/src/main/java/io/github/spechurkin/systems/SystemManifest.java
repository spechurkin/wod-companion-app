package io.github.spechurkin.systems;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SystemManifest(
    int manifestVersion,
    String id,
    String edition,
    String gameLine,
    String titleKey,
    String skinId,
    String rulesCalculatorId,
    InteropProfile interopProfile,
    Limits limits,
    Map<String, List<String>> dictionaries,
    CreationRules creationRules,
    List<SectionDef> sections
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InteropProfile(String vtmclSystemKey, boolean preserveUnknownFields) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Limits(int defaultTraitMax, boolean generationScaledMax) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CreationRules(
        List<Integer> attributePriorities,
        List<Integer> abilityPriorities,
        int baseAttributeValue,
        int initialAbilityCap,
        int freebiePoints,
        int maxFlawBonus,
        Map<String, Integer> pools,
        Map<String, Integer> freebieCosts
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SectionDef(
        String id,
        String layout,
        String titleKey,
        List<FieldDef> fields,
        List<GroupDef> groups
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FieldDef(
        String id,
        String type,
        String labelKey,
        String dictionaryRef,
        Integer min,
        Integer max,
        Integer defaultValue,
        Boolean bearingSupport,
        Integer permanentMax,
        Integer temporaryMax,
        String maxFromRule,
        String perTurnFromRule,
        List<String> states,
        String vtmclPath
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GroupDef(
        String id,
        String titleKey,
        String itemType,
        int min,
        int max,
        boolean supportsSpecialty,
        boolean allowCustomEntries,
        boolean allowAlternateNames,
        String dictionaryRef,
        List<String> items
    ) {}

    public record SystemSummary(String id, String titleKey, String skinId, String edition, String gameLine) {}

    public SystemSummary toSummary() {
        return new SystemSummary(id, titleKey, skinId, edition, gameLine);
    }
}
