package io.github.spechurkin.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * Atomic patch operation sent from the UI to Java CharacterWorkspace.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TraitPatch(
        String kind,
        String key,
        String stringValue,
        Integer intValue,
        List<CharacterDocument.NamedTrait> namedList,
        List<CharacterDocument.CostedTrait> costedList,
        List<String> stringList,
        List<CharacterDocument.NamedTrait> baseNamedList,
        List<CharacterDocument.CostedTrait> baseCostedList,
        boolean forceListConflict,
        boolean acceptRemoteListConflict,
        String baseStringValue,
        Integer baseIntValue,
        String generationFlawId,
        Map<String, String> baseVirtueKinds,
        List<CharacterDetails.RitualEntry> ritualList,
        List<CharacterDetails.RitualEntry> baseRitualList,
        List<CharacterDetails.CombatEntry> combatList,
        List<CharacterDetails.CombatEntry> baseCombatList
) {

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList,
            List<CharacterDocument.NamedTrait> baseNamedList,
            List<CharacterDocument.CostedTrait> baseCostedList, boolean forceListConflict,
            boolean acceptRemoteListConflict, String baseStringValue, Integer baseIntValue,
            String generationFlawId, Map<String, String> baseVirtueKinds) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                baseNamedList, baseCostedList, forceListConflict, acceptRemoteListConflict,
                baseStringValue, baseIntValue, generationFlawId, baseVirtueKinds,
                null, null, null, null);
    }

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList,
            List<CharacterDocument.NamedTrait> baseNamedList,
            List<CharacterDocument.CostedTrait> baseCostedList, boolean forceListConflict,
            boolean acceptRemoteListConflict, String baseStringValue, Integer baseIntValue,
            String generationFlawId) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                baseNamedList, baseCostedList, forceListConflict, acceptRemoteListConflict,
                baseStringValue, baseIntValue, generationFlawId, null);
    }

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList,
            List<CharacterDocument.NamedTrait> baseNamedList,
            List<CharacterDocument.CostedTrait> baseCostedList, boolean forceListConflict,
            boolean acceptRemoteListConflict) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                baseNamedList, baseCostedList, forceListConflict, acceptRemoteListConflict,
                null, null, null);
    }

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                null, null, false, false);
    }

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList,
            List<CharacterDocument.NamedTrait> baseNamedList,
            List<CharacterDocument.CostedTrait> baseCostedList) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                baseNamedList, baseCostedList, false, false);
    }

    public TraitPatch(String kind, String key, String stringValue, Integer intValue,
            List<CharacterDocument.NamedTrait> namedList,
            List<CharacterDocument.CostedTrait> costedList, List<String> stringList,
            List<CharacterDocument.NamedTrait> baseNamedList,
            List<CharacterDocument.CostedTrait> baseCostedList, boolean forceListConflict) {
        this(kind, key, stringValue, intValue, namedList, costedList, stringList,
                baseNamedList, baseCostedList, forceListConflict, false);
    }
}
