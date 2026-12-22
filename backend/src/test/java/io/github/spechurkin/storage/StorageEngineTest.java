package io.github.spechurkin.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterWorkspace;
import io.github.spechurkin.workspace.TraitPatch;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageEngineTest {

    @TempDir
    Path tempDir;

    @Test
    void guardedPortraitEditsDetectConcurrentChangesAndAllowSafeRetries() {
        Path database = tempDir.resolve("portrait-conflict.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            var media = new io.github.spechurkin.media.MediaStore(
                    tempDir.resolve("portrait-conflict/blobs"), first);
            var initial = media.storeBytes("image/png", new byte[]{1, 2, 3});
            var remote = media.storeBytes("image/png", new byte[]{4, 5, 6});
            String id = one.create("vtm-v20", "Test").character().id();
            var saved = one.setPortrait(id, initial, "a", true, null, false, false);
            assertEquals(saved.revision(),
                    one.setPortrait(id, initial, "a", true, null, false, false).revision());
            var base = new CharacterWorkspace.PortraitIdentity(initial.assetId(), initial.sha256(),
                    null);
            two.setPortrait(id, remote, "b");
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> one.setPortrait(id, null, "a", true, base, false, false)).getMessage());
            assertEquals(remote,
                    one.setPortrait(id, null, "a", true, base, false, true).character().portrait());
            assertEquals(remote, two.load(id).orElseThrow().character().portrait());
            assertNull(
                    one.setPortrait(id, null, "a", true, base, true, false).character().portrait());
        }
    }

    @Test
    void concurrentCostAndDetailEditsRequireAChoice() {
        Path database = tempDir.resolve("costed-detail-conflict.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Test").character().id();
            var base = new CharacterDocument.CostedTrait("m", "Language", 1, "Французский");
            one.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(base), null)));
            var remote = new CharacterDocument.CostedTrait("m", "Language", 1, "Немецкий");
            var local = new CharacterDocument.CostedTrait("m", "Language", 2, "Французский");
            one.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(remote), null, null, List.of(base))));
            var conflict = new TraitPatch("merits", null, null, null,
                    null, List.of(local), null, null, List.of(base));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(conflict))).getMessage());
            assertEquals(remote, two.load(id).orElseThrow().character().merits().getFirst());
        }
    }

    @Test
    void changingVirtuesInvalidatesAndUndoRestoresTheStartingAllocation() {
        try (var storage = new StorageEngine(tempDir.resolve("initial-virtues-edit.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            workspace.applyPatches(id, List.of(
                            new TraitPatch("virtue", "conscience", null, 5, null, null, null),
                            new TraitPatch("virtue", "self_control", null, 5, null, null, null),
                            new TraitPatch("initialVirtue", "conscience", null, 4, null, null,
                                    null),
                            new TraitPatch("initialVirtue", "self_control", null, 5, null, null,
                                    null),
                            new TraitPatch("initialVirtue", "courage", null, 1, null, null, null)),
                    "session");
            var reduced = workspace.applyPatches(id, List.of(
                    new TraitPatch("virtue", "conscience", null, 3, null, null, null)), "session");
            assertEquals(4, reduced.character().initialVirtues().get("conscience"));
            assertTrue(reduced.report().issues().stream()
                    .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
            var undone = workspace.changeHistory(id, "session", "undo-virtue-change", false);
            assertEquals(4, undone.character().initialVirtues().get("conscience"));
            assertEquals(9, undone.report().baselineHumanity());
            assertFalse(undone.report().issues().stream()
                    .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
        }
    }

    @Test
    void conflictingInitialVirtueEditsDoNotOverwriteEachOther() throws Exception {
        Path database = tempDir.resolve("initial-virtues-conflict.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Test").character().id();
            var mapper = new ObjectMapper();
            var firstEdit = mapper.readValue("""
                    {"kind":"initialVirtue","key":"conscience","intValue":3,"baseIntValue":-1}
                    """, TraitPatch.class);
            var secondEdit = mapper.readValue("""
                    {"kind":"initialVirtue","key":"conscience","intValue":4,"baseIntValue":-1}
                    """, TraitPatch.class);
            one.applyPatches(id, List.of(firstEdit));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(secondEdit))).getMessage());
            assertEquals(3,
                    two.load(id).orElseThrow().character().initialVirtues().get("conscience"));
        }
    }

    @Test
    void generationFlawAndConcurrentManualFlawAreBothPreserved() {
        Path database = tempDir.resolve("generation-concurrent-flaw.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            for (boolean generationFirst : List.of(true, false)) {
                String id = one.create("vtm-v20", "Test").character().id();
                var manual = new CharacterDocument.CostedTrait("manual", "Bad Sight", 1);
                var addFlaw = new TraitPatch("flaws", null, null, null,
                        null, List.of(manual), null, null, List.of());
                var generation = new TraitPatch("meta", "generation", null, 14, null, null, null);
                if (generationFirst) {
                    one.applyPatches(id, List.of(generation));
                    two.applyPatches(id, List.of(addFlaw));
                } else {
                    two.applyPatches(id, List.of(addFlaw));
                    one.applyPatches(id, List.of(generation));
                }
                var saved = one.load(id).orElseThrow();
                assertEquals(14, saved.character().generation());
                assertEquals(2, saved.character().flaws().size());
                assertTrue(saved.character().flaws().contains(manual));
                assertEquals(3, saved.report().freebies().flawBonus());
                assertEquals(18, saved.report().freebies().remaining());
            }
        }
    }

    @Test
    void generationFlawBonusCountsOnlyOneMatchingRulebookCost() {
        try (var storage = new StorageEngine(
                tempDir.resolve("generation-flaw-duplicates.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            workspace.applyPatches(id,
                    List.of(new TraitPatch("meta", "generation", null, 14, null, null, null)));
            var flaws = List.of(
                    new CharacterDocument.CostedTrait("first", "Четырнадцатое поколение", 1),
                    new CharacterDocument.CostedTrait("duplicate", "Fourteenth Generation", 2),
                    new CharacterDocument.CostedTrait("wrong", "Fifteenth Generation", 4),
                    new CharacterDocument.CostedTrait("other", "Other", 3));
            var report = workspace.applyPatches(id, List.of(
                    new TraitPatch("flaws", null, null, null, null, flaws, null))).report();
            assertEquals(5, report.freebies().flawBonusRaw());
            assertTrue(report.issues().stream()
                    .anyMatch(i -> "GENERATION_FLAW_DUPLICATE".equals(i.code())));
            assertTrue(report.issues().stream()
                    .anyMatch(i -> "GENERATION_FLAW_COST".equals(i.code())));
            assertTrue(report.issues().stream()
                    .anyMatch(i -> "GENERATION_FLAW_MISMATCH".equals(i.code())));
            assertEquals(flaws, workspace.load(id).orElseThrow().character().flaws());
            var fifteen = workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null)));
            assertEquals(7, fifteen.report().freebies().flawBonusRaw());
            assertFalse(fifteen.report().issues().stream()
                    .anyMatch(i -> "GENERATION_FLAW_DUPLICATE".equals(i.code())));
        }
    }

    @Test
    void pathVirtuesApplyAtomicallyAndDetectConcurrentPathChanges() throws Exception {
        Path database = tempDir.resolve("path-virtues-concurrent.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Test").character().id();
            one.applyPatches(id,
                    List.of(new TraitPatch("pathName", null, "Path of Caine", null, null, null,
                            null)));
            var mapper = new ObjectMapper();
            var patch = mapper.readValue("""
                    {"kind":"applyPathVirtues","stringValue":"Path of Caine",
                     "baseVirtueKinds":{"conscience":"conscience","self_control":"self_control"}}
                    """, TraitPatch.class);
            var applied = one.applyPatches(id, List.of(patch), "session");
            assertEquals(Map.of("conscience", "conviction", "self_control", "instinct"),
                    applied.character().virtueKinds());
            assertEquals(Map.of(), one.changeHistory(id, "session", "undo-path-virtues", false)
                    .character().virtueKinds());

            two.applyPatches(id,
                    List.of(new TraitPatch("pathName", null, "Path of Blood", null, null, null,
                            null)));
            assertThrows(IllegalArgumentException.class,
                    () -> one.applyPatches(id, List.of(patch), "session"));
            assertEquals("Path of Blood", two.load(id).orElseThrow().character().pathName());
            assertEquals(Map.of(), two.load(id).orElseThrow().character().virtueKinds());
            var keepRemote = mapper.readValue("""
                    {"kind":"applyPathVirtues","stringValue":"Path of Caine",
                     "acceptRemoteListConflict":true,
                     "baseVirtueKinds":{"conscience":"conscience","self_control":"self_control"}}
                    """, TraitPatch.class);
            assertEquals("Path of Blood",
                    one.applyPatches(id, List.of(keepRemote)).character().pathName());
            var force = mapper.readValue("""
                    {"kind":"applyPathVirtues","stringValue":"Path of Caine",
                     "forceListConflict":true,
                     "baseVirtueKinds":{"conscience":"conscience","self_control":"self_control"}}
                    """, TraitPatch.class);
            var forced = one.applyPatches(id, List.of(force));
            assertEquals("Path of Caine", forced.character().pathName());
            assertEquals(applied.character().virtueKinds(), forced.character().virtueKinds());
        }
    }

    @Test
    void knownPathVirtuesWarnOnMismatchAndUnknownPathsRemainEditable() {
        try (var storage = new StorageEngine(tempDir.resolve("path-virtues.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var caine = workspace.applyPatches(id, List.of(
                    new TraitPatch("pathName", null, "Путь Каина", null, null, null, null)));
            assertEquals(Map.of("conscience", "conviction", "self_control", "instinct"),
                    caine.report().pathVirtues());
            assertTrue(caine.report().issues().stream()
                    .anyMatch(i -> "PATH_VIRTUES_MISMATCH".equals(i.code())));
            var corrected = workspace.applyPatches(id, List.of(
                    new TraitPatch("virtueKind", "conscience", "conviction", null, null, null,
                            null),
                    new TraitPatch("virtueKind", "self_control", "instinct", null, null, null,
                            null)));
            assertFalse(corrected.report().issues().stream()
                    .anyMatch(i -> "PATH_VIRTUES_MISMATCH".equals(i.code())));
            var harmony = workspace.applyPatches(id, List.of(
                    new TraitPatch("pathName", null, "Path of Harmony", null, null, null, null)));
            assertEquals(Map.of("conscience", "conscience", "self_control", "instinct"),
                    harmony.report().pathVirtues());
            var unknown = workspace.applyPatches(id, List.of(
                    new TraitPatch("pathName", null, "A custom path", null, null, null, null)));
            assertTrue(unknown.report().pathVirtues().isEmpty());
            assertFalse(unknown.report().issues().stream()
                    .anyMatch(i -> "PATH_VIRTUES_MISMATCH".equals(i.code())));
            assertEquals(corrected.character().virtueKinds(), unknown.character().virtueKinds());
        }
    }

    @Test
    void alternateVirtuesConsumeStartingPointsAndSurviveUndoAndInterop() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("alternate-virtues.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var selected = workspace.applyPatches(id, List.of(
                            new TraitPatch("virtueKind", "conscience", "conviction", null, null,
                                    null,
                                    null),
                            new TraitPatch("virtueKind", "self_control", "instinct", null, null,
                                    null,
                                    null),
                            new TraitPatch("pathName", null, "Path of Caine", null, null, null,
                                    null)),
                    "session");
            assertEquals(2, selected.report().virtues().spent());
            assertTrue(selected.report().issues().stream()
                    .anyMatch(i -> "STARTING_PATH_WILLPOWER".equals(i.code())));
            assertEquals(Map.of("conscience", "conviction", "self_control", "instinct"),
                    workspace.load(id).orElseThrow().character().virtueKinds());

            var reduced = workspace.applyPatches(id, List.of(
                    new TraitPatch("virtue", "conscience", null, 0, null, null, null)), "session");
            assertEquals(1, reduced.report().virtues().spent());
            assertEquals(1, reduced.report().baselineHumanity());
            assertTrue(reduced.report().issues().stream()
                    .anyMatch(i -> "TRAIT_MINIMUM".equals(i.code())));
            var undo = workspace.changeHistory(id, "session", "undo-virtue", false);
            assertEquals(1, undo.character().virtues().get("conscience"));

            var raised = workspace.applyPatches(id, List.of(
                    new TraitPatch("virtue", "conscience", null, 4, null, null, null),
                    new TraitPatch("virtue", "self_control", null, 4, null, null, null),
                    new TraitPatch("humanity", null, null, 6, null, null, null)), "session");
            assertEquals(5, raised.report().baselineHumanity());
            assertTrue(raised.report().issues().stream()
                    .anyMatch(i -> "STARTING_PATH_CAP".equals(i.code())));
            var codec = new InteropCodec(new SystemRegistry(), null);
            var imported = codec.importJson(codec.exportJson(raised.character(), false));
            assertEquals(raised.character().virtueKinds(), imported.virtueKinds());
            assertEquals(raised.report().virtues().spent(),
                    VampireV20Rules.evaluate(imported, new SystemRegistry().require("vtm-v20"))
                            .virtues().spent());
        }
    }

    @Test
    void mergesConcurrentDisciplineRatingAndAffiliationEdits() {
        Path database = tempDir.resolve("discipline-affiliation.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Test").character().id();
            var original = new CharacterDocument.NamedTrait("d", "Auspex", 1, "");
            one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(original), null, null)));
            var rating = new CharacterDocument.NamedTrait("d", "Auspex", 2, "");
            var affiliation = new CharacterDocument.NamedTrait("d", "Auspex", 1, "", null, true);
            one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(rating), null, null, List.of(original), null)));
            var merged = two.applyPatches(id,
                            List.of(new TraitPatch("disciplines", null, null, null,
                                    List.of(affiliation), null, null, List.of(original), null)))
                    .character();
            assertEquals(2, merged.disciplines().getFirst().value());
            assertEquals(Boolean.TRUE, merged.disciplines().getFirst().clanDiscipline());
        }
    }

    @Test
    void conflictingDisciplineNameAndAffiliationRemainTogether() {
        Path database = tempDir.resolve("discipline-identity.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Test").character().id();
            var original = new CharacterDocument.NamedTrait("d", "Fortitude", 1, "");
            one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(original), null, null)));
            var renamed = new CharacterDocument.NamedTrait("d", "Auspex", 2, "");
            var affiliation = new CharacterDocument.NamedTrait("d", "Fortitude", 1, "", null, true);
            one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(affiliation), null, null, List.of(original), null)));
            var stale = new TraitPatch("disciplines", null, null, null,
                    List.of(renamed), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(stale))).getMessage());
            var accepted = two.applyPatches(id, List.of(
                    new TraitPatch("disciplines", null, null, null, List.of(renamed), null, null,
                            List.of(original), null, false, true))).character();
            assertEquals(affiliation, accepted.disciplines().getFirst());
            var forced = two.applyPatches(id,
                            List.of(new TraitPatch("disciplines", null, null, null,
                                    List.of(renamed), null, null, List.of(original), null, true)))
                    .character();
            assertEquals(renamed, forced.disciplines().getFirst());

            String otherId = one.create("vtm-v20", "Other").character().id();
            one.applyPatches(otherId, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(original), null, null)));
            one.applyPatches(otherId, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(renamed), null, null, List.of(original), null)));
            var staleAffiliation = new TraitPatch("disciplines", null, null, null,
                    List.of(affiliation), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(otherId, List.of(staleAffiliation))).getMessage());
            var remote = two.applyPatches(otherId,
                    List.of(new TraitPatch("disciplines", null, null, null,
                            List.of(affiliation), null, null, List.of(original), null, false,
                            true))).character();
            assertEquals(renamed, remote.disciplines().getFirst());
        }
    }

    @Test
    void conflictingDisciplineNameAndRatingRequireAChoice() {
        Path database = tempDir.resolve("discipline-rating-conflict.sqlite");
        try (var first = new StorageEngine(database); var second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            for (boolean renameFirst : List.of(true, false)) {
                String id = one.create("vtm-v20", "Test").character().id();
                var original = new CharacterDocument.NamedTrait("d", "Fortitude", 1, "");
                var renamed = new CharacterDocument.NamedTrait("d", "Auspex", 1, "");
                var increased = new CharacterDocument.NamedTrait("d", "Fortitude", 2, "");
                var remote = renameFirst ? renamed : increased;
                var local = renameFirst ? increased : renamed;
                one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                        List.of(original), null, null)));
                one.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                        List.of(remote), null, null, List.of(original), null)));
                var stale = new TraitPatch("disciplines", null, null, null,
                        List.of(local), null, null, List.of(original), null);
                assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                        () -> two.applyPatches(id, List.of(stale))).getMessage());
                var accepted = two.applyPatches(id,
                        List.of(new TraitPatch("disciplines", null, null,
                                null, List.of(local), null, null, List.of(original), null, false,
                                true)));
                assertEquals(remote, accepted.character().disciplines().getFirst());
                var forced = two.applyPatches(id, List.of(new TraitPatch("disciplines", null, null,
                        null, List.of(local), null, null, List.of(original), null, true)));
                assertEquals(local, forced.character().disciplines().getFirst());
            }
        }
    }

    @Test
    void customAbilityRenameConflictsWithCategoryChange() {
        try (var storage = new StorageEngine(tempDir.resolve("ability-identity.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var original = new CharacterDocument.NamedTrait("a", "Dance", 1, "", "talents", null);
            var renamed = new CharacterDocument.NamedTrait("a", "Archery", 1, "", "talents", null);
            var recategorized = new CharacterDocument.NamedTrait("a", "Dance", 1, "", "skills",
                    null);
            workspace.applyPatches(id, List.of(new TraitPatch("customAbilities", null, null, null,
                    List.of(original), null, null)));
            workspace.applyPatches(id, List.of(new TraitPatch("customAbilities", null, null, null,
                    List.of(renamed), null, null, List.of(original), null)));
            var stale = new TraitPatch("customAbilities", null, null, null,
                    List.of(recategorized), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(id, List.of(stale))).getMessage());
            var accepted = workspace.applyPatches(id,
                    List.of(new TraitPatch("customAbilities", null,
                            null, null, List.of(recategorized), null, null, List.of(original), null,
                            false, true)));
            assertEquals(renamed, accepted.character().customAbilities().getFirst());
        }
    }

    @Test
    void generationPatchKeepsItsClientIdentifierAcrossRetries() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("generation-retry.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var patch = new ObjectMapper().readValue("""
                    {"kind":"meta","key":"generation","intValue":14,"baseIntValue":13,
                     "generationFlawId":"generation-flaw-client-1"}
                    """, TraitPatch.class);
            var first = workspace.applyPatches(id, List.of(patch));
            assertEquals("generation-flaw-client-1", first.character().flaws().getFirst().id());
            var retry = workspace.applyPatches(id, List.of(patch));
            assertEquals(first.revision(), retry.revision());
            assertEquals(first.character().flaws(), retry.character().flaws());
        }
    }

    @Test
    void generationChangesKeepTheMatchingFlawAndItsFreebieBonusInSync() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("generation-flaw.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var unrelated = new CharacterDocument.CostedTrait("generation-flaw-14", "Other", 1);
            workspace.applyPatches(id, List.of(new TraitPatch("flaws", null, null, null, null,
                    List.of(unrelated), null)), "session");
            var fourteen = workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 14, null, null, null)), "session");
            assertEquals(2, fourteen.character().flaws().size());
            assertTrue(fourteen.character().flaws().getLast().id().startsWith("generation-flaw-"));
            assertNotEquals(unrelated.id(), fourteen.character().flaws().getLast().id());
            assertEquals(2, fourteen.character().flaws().getLast().cost());
            assertEquals(3, fourteen.report().freebies().flawBonus());
            assertEquals(18, fourteen.report().freebies().remaining());

            var fifteen = workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null)), "session");
            assertEquals(unrelated, fifteen.character().flaws().getFirst());
            assertEquals("Пятнадцатое поколение", fifteen.character().flaws().getLast().name());
            assertEquals(4, fifteen.character().flaws().getLast().cost());
            assertEquals(5, fifteen.report().freebies().flawBonus());
            assertEquals(20, fifteen.report().freebies().remaining());
            assertEquals(fifteen.character().flaws(),
                    workspace.load(id).orElseThrow().character().flaws());
            var codec = new InteropCodec(new SystemRegistry(), null);
            var imported = codec.importJson(codec.exportJson(fifteen.character(), false));
            assertEquals(15, imported.generation());
            assertTrue(imported.flaws().stream().anyMatch(flaw ->
                    "Пятнадцатое поколение".equals(flaw.name()) && flaw.cost() == 4));
            assertEquals(5, workspace.save(imported).report().freebies().flawBonus());

            var undone = workspace.changeHistory(id, "session", "undo-generation", false);
            assertEquals(fourteen.character().flaws(), undone.character().flaws());
            assertEquals(14, undone.character().generation());
            var redone = workspace.changeHistory(id, "session", "redo-generation", true);
            assertEquals(fifteen.character().flaws(), redone.character().flaws());
            var thirteen = workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 13, null, null, null)), "session");
            assertEquals(List.of(unrelated), thirteen.character().flaws());
            assertEquals(1, thirteen.report().freebies().flawBonus());
        }
    }

    @Test
    void generationChangesReuseAnExistingFlawAndCorrectItsCost() {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("existing-generation-flaw.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var existing = new CharacterDocument.CostedTrait(
                    "existing", " FOURTEENTH generation ", 1, "Особенность крови с ё");
            workspace.applyPatches(id, List.of(new TraitPatch("flaws", null, null, null, null,
                    List.of(existing), null)));
            var changed = workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 14, null, null, null)));
            assertEquals(List.of(new CharacterDocument.CostedTrait("existing", existing.name(), 2,
                            existing.detail())),
                    changed.character().flaws());
            assertEquals(2, changed.report().freebies().flawBonus());
            var codec = new InteropCodec(new SystemRegistry(), null);
            var imported = codec.importJson(codec.exportJson(changed.character(), false));
            assertEquals(existing.detail(), imported.flaws().getFirst().detail());
            assertEquals(2, workspace.save(imported).report().freebies().flawBonus());
        }
    }

    @Test
    void appearanceCanBeZeroAndClanWarningsDoNotChangeTheSheet() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("appearance.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            for (String clan : List.of("Nosferatu", "Носферату", "Nosferatu Antitribu",
                    "Антитрибу Носферату", "Samedi", "Самеди", "Gargoyles", "Горгульи", "Горгулья",
                    "Harbingers of Skulls", "Предвестники Черепов")) {
                var state = workspace.applyPatches(id, List.of(
                        new TraitPatch("meta", "clan", clan, null, null, null, null)));
                assertEquals(1, state.character().attributes().get("appearance"));
                assertTrue(state.report().issues().stream()
                        .anyMatch(issue -> "APPEARANCE_ZERO".equals(issue.code())));
            }
            var changed = workspace.applyPatches(id, List.of(
                    new TraitPatch("attribute", "appearance", null, 0, null, null, null),
                    new TraitPatch("attribute", "strength", null, 0, null, null, null)));
            assertEquals(0, changed.character().attributes().get("appearance"));
            assertEquals(1, changed.character().attributes().get("strength"));
            assertEquals(0, changed.report().attributeMinimums().get("appearance"));
            assertFalse(changed.report().issues().stream()
                    .anyMatch(issue -> "APPEARANCE_ZERO".equals(issue.code())));
            assertEquals(0,
                    workspace.load(id).orElseThrow().character().attributes().get("appearance"));
        }
    }

    @Test
    void simultaneousFirstLaunchesShareOneMigration() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int round = 0; round < 5; round++) {
                Path database = tempDir.resolve("first-launch-" + round + ".sqlite");
                CountDownLatch start = new CountDownLatch(1);
                var requests = new ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < 4; i++) {
                    requests.add(executor.submit(() -> {
                        start.await();
                        try (StorageEngine storage = new StorageEngine(database)) {
                            return storage.listCharacters().size();
                        }
                    }));
                }
                start.countDown();
                for (var request : requests) {
                    assertEquals(0, request.get());
                }
                try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
                        var statement = connection.createStatement();
                        var rows = statement.executeQuery(
                                "SELECT COUNT(*) FROM schema_migrations")) {
                    assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1));
                }
            }
        }
    }

    @Test
    void upsertsIncrementsRevisionAndSoftDeletes() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("test.sqlite"))) {
            var created = storage.upsertCharacter("c1", "vtm-v20", "Lucian", "Alex", "Chicago",
                    null, "{}", 1, "LOCAL");
            assertEquals(1, created.revision());

            var updated = storage.upsertCharacter("c1", "vtm-v20", "Lucian V.", "Alex", "Chicago",
                    null, "{\"a\":1}", 1, "DIRTY");
            assertEquals(2, updated.revision());
            assertEquals("Lucian V.", storage.findCharacter("c1").orElseThrow().name());
            assertEquals(1, storage.listCharacters().size());

            assertTrue(storage.softDeleteCharacter("c1"));
            assertFalse(storage.softDeleteCharacter("c1"));
            assertTrue(storage.findCharacter("c1").isEmpty());
            assertEquals(0, storage.listCharacters().size());
            assertThrows(IllegalStateException.class, () -> storage.upsertCharacter(
                    "c1", "vtm-v20", "Stale", "", "", null, "{}", 1, "DIRTY"));
            try (var connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + tempDir.resolve("test.sqlite"));
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery(
                            "SELECT revision, created_at, deleted_at FROM characters "
                                    + "WHERE id = 'c1'")) {
                assertTrue(rows.next());
                assertEquals(3, rows.getInt("revision"));
                assertEquals(created.createdAt(), rows.getString("created_at"));
                assertNotNull(rows.getString("deleted_at"));
            }
            assertTrue(storage.findCharacter("c1").isEmpty());
            assertEquals(0, storage.listCharacters().size());
        }
    }

    @Test
    void staleUpdateFromAnotherInstanceCannotOverwriteOrRestoreACharacter() {
        Path database = tempDir.resolve("concurrent.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var original = first.upsertCharacter("c1", "vtm-v20", "Original", "", "",
                    null, "{}", 1, "LOCAL");
            var updated = second.upsertCharacter("c1", "vtm-v20", "Updated", "", "",
                    null, "{\"new\":true}", 1, "DIRTY");
            assertEquals(2, updated.revision());
            assertTrue(first.updateCharacterIfCurrent(original).isEmpty());
            assertEquals("Updated", first.findCharacter("c1").orElseThrow().name());
            assertTrue(second.softDeleteCharacter("c1"));
            assertTrue(first.updateCharacterIfCurrent(updated).isEmpty());
            assertTrue(first.findCharacter("c1").isEmpty());
        }
    }

    @Test
    void simultaneousPatchesFromDifferentInstancesPreserveBothFields() throws Exception {
        Path database = tempDir.resolve("concurrent-patches.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database);
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            for (int i = 0; i < 10; i++) {
                String value = Integer.toString(i);
                CountDownLatch start = new CountDownLatch(1);
                var name = executor.submit(() -> {
                    start.await();
                    return one.applyPatches(id, List.of(
                            new TraitPatch("meta", "name", value, null, null, null, null)));
                });
                var player = executor.submit(() -> {
                    start.await();
                    return two.applyPatches(id, List.of(
                            new TraitPatch("meta", "player", value, null, null, null, null)));
                });
                start.countDown();
                name.get();
                player.get();
                var current = one.load(id).orElseThrow().character();
                assertEquals(value, current.name());
                assertEquals(value, current.player());
            }
        }
    }

    @Test
    void healthSlotPatchesPreserveChangesFromAnotherInstance() {
        Path database = tempDir.resolve("health-slots.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            one.applyPatches(id, List.of(
                    new TraitPatch("healthSlot", null, "bashing", 0, null, null, null)));
            two.applyPatches(id, List.of(
                    new TraitPatch("healthSlot", null, "lethal", 1, null, null, null)));
            assertEquals(List.of("bashing", "lethal"),
                    one.load(id).orElseThrow().character().health().subList(0, 2));
            two.applyPatches(id, List.of(
                    new TraitPatch("healthSlot", null, null, 2, null, null, null),
                    new TraitPatch("healthSlot", null, "lethal", 8, null, null, null)));
            assertEquals("none", one.load(id).orElseThrow().character().health().get(2));
            assertEquals(7, one.load(id).orElseThrow().character().health().size());
        }
    }

    @Test
    void hugeSizeAddsAnExtraHealthLevelAndPreservesDamageWhenTheMeritIsRemoved() {
        try (var storage = new StorageEngine(tempDir.resolve("huge-size.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            var merit = new CharacterDocument.CostedTrait("m", "Гигант", 4);
            var added = workspace.applyPatches(id, List.of(
                    new TraitPatch("merits", null, null, null, null, List.of(merit), null)));
            assertTrue(added.report().extraBruisedHealth());
            var damaged = workspace.applyPatches(id, List.of(
                    new TraitPatch("healthSlot", null, "aggravated", 7, null, null, null)));
            assertEquals("aggravated", damaged.character().health().get(7));
            var legacy = workspace.applyPatches(id,
                    List.of(new TraitPatch("health", null, null, null,
                            null, null,
                            List.of("bashing", "none", "none", "none", "none", "none", "none"))));
            assertEquals("aggravated", legacy.character().health().get(7));
            var removed = workspace.applyPatches(id, List.of(
                    new TraitPatch("merits", null, null, null, null, List.of(), null)));
            assertFalse(removed.report().extraBruisedHealth());
            assertTrue(removed.report().issues().stream()
                    .anyMatch(issue -> "EXTRA_HEALTH_WITHOUT_MERIT".equals(issue.code())));
            assertEquals("aggravated",
                    workspace.load(id).orElseThrow().character().health().get(7));
            var healed = workspace.applyPatches(id, List.of(
                    new TraitPatch("healthSlot", null, "none", 7, null, null, null)));
            assertFalse(healed.report().issues().stream()
                    .anyMatch(issue -> "EXTRA_HEALTH_WITHOUT_MERIT".equals(issue.code())));
        }
    }

    @Test
    void staleListEditsPreserveIndependentChanges() {
        Path database = tempDir.resolve("list-edits.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            var original = new CharacterDocument.NamedTrait("d1", "Original", 1, "");
            one.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(original), null, null)));
            var renamed = new CharacterDocument.NamedTrait("d1", "Renamed", 1, "");
            var added = new CharacterDocument.NamedTrait("d2", "Added", 2, "");
            one.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(renamed, added), null, null, List.of(original), null)));
            var increased = new CharacterDocument.NamedTrait("d1", "Original", 3, "");
            var staleIncrease = new TraitPatch("backgrounds", null, null, null,
                    List.of(increased), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(staleIncrease))).getMessage());
            two.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(increased), null, null, List.of(original), null, false, true)));
            assertEquals(List.of(renamed, added),
                    one.load(id).orElseThrow().character().backgrounds());
            two.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(increased), null, null, List.of(original), null, true)));
            assertEquals(List.of(increased, added),
                    one.load(id).orElseThrow().character().backgrounds());
            var staleDelete = new TraitPatch("backgrounds", null, null, null,
                    List.of(), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(staleDelete))).getMessage());
            assertEquals(2, one.load(id).orElseThrow().character().backgrounds().size());
            two.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(), null, null, List.of(original), null, true)));
            assertEquals(List.of(added), one.load(id).orElseThrow().character().backgrounds());
            var staleEdit = new TraitPatch("backgrounds", null, null, null,
                    List.of(increased), null, null, List.of(original), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(staleEdit))).getMessage());
            assertEquals(List.of(added), one.load(id).orElseThrow().character().backgrounds());
            two.applyPatches(id, List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(increased), null, null, List.of(original), null, true)));
            assertEquals(List.of(added, increased),
                    one.load(id).orElseThrow().character().backgrounds());

            var merit = new CharacterDocument.CostedTrait("m1", "Old", 1);
            one.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(merit), null)));
            one.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(new CharacterDocument.CostedTrait("m1", "New", 1)), null,
                    null, List.of(merit))));
            var staleMerit = new TraitPatch("merits", null, null, null,
                    null, List.of(new CharacterDocument.CostedTrait("m1", "Old", 3)), null,
                    null, List.of(merit));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(staleMerit))).getMessage());
            assertEquals(List.of(new CharacterDocument.CostedTrait("m1", "New", 1)),
                    one.load(id).orElseThrow().character().merits());
        }
    }

    @Test
    void conflictingListFieldsRequireAChoiceAndKeepIndependentEdits() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("field-conflicts.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Original").character().id();
            var base = new CharacterDocument.NamedTrait("d1", "Old", 1, "");
            var remote = new CharacterDocument.NamedTrait("d1", "Remote", 1, "");
            var local = new CharacterDocument.NamedTrait("d1", "Local", 3, "");
            workspace.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(remote), null, null)));
            var conflict = new TraitPatch("disciplines", null, null, null,
                    List.of(local), null, null, List.of(base), null);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(id, List.of(conflict))).getMessage());
            assertEquals(List.of(remote),
                    workspace.load(id).orElseThrow().character().disciplines());
            workspace.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(local), null, null, List.of(base), null, false, true)));
            assertEquals(List.of(remote),
                    workspace.load(id).orElseThrow().character().disciplines());
            workspace.applyPatches(id, List.of(new TraitPatch("disciplines", null, null, null,
                    List.of(local), null, null, List.of(base), null, true, false)));
            assertEquals(List.of(local),
                    workspace.load(id).orElseThrow().character().disciplines());

            var meritBase = new CharacterDocument.CostedTrait("m1", "Merit", 1);
            var meritRemote = new CharacterDocument.CostedTrait("m1", "Merit", 2);
            var meritLocal = new CharacterDocument.CostedTrait("m1", "New merit", 3);
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(meritRemote), null)));
            var meritConflict = new TraitPatch("merits", null, null, null,
                    null, List.of(meritLocal), null, null, List.of(meritBase));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(id, List.of(meritConflict))).getMessage());
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(meritLocal), null, null, List.of(meritBase), false, true)));
            assertEquals(List.of(meritRemote),
                    workspace.load(id).orElseThrow().character().merits());
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(meritLocal), null, null, List.of(meritBase), true, false)));
            assertEquals(List.of(meritLocal),
                    workspace.load(id).orElseThrow().character().merits());
        }
    }

    @Test
    void mergesAnImportedAbilityCategoryWithIndependentEdits() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("ability-group.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Original").character().id();
            var base = new CharacterDocument.NamedTrait("foreign", "Dance", 2, "");
            var remote = new CharacterDocument.NamedTrait("foreign", "Dance", 3, "");
            var local = new CharacterDocument.NamedTrait("foreign", "Dance", 2, "", "skills");
            workspace.applyPatches(id, List.of(new TraitPatch("customAbilities", null, null, null,
                    List.of(remote), null, null)));
            workspace.applyPatches(id, List.of(new TraitPatch("customAbilities", null, null, null,
                    List.of(local), null, null, List.of(base), null)));
            assertEquals(
                    List.of(new CharacterDocument.NamedTrait("foreign", "Dance", 3, "", "skills")),
                    workspace.load(id).orElseThrow().character().customAbilities());
        }
    }

    @Test
    void mergesChangesToDifferentCostedEntries() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("costed-separate.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Original").character().id();
            var base = new CharacterDocument.CostedTrait("first", "Плохое зрение", 1);
            var updated = new CharacterDocument.CostedTrait("first", "Плохое зрение", 3);
            var added = new CharacterDocument.CostedTrait("second", "Тугоухость", 1);
            workspace.applyPatches(id, List.of(new TraitPatch("flaws", null, null, null,
                    null, List.of(base), null)));
            workspace.applyPatches(id, List.of(new TraitPatch("flaws", null, null, null,
                    null, List.of(updated), null, null, List.of(base))));
            workspace.applyPatches(id, List.of(new TraitPatch("flaws", null, null, null,
                    null, List.of(base, added), null, null, List.of(base))));
            assertEquals(List.of(updated, added),
                    workspace.load(id).orElseThrow().character().flaws());
        }
    }

    @Test
    void detectsConcurrentScalarEditsAndRespectsConflictDecisions() throws Exception {
        Path database = tempDir.resolve("scalar-conflicts.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var two = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            ObjectMapper mapper = new ObjectMapper();
            var localName = mapper.readValue("""
                    {"kind":"meta","key":"name","stringValue":"Local","baseStringValue":"Original"}
                    """, TraitPatch.class);
            var localStrength = mapper.readValue("""
                    {"kind":"attribute","key":"strength","intValue":3,"baseIntValue":1}
                    """, TraitPatch.class);
            one.applyPatches(id,
                    List.of(new TraitPatch("meta", "name", "Remote", null, null, null, null),
                            new TraitPatch("attribute", "strength", null, 2, null, null, null)));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(localName))).getMessage());
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(localStrength))).getMessage());
            var acceptRemote = mapper.readValue("""
                    {"kind":"meta","key":"name","stringValue":"Local","baseStringValue":"Original",
                     "acceptRemoteListConflict":true}
                    """, TraitPatch.class);
            two.applyPatches(id, List.of(acceptRemote));
            assertEquals("Remote", one.load(id).orElseThrow().character().name());
            var forceLocal = mapper.readValue("""
                    {"kind":"attribute","key":"strength","intValue":3,"baseIntValue":1,
                     "forceListConflict":true}
                    """, TraitPatch.class);
            two.applyPatches(id, List.of(forceLocal));
            assertEquals(3, one.load(id).orElseThrow().character().attributes().get("strength"));
            var staleHealth = mapper.readValue("""
                    {"kind":"healthSlot","intValue":0,"stringValue":"bashing",
                     "baseStringValue":"none"}
                    """, TraitPatch.class);
            one.applyPatches(id,
                    List.of(new TraitPatch("healthSlot", null, "lethal", 0, null, null, null)));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> two.applyPatches(id, List.of(staleHealth))).getMessage());
            var unchangedName = mapper.readValue("""
                    {"kind":"meta","key":"name","stringValue":"Original",
                     "baseStringValue":"Original"}
                    """, TraitPatch.class);
            two.applyPatches(id, List.of(unchangedName));
            assertEquals("Remote", one.load(id).orElseThrow().character().name());
        }
    }

    @Test
    void historyIsSessionScopedRetrySafeAndRejectsExternalChanges() throws Exception {
        Path database = tempDir.resolve("history.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var other = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            var edited = one.applyPatches(id, List.of(
                    new TraitPatch("meta", "name", "Edited", null, null, null, null)), "session-a");
            assertTrue(edited.canUndo());
            assertFalse(edited.canRedo());
            var undone = one.changeHistory(id, "session-a", "undo-1", false);
            assertEquals("Original", undone.character().name());
            assertFalse(undone.canUndo());
            assertTrue(undone.canRedo());
            assertEquals(undone.revision(),
                    one.changeHistory(id, "session-a", "undo-1", false).revision());
            var redone = one.changeHistory(id, "session-a", "redo-1", true);
            assertEquals("Edited", redone.character().name());
            assertTrue(redone.canUndo());
            assertFalse(one.load(id, "session-b").orElseThrow().canUndo());
            other.applyPatches(id, List.of(
                    new TraitPatch("meta", "player", "Remote", null, null, null, null)));
            assertEquals("HISTORY_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> one.changeHistory(id, "session-a", "undo-2", false)).getMessage());
            var latest = one.load(id, "session-a").orElseThrow();
            assertEquals("Edited", latest.character().name());
            assertEquals("Remote", latest.character().player());
            assertFalse(latest.canUndo());
        }
    }

    @Test
    void historyRestoresMultipleEditsAndDropsRedoAfterANewEdit() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("history-branch.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            var document = CharacterDocument.newVampireV20("history-id", "Original");
            document.extraFields().put("thirdParty", Map.of("nested", "preserved"));
            document.extraFields().put("Charsheet", Map.of(
                    "characterImage", "https://example.invalid/portrait.png", "extension",
                    "preserved"));
            workspace.save(document);
            var media = new io.github.spechurkin.media.MediaStore(
                    tempDir.resolve("history-media/blobs"), storage);
            var portrait = media.storeBytes("image/png", new byte[]{1, 2, 3});
            workspace.applyPatches(document.id(), List.of(
                    new TraitPatch("meta", "name", "Edited", null, null, null, null)), "session");
            workspace.setPortrait(document.id(), portrait, "session");
            var firstUndo = workspace.changeHistory(document.id(), "session", "u1", false);
            assertEquals("Edited", firstUndo.character().name());
            assertNull(firstUndo.character().portrait());
            assertEquals("https://example.invalid/portrait.png",
                    ((Map<?, ?>) firstUndo.character().extraFields().get("Charsheet")).get(
                            "characterImage"));
            var secondUndo = workspace.changeHistory(document.id(), "session", "u2", false);
            assertEquals("Original", secondUndo.character().name());
            assertEquals(Map.of("nested", "preserved"),
                    secondUndo.character().extraFields().get("thirdParty"));
            var redo = workspace.changeHistory(document.id(), "session", "r1", true);
            assertEquals("Edited", redo.character().name());
            assertTrue(redo.canRedo());
            var redoPortrait = workspace.changeHistory(document.id(), "session", "r2", true);
            assertEquals(portrait, redoPortrait.character().portrait());
            assertFalse(((Map<?, ?>) redoPortrait.character().extraFields().get("Charsheet"))
                    .containsKey("characterImage"));
            workspace.changeHistory(document.id(), "session", "u3", false);
            var changed = workspace.applyPatches(document.id(), List.of(
                    new TraitPatch("meta", "player", "Player", null, null, null, null)), "session");
            assertFalse(changed.canRedo());
            assertEquals("Player", changed.character().player());
        }
    }

    @Test
    void historyRetriesDoNotUndoAnAdditionalEditAfterAnExternalChange() throws Exception {
        Path database = tempDir.resolve("history-retry.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var other = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            one.applyPatches(id, List.of(
                    new TraitPatch("meta", "name", "First", null, null, null, null)), "a");
            one.applyPatches(id, List.of(
                    new TraitPatch("meta", "name", "Second", null, null, null, null)), "a");
            one.changeHistory(id, "a", "same-operation", false);
            other.applyPatches(id, List.of(
                    new TraitPatch("meta", "player", "Remote", null, null, null, null)));
            var retry = one.changeHistory(id, "a", "same-operation", false);
            assertEquals("First", retry.character().name());
            assertEquals("Remote", retry.character().player());
            assertFalse(retry.canUndo());
            assertFalse(retry.canRedo());
        }
    }

    @Test
    void historyKeepsAtMostFiftyEdits() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("history-limit.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Original").character().id();
            for (int i = 1; i <= 51; i++) {
                var patch = new TraitPatch("meta", "name", "Name " + i, null, null, null, null);
                workspace.applyPatches(id, List.of(patch), "session");
            }
            CharacterWorkspace.CharacterState result = null;
            for (int i = 1; i <= 50; i++) {
                result = workspace.changeHistory(id, "session", "undo-" + i, false);
            }
            assertEquals("Name 1", result.character().name());
            assertFalse(result.canUndo());
            assertTrue(result.canRedo());
        }
    }

    @Test
    void historyRemainsSeparateForEachCharacter() throws Exception {
        Path database = tempDir.resolve("history-characters.sqlite");
        try (StorageEngine storage = new StorageEngine(database)) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String first = workspace.create("vtm-v20", "First").character().id();
            String second = workspace.create("vtm-v20", "Second").character().id();
            var firstEdit = new TraitPatch("meta", "name", "First edited", null, null, null, null);
            var secondEdit = new TraitPatch("meta", "name", "Second edited", null, null, null,
                    null);
            workspace.applyPatches(first, List.of(firstEdit), "session");
            workspace.applyPatches(second, List.of(secondEdit), "session");
            assertTrue(workspace.load(first, "session").orElseThrow().canUndo());
            workspace.changeHistory(first, "session", "undo-first", false);
            assertEquals("First", workspace.load(first).orElseThrow().character().name());
            assertEquals("Second edited", workspace.load(second).orElseThrow().character().name());
            assertTrue(workspace.load(second, "session").orElseThrow().canUndo());
        }
    }

    @Test
    void noOpFromAnotherWindowDoesNotInvalidateHistoryOrIncrementRevision() throws Exception {
        Path database = tempDir.resolve("history-noop.sqlite");
        try (StorageEngine first = new StorageEngine(database);
                StorageEngine second = new StorageEngine(database)) {
            var one = new CharacterWorkspace(first, new SystemRegistry());
            var other = new CharacterWorkspace(second, new SystemRegistry());
            String id = one.create("vtm-v20", "Original").character().id();
            var edited = one.applyPatches(id, List.of(
                    new TraitPatch("meta", "name", "Edited", null, null, null, null)), "a");
            var noOp = other.applyPatches(id, List.of(
                    new TraitPatch("mode", null, "creation", null, null, null, null)), "b");
            assertEquals(edited.revision(), noOp.revision());
            assertEquals(edited.revision(), other.setPortrait(id, null, "b").revision());
            assertTrue(one.load(id, "a").orElseThrow().canUndo());
            var undone = one.changeHistory(id, "a", "undo-1", false);
            assertEquals("Original", undone.character().name());
        }
    }

    @Test
    void detectsModeAndBloodConflictsWithoutTreatingGenerationClampAsAnEdit() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("blood-mode-conflicts.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Test").character().id();
            ObjectMapper mapper = new ObjectMapper();
            workspace.applyPatches(id,
                    List.of(new TraitPatch("mode", null, "experience", null, null, null, null)));
            var mode = mapper.readValue("""
                    {"kind":"mode","stringValue":"freebie","baseStringValue":"creation"}
                    """, TraitPatch.class);
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(id, List.of(mode))).getMessage());

            workspace.applyPatches(id, List.of(
                    new TraitPatch("meta", "generation", null, 8, null, null, null),
                    new TraitPatch("bloodPool", null, null, 15, null, null, null),
                    new TraitPatch("meta", "generation", null, 13, null, null, null)));
            var blood = mapper.readValue("""
                    {"kind":"bloodPool","intValue":9,"baseIntValue":10}
                    """, TraitPatch.class);
            workspace.applyPatches(id, List.of(blood));
            assertEquals(9, workspace.load(id).orElseThrow().character().bloodPool());
            workspace.applyPatches(id,
                    List.of(new TraitPatch("bloodPool", null, null, 8, null, null, null)));
            assertEquals("TRAIT_CONFLICT", assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(id, List.of(blood))).getMessage());
        }
    }

    @Test
    void patchJsonIncludesTheListBaseline() throws Exception {
        TraitPatch patch = new ObjectMapper().readValue("""
                {"kind":"disciplines","namedList":[{"id":"d1","name":"New","value":1,
                "specialty":""}],"baseNamedList":[{"id":"d1","name":"Old","value":1,
                "specialty":""}]}
                """, TraitPatch.class);
        assertEquals("Old", patch.baseNamedList().getFirst().name());
        assertEquals("New", patch.namedList().getFirst().name());
    }

    @Test
    void acceptingOtherVersionKeepsUnrelatedListEdits() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("accept-remote.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            String id = workspace.create("vtm-v20", "Original").character().id();
            var before = new CharacterDocument.CostedTrait("m1", "Old", 1);
            var remote = new CharacterDocument.CostedTrait("m1", "Changed elsewhere", 1);
            var added = new CharacterDocument.CostedTrait("m2", "Added locally", 2);
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(remote), null)));
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(added), null, null, List.of(before), false, true)));
            assertEquals(List.of(remote, added),
                    workspace.load(id).orElseThrow().character().merits());

            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(added), null)));
            var staleEdit = new CharacterDocument.CostedTrait("m1", "Local edit", 1);
            workspace.applyPatches(id, List.of(new TraitPatch("merits", null, null, null,
                    null, List.of(staleEdit, added), null, null, List.of(before, added), false,
                    true)));
            assertEquals(List.of(added), workspace.load(id).orElseThrow().character().merits());
        }
    }

    @Test
    void persistsSettings() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("settings.sqlite"))) {
            storage.setSetting("app.theme", "\"dark\"");
            assertEquals("\"dark\"", storage.getSetting("app.theme").orElseThrow());
        }
    }

    @Test
    void rollsBackAllSettingsWhenOneWriteFails() {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("settings-rollback.sqlite"))) {
            storage.setSetting("app.theme", "\"light\"");
            var updates = new LinkedHashMap<String, String>();
            updates.put("app.theme", "\"dark\"");
            updates.put("app.locale", null);
            assertThrows(IllegalStateException.class, () -> storage.setSettings(updates));
            assertEquals("\"light\"", storage.getSetting("app.theme").orElseThrow());
            assertTrue(storage.getSetting("app.locale").isEmpty());
        }
    }
}
