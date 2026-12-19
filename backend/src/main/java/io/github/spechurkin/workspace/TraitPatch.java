package io.github.spechurkin.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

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
    List<String> stringList
) {}
