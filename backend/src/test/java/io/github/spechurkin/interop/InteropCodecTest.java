package io.github.spechurkin.interop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.SystemRegistry;
import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDetails;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterWorkspace;
import io.github.spechurkin.workspace.TraitPatch;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InteropCodecTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String APP_VERSION = System.getProperty("app.version");
    // 1x1 transparent PNG
    private static final String TINY_PNG_URI =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwC"
                    + "AAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
    @TempDir
    Path tempDir;

    private static TraitPatch xpPurchase(String kind, String id, int value, int price,
            String balance,
            CharacterDocument.NamedTrait named) {
        return new TraitPatch("spendExperience", kind, id, value, null, null, null,
                named == null ? null : List.of(named), null, false, false, balance, price, null,
                null);
    }

    private static List<String> keys(JsonNode node) {
        return node.properties().stream().map(Map.Entry::getKey).toList();
    }

    @Test
    void experiencePurchaseUpdatesTraitAndBalanceAtomically() throws Exception {
        var systems = new SystemRegistry();
        var doc = CharacterDocument.newVampireV20("xp-purchase", "Ёж");
        try (var storage = new StorageEngine(tempDir.resolve("xp-purchase.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("mode", null, "experience", null, null, null, null),
                    new TraitPatch("experienceText", null, "10", null, null, null, null)));
            var strength = xpPurchase("attribute", "strength", 1, 4, "10", null);
            var purchased = workspace.applyPatches(doc.id(), List.of(strength), "xp-session");
            assertEquals(2, purchased.character().attributes().get("strength"));
            assertEquals("6", purchased.character().experienceText());
            var undone = workspace.changeHistory(doc.id(), "xp-session", "undo-xp", false);
            assertEquals(1, undone.character().attributes().get("strength"));
            assertEquals("10", undone.character().experienceText());
            var redone = workspace.changeHistory(doc.id(), "xp-session", "redo-xp", true);
            assertEquals(2, redone.character().attributes().get("strength"));
            assertEquals("6", redone.character().experienceText());
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(strength)));
            var ability = xpPurchase("ability", "brawl", 0, 3, "6", null);
            var learned = workspace.applyPatches(doc.id(), List.of(ability));
            assertEquals(1, learned.character().abilities().get("brawl"));
            assertEquals("3", learned.character().experienceText());
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(
                            xpPurchase("attribute", "strength", 2, 8, "3", null))));
            var saved = workspace.load(doc.id()).orElseThrow().character();
            assertEquals(2, saved.attributes().get("strength"));
            assertEquals("3", saved.experienceText());
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("experienceText", null, "3 XP", null, null, null, null)));
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(
                            xpPurchase("ability", "brawl", 1, 2, "3 XP", null))));
            assertEquals("3 XP",
                    workspace.load(doc.id()).orElseThrow().character().experienceText());
        }
    }

    @Test
    void experiencePurchaseUsesExplicitDisciplineClassification() throws Exception {
        var systems = new SystemRegistry();
        var doc = CharacterDocument.newVampireV20("xp-discipline", "");
        try (var storage = new StorageEngine(tempDir.resolve("xp-disciplines.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("mode", null, "experience", null, null, null, null),
                    new TraitPatch("experienceText", null, "50", null, null, null, null),
                    new TraitPatch("disciplines", null, null, null, List.of(
                            new CharacterDocument.NamedTrait("clan", "Auspex", 1, "", null, true),
                            new CharacterDocument.NamedTrait("other", "Obfuscate", 1, "", null,
                                    false),
                            new CharacterDocument.NamedTrait("unknown", "Custom", 1, "")), null,
                            null)));
            var first = workspace.applyPatches(doc.id(), List.of(
                    xpPurchase("discipline", "clan", 1, 5, "50",
                            new CharacterDocument.NamedTrait("clan", "Auspex", 1, "", null,
                                    true))));
            assertEquals("45", first.character().experienceText());
            var second = workspace.applyPatches(doc.id(), List.of(
                    xpPurchase("discipline", "other", 1, 7, "45",
                            new CharacterDocument.NamedTrait("other", "Obfuscate", 1, "", null,
                                    false))));
            assertEquals("38", second.character().experienceText());
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(
                            xpPurchase("discipline", "unknown", 1, 7, "38",
                                    new CharacterDocument.NamedTrait("unknown", "Custom", 1,
                                            "")))));
            assertEquals("38", workspace.load(doc.id()).orElseThrow().character().experienceText());
        }
    }

    @Test
    void experiencePurchaseSupportsCustomAbilitiesAndStatusTraits() throws Exception {
        var systems = new SystemRegistry();
        var doc = CharacterDocument.newVampireV20("xp-status", "");
        try (var storage = new StorageEngine(tempDir.resolve("xp-status.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("mode", null, "experience", null, null, null, null),
                    new TraitPatch("experienceText", null, "100", null, null, null, null),
                    new TraitPatch("customAbilities", null, null, null,
                            List.of(new CharacterDocument.NamedTrait("custom", "Пение", 0, "")),
                            null, null)));
            var updated = workspace.applyPatches(doc.id(), List.of(
                    xpPurchase("customAbility", "custom", 0, 3, "100",
                            new CharacterDocument.NamedTrait("custom", "Пение", 0, "")),
                    xpPurchase("virtue", "courage", 1, 2, "97", null),
                    xpPurchase("humanity", "humanity", 2, 4, "95", null),
                    xpPurchase("willpower", "willpower", 1, 1, "91", null)));
            assertEquals(1, updated.character().customAbilities().getFirst().value());
            assertEquals(2, updated.character().virtues().get("courage"));
            assertEquals(3, updated.character().humanity());
            assertEquals(2, updated.character().willpowerPermanent());
            assertEquals("90", updated.character().experienceText());
        }
    }

    @Test
    void experiencePurchaseRejectsChangedPriceBalanceAndNamedTrait() throws Exception {
        var systems = new SystemRegistry();
        var doc = CharacterDocument.newVampireV20("xp-conflict", "");
        var original = new CharacterDocument.NamedTrait("d", "Auspex", 1, "");
        var renamed = new CharacterDocument.NamedTrait("d", "Obfuscate", 1, "");
        try (var storage = new StorageEngine(tempDir.resolve("xp-conflict.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("mode", null, "experience", null, null, null, null),
                    new TraitPatch("experienceText", null, "20", null, null, null, null),
                    new TraitPatch("meta", "clan", "Toreador", null, null, null, null),
                    new TraitPatch("disciplines", null, null, null, List.of(original), null,
                            null)));
            var purchase = xpPurchase("discipline", "d", 1, 5, "20", original);
            workspace.applyPatches(doc.id(),
                    List.of(new TraitPatch("meta", "clan", "Ventrue", null, null, null, null)));
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(purchase)));
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "clan", "Toreador", null, null, null, null),
                    new TraitPatch("disciplines", null, null, null, List.of(renamed), null, null)));
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(purchase)));
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("disciplines", null, null, null, List.of(original), null, null),
                    new TraitPatch("experienceText", null, "19", null, null, null, null)));
            assertThrows(IllegalArgumentException.class,
                    () -> workspace.applyPatches(doc.id(), List.of(purchase)));
            var saved = workspace.load(doc.id()).orElseThrow().character();
            assertEquals(1, saved.disciplines().getFirst().value());
            assertEquals("19", saved.experienceText());
        }
    }

    @Test
    void freebieBaselineDoesNotOverwriteForeignExtension() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"_wodV20FreebieBaseline":{"foreign":"Пётр"},"Charsheet":{"preset":"vampire_v20"}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("freebie-foreign.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var started = workspace.applyPatches(imported.id(), List.of(
                            new TraitPatch("beginFreebies", null, null, null, null, null, null)))
                    .character();
            var exported = MAPPER.readTree(codec.exportJson(started, false));
            assertEquals("Пётр", exported.at("/_wodV20FreebieBaseline/foreign").asText());
            assertTrue(codec.importJson(exported.toString()).extraFields()
                    .containsKey("_wodV20FreebieBaseline:"));
            var reset = workspace.applyPatches(imported.id(), List.of(
                            new TraitPatch("resetFreebies", null, null, null, null, null, null)))
                    .character();
            assertEquals("Пётр", MAPPER.readTree(codec.exportJson(reset, false))
                    .at("/_wodV20FreebieBaseline/foreign").asText());
        }
    }

    @Test
    void freebieBaselineChargesChangesEvenWhenCreationPoolsWereNotExhausted() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = CharacterDocument.newVampireV20("freebie-test", "Ёж");
        try (var storage = new StorageEngine(tempDir.resolve("freebie-baseline.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var before = new CharacterDocument.NamedTrait("b", "Allies", 2, "");
            workspace.applyPatches(doc.id(), List.of(new TraitPatch("backgrounds", null, null, null,
                    List.of(before), null, null)));
            var started = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("beginFreebies", null, null, null, null, null, null)));
            assertTrue(started.report().freebies().started());
            assertEquals("freebie", started.character().mode());
            assertEquals(15, started.report().freebies().remaining());
            var changed = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("backgrounds", null, null, null,
                            List.of(new CharacterDocument.NamedTrait("b", "Allies", 3, "")), null,
                            null),
                    new TraitPatch("attribute", "strength", null, 2, null, null, null),
                    new TraitPatch("ability", "brawl", null, 1, null, null, null)));
            assertEquals(1, changed.report().freebies().traitCosts().get("background"));
            assertEquals(5, changed.report().freebies().traitCosts().get("attribute"));
            assertEquals(2, changed.report().freebies().traitCosts().get("ability"));
            assertEquals(7, changed.report().freebies().remaining());
            var more = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("disciplines", null, null, null,
                            List.of(new CharacterDocument.NamedTrait("d", "Auspex", 1, "")), null,
                            null),
                    new TraitPatch("virtue", "courage", null, 2, null, null, null),
                    new TraitPatch("humanity", null, null, 3, null, null, null),
                    new TraitPatch("willpowerPermanent", null, null, 2, null, null, null)));
            assertEquals(7, more.report().freebies().traitCosts().get("discipline"));
            assertEquals(2, more.report().freebies().traitCosts().get("virtue"));
            assertEquals(2, more.report().freebies().traitCosts().get("humanity"));
            assertEquals(1, more.report().freebies().traitCosts().get("willpower"));
            assertEquals(-5, more.report().freebies().remaining());
            var loaded = workspace.load(doc.id()).orElseThrow().character();
            var roundTrip = codec.importJson(codec.exportJson(loaded, false));
            var report = VampireV20Rules.evaluate(roundTrip, systems.require("vtm-v20"));
            assertTrue(report.freebies().started());
            assertEquals(-5, report.freebies().remaining());
            assertEquals("Ёж", roundTrip.name());
            var reset = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("resetFreebies", null, null, null, null, null, null)));
            assertFalse(reset.report().freebies().started());
            assertEquals(3, reset.character().backgrounds().getFirst().value());
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("beginFreebies", null, null, null, null, null, null)));
            var finished = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("finishFreebies", null, null, null, null, null, null)));
            assertEquals("experience", finished.character().mode());
            assertFalse(finished.report().freebies().started());
            assertEquals(3, finished.character().backgrounds().getFirst().value());
        }
    }

    @Test
    void restoresMissingHealthLevelsInSavedCharactersBeforeExport() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var snapshot = (ObjectNode) MAPPER.valueToTree(
                CharacterDocument.newVampireV20("id", "Test"));
        snapshot.putArray("health").add("lethal");
        var doc = MAPPER.treeToValue(snapshot, CharacterDocument.class);
        assertEquals(7, doc.health().size());
        assertEquals("lethal", doc.health().getFirst());
        var restored = codec.importJson(codec.exportJson(doc, false));
        assertEquals(doc.health(), restored.health());
    }

    @Test
    void exportsDefaultGenerationForAnImportedSheetThatOmitsIt() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson(
                "{\"Charsheet\":{\"preset\":\"vampire_v20\",\"profile\":{\"name\":\"Test\"}}}");
        var exported = MAPPER.readTree(codec.exportJson(doc, false));
        assertEquals("13th", exported.at("/Charsheet/profile/generation").asText());
        assertEquals("1", exported.at("/Charsheet/state/bloodPerTurn").asText());
        var withCustomRate = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","state":{"bloodPerTurn":"custom"}}}
                """);
        var preserved = MAPPER.readTree(codec.exportJson(withCustomRate, false));
        assertEquals("13th", preserved.at("/Charsheet/profile/generation").asText());
        assertEquals("custom", preserved.at("/Charsheet/state/bloodPerTurn").asText());
    }

    @Test
    void exportsSavedTraitsWithoutAStoredSpecialty() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var snapshot = (ObjectNode) MAPPER.valueToTree(
                CharacterDocument.newVampireV20("id", "Test"));
        snapshot.putArray("disciplines").addObject().put("id", "d").put("name", "Auspex")
                .put("value", 1);
        snapshot.putArray("backgrounds").addObject().put("id", "b").putNull("name").put("value", 0);
        snapshot.putArray("customAbilities").addObject().put("id", "talent1").put("name", "Craft")
                .put("value", 2);
        snapshot.putArray("flaws").addObject().put("id", "f").putNull("name").put("cost", 3);
        var doc = MAPPER.treeToValue(snapshot, CharacterDocument.class);
        assertEquals("", doc.disciplines().getFirst().specialty());
        assertEquals("", doc.backgrounds().getFirst().name());
        assertEquals("", doc.flaws().getFirst().name());
        var imported = codec.importJson(codec.exportJson(doc, false));
        assertEquals("Auspex", imported.disciplines().getFirst().name());
        assertEquals("", imported.backgrounds().getFirst().name());
        assertEquals("Craft", imported.customAbilities().getFirst().name());
        assertEquals("", imported.flaws().getFirst().name());
    }

    @Test
    void preservesExplicitZeroCostWhenConvertingFlatMerits() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"system":"vtm-v20","merits":[
                  {"name":"Language","cost":0},
                  {"name":"Custom (2pt)","cost":0}]}
                """);
        var imported = codec.importJson(codec.exportJson(doc, false));
        assertEquals(List.of("Language", "Custom (2pt)"), imported.merits().stream()
                .map(CharacterDocument.CostedTrait::name).toList());
        assertEquals(List.of(0, 0), imported.merits().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
    }

    @Test
    void preservesUniqueMeritDetailsWhenAnExternalEditorReordersEntries() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.merits().add(new CharacterDocument.CostedTrait("a", "Language", 1, "Французский"));
        doc.merits().add(new CharacterDocument.CostedTrait("b", "Iron Will", 3, "Заметка"));
        var external = (ObjectNode) MAPPER.readTree(codec.exportJson(doc, false));
        var merits = (com.fasterxml.jackson.databind.node.ArrayNode) external.at(
                "/Charsheet/merits");
        var first = merits.get(0);
        merits.set(0, merits.get(1));
        merits.set(1, first);
        var imported = codec.importJson(external.toString());
        assertEquals(List.of("Заметка", "Французский"), imported.merits().stream()
                .map(CharacterDocument.CostedTrait::detail).toList());
        var roundTrip = codec.importJson(codec.exportJson(imported, false));
        assertEquals(List.of("Заметка", "Французский"), roundTrip.merits().stream()
                .map(CharacterDocument.CostedTrait::detail).toList());
    }

    @Test
    void preservesExplicitDetailOnExternallyEditedMeritWithStaleMetadata() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                 "merits":[{"name":"Iron Will","cost":3,"detail":"Новая заметка"}],
                 "_wodV20MeritDetails":{"format":"costed-details-v2",
                   "items":[{"name":"Language","cost":1,"detail":"Французский"}]}}}
                """);
        assertEquals("Новая заметка", doc.merits().getFirst().detail());
        var restored = codec.importJson(codec.exportJson(doc, false));
        assertEquals("Новая заметка", restored.merits().getFirst().detail());
    }

    @Test
    void doesNotRestoreStaleDetailWhenExternallyEditedMeritChangesBack() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.merits().add(new CharacterDocument.CostedTrait("m", "Language", 1, "Французский"));
        var external = (ObjectNode) MAPPER.readTree(codec.exportJson(doc, false));
        ((com.fasterxml.jackson.databind.node.ArrayNode) external.at("/Charsheet/merits"))
                .set(0, MAPPER.getNodeFactory().textNode("Iron Will (3pt)"));
        var imported = codec.importJson(external.toString());
        assertEquals("", imported.merits().getFirst().detail());
        var exported = (ObjectNode) MAPPER.readTree(codec.exportJson(imported, false));
        assertEquals("", exported.at("/Charsheet/_wodV20MeritDetails:/items/0/detail").asText());
        ((com.fasterxml.jackson.databind.node.ArrayNode) exported.at("/Charsheet/merits"))
                .set(0, MAPPER.getNodeFactory().textNode("Language (1pt)"));
        var changedBack = codec.importJson(exported.toString());
        assertEquals("", changedBack.merits().getFirst().detail());
        var merit = changedBack.merits().getFirst();
        changedBack.merits().set(0, new CharacterDocument.CostedTrait(merit.id(), merit.name(),
                merit.cost(), "Испанский"));
        assertEquals("Испанский", codec.importJson(codec.exportJson(changedBack, false))
                .merits().getFirst().detail());
    }

    @Test
    void doesNotAttachAnOldDetailToADifferentExternallyEditedMerit() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.merits().add(new CharacterDocument.CostedTrait("m", "Language", 1, "Французский"));
        var external = (ObjectNode) MAPPER.readTree(codec.exportJson(doc, false));
        ((com.fasterxml.jackson.databind.node.ArrayNode) external.at("/Charsheet/merits"))
                .set(0, MAPPER.getNodeFactory().textNode("Iron Will (3pt)"));
        var imported = codec.importJson(external.toString());
        assertEquals("", imported.merits().getFirst().detail());
        var merit = imported.merits().getFirst();
        imported.merits().set(0,
                new CharacterDocument.CostedTrait(merit.id(), merit.name(), merit.cost(), "Новый"));
        var exported = codec.exportJson(imported, false);
        var sheet = MAPPER.readTree(exported).path("Charsheet");
        assertEquals("Французский", sheet.at("/_wodV20MeritDetails/items/0/detail").asText());
        assertEquals("Новый", sheet.at("/_wodV20MeritDetails:/items/0/detail").asText());
        assertEquals("Новый", codec.importJson(exported).merits().getFirst().detail());
    }

    @Test
    void movesFlatCostedDetailsWithoutLosingForeignMetadata() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"system":"vtm-v20","merits":["Language (1pt)"],
                 "_wodV20MeritDetails":{"format":"costed-details-v2",
                   "items":[{"name":"Language","cost":1,"detail":"Ёлфийский"}],"source":"book"}}
                """);
        assertEquals("Ёлфийский", doc.merits().getFirst().detail());
        var exported = codec.exportJson(doc, false);
        var root = MAPPER.readTree(exported);
        assertEquals("book", root.at("/_wodV20MeritDetails/source").asText());
        assertTrue(root.at("/_wodV20MeritDetails/items").isMissingNode());
        assertEquals("Ёлфийский",
                root.at("/Charsheet/_wodV20MeritDetails/items/0/detail").asText());
        assertEquals("Ёлфийский", codec.importJson(exported).merits().getFirst().detail());
    }

    @Test
    void distinctMeritDetailsSurviveOpaqueEntriesDeletionAndRoundTrip() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","_wodV20MeritDetails":{"foreign":true},
                 "merits":["Language (1pt)",{"foreign":"keep"},"Язык (1pt)"]}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("merit-details.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var first = doc.merits().get(0);
            var second = doc.merits().get(1);
            var edited = List.of(
                    new CharacterDocument.CostedTrait(first.id(), first.name(), 1, "Французский"),
                    new CharacterDocument.CostedTrait(second.id(), second.name(), 1, "Немецкий"));
            var saved = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("merits", null, null, null, null, edited, null)),
                    "session").character();
            var exported = codec.exportJson(saved, false);
            var sheet = MAPPER.readTree(exported).path("Charsheet");
            assertTrue(sheet.at("/_wodV20MeritDetails/foreign").asBoolean());
            assertEquals("Французский", sheet.at("/_wodV20MeritDetails:/items/0/detail").asText());
            assertTrue(sheet.at("/_wodV20MeritDetails:/items/1").isNull());
            assertEquals("Немецкий", sheet.at("/_wodV20MeritDetails:/items/2/detail").asText());
            var imported = codec.importJson(exported);
            assertEquals(List.of("Французский", "Немецкий"), imported.merits().stream()
                    .map(CharacterDocument.CostedTrait::detail).toList());
            workspace.save(imported);
            var removed = workspace.applyPatches(imported.id(),
                            List.of(new TraitPatch("merits", null,
                                    null, null, null, List.of(imported.merits().get(1)), null)))
                    .character();
            var afterDeletion = codec.importJson(codec.exportJson(removed, false));
            assertEquals("Немецкий", afterDeletion.merits().getFirst().detail());
            assertEquals(1, VampireV20Rules.evaluate(afterDeletion, systems.require("vtm-v20"))
                    .freebies().meritCost());
        }
    }

    @Test
    void repeatedLanguageMeritsRetainBothCostsAcrossSaveAndJson() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","merits":["Language (1pt)","Язык (1pt)"]}}
                """);
        assertEquals(2, doc.merits().size());
        assertFalse(doc.merits().get(0).id().equals(doc.merits().get(1).id()));
        try (var storage = new StorageEngine(tempDir.resolve("language-merits.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var saved = workspace.load(doc.id()).orElseThrow();
            assertEquals(2, saved.report().freebies().meritCost());
            var roundTrip = codec.importJson(codec.exportJson(saved.character(), false));
            assertEquals(List.of("Language", "Язык"), roundTrip.merits().stream()
                    .map(CharacterDocument.CostedTrait::name).toList());
            assertEquals(List.of(1, 1), roundTrip.merits().stream()
                    .map(CharacterDocument.CostedTrait::cost).toList());
        }
    }

    @Test
    void preservesMultilineUnicodeNotesAcrossSaveHistoryAndJson() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        String notes = "Ёж и ёлка\nВторая строка 🦇\n  Отступ и e\u0301";
        try (var storage = new StorageEngine(tempDir.resolve("unicode-notes.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            String id = workspace.create("vtm-v20", "Тест").character().id();
            workspace.applyPatches(id, List.of(
                    new TraitPatch("notes", null, notes, null, null, null, null)), "session");
            assertEquals(notes, workspace.load(id).orElseThrow().character().notes());
            assertEquals("", workspace.changeHistory(id, "session", "undo-notes", false).character()
                    .notes());
            var restored = workspace.changeHistory(id, "session", "redo-notes", true).character();
            assertEquals(notes, restored.notes());
            assertEquals(notes, codec.importJson(codec.exportJson(restored, false)).notes());
        }
    }

    @Test
    void preservesNativeRootVirtueFieldsAsForeignData() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"initialVirtues":{"conscience":3},"virtueKinds":{"conscience":"conviction"},
                 "Charsheet":{"preset":"vampire_v20"}}
                """);
        assertTrue(doc.initialVirtues().isEmpty());
        assertTrue(doc.virtueKinds().isEmpty());
        var root = MAPPER.readTree(codec.exportJson(doc, false));
        assertEquals(3, root.at("/initialVirtues/conscience").asInt());
        assertEquals("conviction", root.at("/virtueKinds/conscience").asText());
    }

    @Test
    void movesFlatVirtueFieldsIntoTheSheetWhileRetainingForeignValues() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"system":"vtm-v20", "initialVirtues":{"conscience":2,"courage":{"foreign":true}},
                 "virtueKinds":{"conscience":"conviction","self_control":{"foreign":true}}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("flat-virtue-fields.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var saved = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("initialVirtue", "conscience", null, 4, null, null, null),
                    new TraitPatch("virtueKind", "conscience", "conscience", null, null, null,
                            null))).character();
            var exported = codec.exportJson(saved, false);
            var root = MAPPER.readTree(exported);
            assertFalse(root.path("initialVirtues").has("conscience"));
            assertEquals(4, root.at("/Charsheet/_wodV20InitialVirtues/conscience").asInt());
            assertTrue(root.at("/initialVirtues/courage/foreign").asBoolean());
            assertFalse(root.path("virtueKinds").has("conscience"));
            assertTrue(root.at("/virtueKinds/self_control/foreign").asBoolean());
            var reimported = codec.importJson(exported);
            assertEquals(4, reimported.initialVirtues().get("conscience"));
            assertTrue(reimported.virtueKinds().isEmpty());
            workspace.save(reimported);
            var reedited = workspace.applyPatches(reimported.id(), List.of(
                            new TraitPatch("initialVirtue", "conscience", null, 3, null, null,
                                    null)))
                    .character();
            var secondExport = MAPPER.readTree(codec.exportJson(reedited, false));
            assertEquals(3, secondExport.at("/Charsheet/_wodV20InitialVirtues/conscience").asInt());
            assertTrue(secondExport.at("/initialVirtues/courage/foreign").asBoolean());
            assertTrue(secondExport.at("/virtueKinds/self_control/foreign").asBoolean());

            var changed = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("virtueKind", "conscience", "conviction", null, null, null,
                            null))).character();
            assertEquals("conviction", MAPPER.readTree(codec.exportJson(changed, false))
                    .at("/Charsheet/_wodV20VirtueKinds/conscience").asText());

            var canonical = codec.importJson("{\"virtueKinds\":{\"conscience\":\"conscience\"}}");
            workspace.save(canonical);
            var switched = workspace.applyPatches(canonical.id(), List.of(
                    new TraitPatch("virtueKind", "conscience", "conviction", null, null, null,
                            null))).character();
            assertEquals("conviction", MAPPER.readTree(codec.exportJson(switched, false))
                    .at("/Charsheet/_wodV20VirtueKinds/conscience").asText());
        }
    }

    @Test
    void preservesInitialVirtuesThroughHistoryAndJsonWithoutOverwritingForeignFields()
            throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","_wodV20InitialVirtues":{
                  "conscience":{"foreign":true},"source":"book"}}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("initial-virtues.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var saved = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("initialVirtue", "conscience", null, 3, null, null,
                                    null)),
                    "session");
            assertEquals(3, saved.character().initialVirtues().get("conscience"));
            var undone = workspace.changeHistory(doc.id(), "session", "undo-initial", false);
            assertTrue(undone.character().initialVirtues().isEmpty());
            var redone = workspace.changeHistory(doc.id(), "session", "redo-initial", true);
            var exported = codec.exportJson(redone.character(), false);
            var sheet = MAPPER.readTree(exported).path("Charsheet");
            assertTrue(sheet.at("/_wodV20InitialVirtues/conscience/foreign").asBoolean());
            assertEquals("book", sheet.at("/_wodV20InitialVirtues/source").asText());
            assertEquals(3, sheet.at("/_wodV20InitialVirtues:/conscience").asInt());
            assertEquals(3, codec.importJson(exported).initialVirtues().get("conscience"));
        }
    }

    @Test
    void exportingUnassignedCustomAbilityDoesNotTurnItIntoATalent() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.customAbilities().add(new CharacterDocument.NamedTrait("custom", "Dancing", 2, ""));
        var exported = codec.exportJson(doc, false);
        var sheet = MAPPER.readTree(exported).path("Charsheet");
        assertEquals("custom", sheet.at("/customAbilities/0/id").asText());
        assertEquals("", sheet.at("/abilitiesExtension/talentName1").asText());
        var reimported = codec.importJson(exported);
        assertEquals("custom", reimported.customAbilities().getFirst().id());
        assertNull(reimported.customAbilities().getFirst().abilityGroup());
        assertTrue(
                VampireV20Rules.evaluate(reimported, systems.require("vtm-v20")).issues().stream()
                        .anyMatch(issue -> "ABILITY_GROUP_UNSET".equals(issue.code())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void synchronizesAnimalKenAliasesAndSpecialtyAfterEditing(boolean nativeFile) throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        String content = "\"abilities\":{\"animal_ken\":2,\"animalken\":3},"
                + "\"abilitySpecialties\":{\"animal_ken\":\"old\",\"animalken\":\"Ёж\"}";
        String json = nativeFile ? "{\"Charsheet\":{\"preset\":\"vampire_v20\"," + content + "}}"
                : "{\"system\":\"vtm-v20\"," + content + "}";
        var doc = codec.importJson(json);
        assertEquals(3, doc.abilities().get("animal_ken"));
        assertEquals("Ёж", doc.abilitySpecialties().get("animal_ken"));
        var untouched = MAPPER.readTree(codec.exportJson(doc, false)).path("Charsheet");
        assertEquals(2, untouched.at("/abilities/animal_ken").asInt());
        assertEquals(3, untouched.at("/abilities/animalken").asInt());
        assertEquals("old", untouched.at("/abilitySpecialties/animal_ken").asText());
        assertEquals("Ёж", untouched.at("/abilitySpecialties/animalken").asText());
        try (var storage = new StorageEngine(
                tempDir.resolve("animal-ken-" + nativeFile + ".sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var saved = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("ability", "animal_ken", null, 4, null, null, null),
                    new TraitPatch("abilitySpecialty", "animal_ken", "Ёжики", null, null, null,
                            null)), "alias-session").character();
            var exported = codec.exportJson(saved, false);
            var sheet = MAPPER.readTree(exported).path("Charsheet");
            assertEquals(4, sheet.at("/abilities/animal_ken").asInt());
            assertEquals(4, sheet.at("/abilities/animalken").asInt());
            assertEquals("Ёжики", sheet.at("/abilitySpecialties/animal_ken").asText());
            assertEquals("Ёжики", sheet.at("/abilitySpecialties/animalken").asText());
            var reimported = codec.importJson(exported);
            assertEquals(4, reimported.abilities().get("animal_ken"));
            assertEquals("Ёжики", reimported.abilitySpecialties().get("animal_ken"));
            var undone = workspace.changeHistory(doc.id(), "alias-session", "undo-alias", false)
                    .character();
            var undoneSheet = MAPPER.readTree(codec.exportJson(undone, false)).path("Charsheet");
            assertEquals(2, undoneSheet.at("/abilities/animal_ken").asInt());
            assertEquals("old", undoneSheet.at("/abilitySpecialties/animal_ken").asText());
            var redone = workspace.changeHistory(doc.id(), "alias-session", "redo-alias", true)
                    .character();
            var redoneSheet = MAPPER.readTree(codec.exportJson(redone, false)).path("Charsheet");
            assertEquals(4, redoneSheet.at("/abilities/animal_ken").asInt());
            assertEquals("Ёжики", redoneSheet.at("/abilitySpecialties/animal_ken").asText());
            var reverted = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("ability", "animal_ken", null, 3, null, null, null),
                            new TraitPatch("abilitySpecialty", "animal_ken", "Ёж", null, null,
                                    null, null)))
                    .character();
            var revertedSheet = MAPPER.readTree(codec.exportJson(reverted, false))
                    .path("Charsheet");
            assertEquals(3, revertedSheet.at("/abilities/animal_ken").asInt());
            assertEquals(3, revertedSheet.at("/abilities/animalken").asInt());
            assertEquals("Ёж", revertedSheet.at("/abilitySpecialties/animal_ken").asText());
            assertEquals("Ёж", revertedSheet.at("/abilitySpecialties/animalken").asText());
        }
    }

    @Test
    void retainsAssistantModeAcrossExportWithoutOverwritingForeignExtensions() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"mode":"freebie","_wodV20Mode":{"source":"external"},
                 "Charsheet":{"preset":"vampire_v20"}}
                """);
        assertEquals("freebie", doc.mode());
        try (var storage = new StorageEngine(tempDir.resolve("export-mode.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            for (String mode : List.of("experience", "creation", "freebie")) {
                var saved = workspace.applyPatches(doc.id(), List.of(
                        new TraitPatch("mode", null, mode, null, null, null, null))).character();
                var exported = codec.exportJson(saved, false);
                var root = MAPPER.readTree(exported);
                assertEquals("external", root.at("/_wodV20Mode/source").asText());
                assertEquals(mode, root.path("_wodV20Mode:").asText());
                assertEquals(mode, codec.importJson(exported).mode());
            }
        }
    }

    @Test
    void synchronizesAlternateExperienceTextAfterEditing() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","state":{
                  "experienceText":"12 / 25","experience":"stale","foreign":"keep"}}}
                """);
        assertEquals("12 / 25", imported.experienceText());
        try (var storage = new StorageEngine(tempDir.resolve("alternate-experience.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var edited = workspace.applyPatches(imported.id(), List.of(
                            new TraitPatch("experienceText", null, "13 / 25", null, null, null,
                                    null)))
                    .character();
            var exported = codec.exportJson(edited, false);
            var state = MAPPER.readTree(exported).at("/Charsheet/state");
            assertEquals("13 / 25", state.path("experience").asText());
            assertEquals("13 / 25", state.path("experienceText").asText());
            assertEquals("keep", state.path("foreign").asText());
            assertEquals("13 / 25", codec.importJson(exported).experienceText());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void fallsBackFromNullExperienceText(boolean nativeFile) {
        var codec = new InteropCodec(new SystemRegistry(), null);
        String state = "\"experienceText\":null,\"experience\":\"12 / 25\"";
        String json =
                nativeFile ? "{\"Charsheet\":{\"state\":{" + state + "}}}" : "{" + state + "}";
        assertEquals("12 / 25", codec.importJson(json).experienceText());
    }

    @Test
    void preservesFlatHealthExtensionsWhenExporting() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"system":"vtm-v20","health":{"bruised":1,"source":{"book":"External"}}}
                """);
        var exported = codec.exportJson(doc, false);
        assertEquals("External",
                MAPPER.readTree(exported).at("/Charsheet/health/source/book").asText());
        assertEquals("bashing", codec.importJson(exported).health().getFirst());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void importsNegativeCustomAbilitySlotAndRetainsItOnExport(boolean nativeFile) throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        String content = "\"abilitiesExtension\":{\"talentName1\":\"Dancing\","
                + "\"talentValue1\":\" -2 \",\"foreign\":\"keep\"}";
        String json = nativeFile ? "{\"Charsheet\":{\"preset\":\"vampire_v20\"," + content + "}}"
                : "{\"system\":\"vtm-v20\"," + content + "}";
        var doc = codec.importJson(json);
        assertEquals(-2, doc.customAbilities().getFirst().value());
        assertTrue(VampireV20Rules.evaluate(doc, systems.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "TRAIT_MINIMUM".equals(issue.code())
                        && "Dancing".equals(issue.params().get("trait"))));
        var exported = codec.exportJson(doc, false);
        assertEquals(-2, codec.importJson(exported).customAbilities().getFirst().value());
        assertEquals("keep",
                MAPPER.readTree(exported).at("/Charsheet/abilitiesExtension/foreign").asText());
    }

    @Test
    void preservesLargeStringCostsAndUnrepresentableCostText() {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","flaws":[
                  "Large (10000pt)", "Maximum (2147483647 points)", "External (2147483648pt)"]}}
                """);
        assertEquals(10000, doc.flaws().get(0).cost());
        assertEquals(Integer.MAX_VALUE, doc.flaws().get(1).cost());
        assertEquals("External (2147483648pt)", doc.flaws().get(2).name());
        assertEquals(0, doc.flaws().get(2).cost());
        var roundTrip = codec.importJson(codec.exportJson(doc, false));
        assertEquals(doc.flaws().stream().map(CharacterDocument.CostedTrait::name).toList(),
                roundTrip.flaws().stream().map(CharacterDocument.CostedTrait::name).toList());
        assertEquals(List.of(10000, Integer.MAX_VALUE, 0), roundTrip.flaws().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void importsNegativeNamedRatingsForCorrectionWithoutLosingForeignFields(boolean nativeFile)
            throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        String content = """
                "disciplines":[{"name":"Auspex","value":-2,"source":"book"}],
                "backgrounds":[{"name":"Contacts","value":" -3 ","source":"book"}],
                "customAbilities":[{"name":"Dancing","value":-1,"source":"book"}]
                """;
        String json = nativeFile ? "{\"Charsheet\":{\"preset\":\"vampire_v20\"," + content + "}}"
                : "{\"system\":\"vtm-v20\"," + content + "}";
        var imported = codec.importJson(json);
        assertEquals(-2, imported.disciplines().getFirst().value());
        assertEquals(-3, imported.backgrounds().getFirst().value());
        assertEquals(-1, imported.customAbilities().getFirst().value());
        var report = VampireV20Rules.evaluate(imported, systems.require("vtm-v20"));
        assertEquals(3,
                report.issues().stream().filter(issue -> "TRAIT_MINIMUM".equals(issue.code()))
                        .count());

        var sheet = MAPPER.readTree(codec.exportJson(imported, false)).path("Charsheet");
        for (String field : List.of("disciplines", "backgrounds", "customAbilities")) {
            assertEquals("book", sheet.path(field).get(0).path("source").asText());
        }
        var roundTrip = codec.importJson(codec.exportJson(imported, false));
        assertEquals(-2, roundTrip.disciplines().getFirst().value());
        assertEquals(-3, roundTrip.backgrounds().getFirst().value());
        assertEquals(-1, roundTrip.customAbilities().getFirst().value());
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("negative-" + nativeFile + ".sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var negative = imported.backgrounds().getFirst();
            var other = new CharacterDocument.NamedTrait("other", "Allies", 1, "");
            var saved = workspace.applyPatches(imported.id(),
                    List.of(new TraitPatch("backgrounds", null,
                            null, null, List.of(negative, other), null, null))).character();
            assertEquals(-3, saved.backgrounds().getFirst().value());
            var corrected = new CharacterDocument.NamedTrait(negative.id(), negative.name(), 1, "");
            saved = workspace.applyPatches(imported.id(),
                    List.of(new TraitPatch("backgrounds", null,
                            null, null, List.of(corrected, other), null, null))).character();
            assertEquals(1, saved.backgrounds().getFirst().value());
            sheet = MAPPER.readTree(codec.exportJson(saved, false)).path("Charsheet");
            assertEquals("book", sheet.at("/backgrounds/0/source").asText());
            assertEquals(1, sheet.at("/backgrounds/0/value").asInt());
        }
    }

    @Test
    void importsTextRatingsWithSurroundingWhitespace() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                  "flaws":[{"name":"Bad Sight","cost":" 3 "}],
                  "backgrounds":[{"name":"Contacts","value":" 2 "}],
                  "state":{"humanity":" 7 "}}}
                """);
        assertEquals(3, imported.flaws().getFirst().cost());
        assertEquals(2, imported.backgrounds().getFirst().value());
        assertEquals(7, imported.humanity());
        var roundTrip = codec.importJson(codec.exportJson(imported, false));
        assertEquals(3, roundTrip.flaws().getFirst().cost());
        assertEquals(2, roundTrip.backgrounds().getFirst().value());
        assertEquals(7, roundTrip.humanity());
    }

    @Test
    void retainsOpaqueEntriesBeforeSurvivingTraitsWhenEarlierTraitsAreRemoved() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                  "backgrounds":[{"name":"Allies","value":1},{"foreign":"background"},
                                 {"name":"Contacts","value":2}],
                  "flaws":["First (1pt)",{"foreign":"flaw"},"Second (2pt)"],
                  "customAbilities":[{"id":"a","name":"First","value":1},
                                     {"foreign":"ability"},{"id":"b","name":"Second","value":2}]
                }}
                """);
        imported.backgrounds().removeFirst();
        imported.flaws().removeFirst();
        imported.customAbilities().removeFirst();
        var sheet = MAPPER.readTree(codec.exportJson(imported, false)).path("Charsheet");
        assertEquals("background", sheet.at("/backgrounds/0/foreign").asText());
        assertEquals("Contacts", sheet.at("/backgrounds/1/name").asText());
        assertEquals("flaw", sheet.at("/flaws/0/foreign").asText());
        assertEquals("Second (2pt)", sheet.at("/flaws/1").asText());
        assertEquals("ability", sheet.at("/customAbilities/0/foreign").asText());
        assertEquals("Second", sheet.at("/customAbilities/1/name").asText());
    }

    @Test
    void infersOnlyUnambiguousMissingV20TraitCosts() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                  "merits":["Ambidextrous", {"name":"Амбидекстр","source":"book"},
                            {"name":"Ambidextrous","cost":0}],
                  "flaws":["Bad Sight", "Bad Sight (3pt)", "Unknown trait"]},"Settings":{}}
                """);
        assertEquals(List.of(1, 1, 0), doc.merits().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
        assertEquals(List.of(0, 3, 0), doc.flaws().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
        JsonNode output = MAPPER.readTree(codec.exportJson(doc, false));
        assertEquals("book", output.at("/Charsheet/merits/1/source").asText());
        var again = codec.importJson(output.toString());
        assertEquals(List.of(1, 1, 0), again.merits().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
        assertEquals(List.of(0, 3, 0), again.flaws().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
        var report = VampireV20Rules.evaluate(doc, new SystemRegistry().require("vtm-v20"));
        assertEquals(2, report.freebies().meritCost());
    }

    @Test
    void infersCostForRussianNamesWithoutOptionalUmlaut() {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("{\"merits\":[\"Каскадер\"]}");
        assertEquals("Каскадер", imported.merits().getFirst().name());
        assertEquals(3, imported.merits().getFirst().cost());
    }

    @Test
    void recognizesCommonPointSuffixesOnImportedTraits() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","flaws":[
                  "Bad Sight (3 PTS.) ", "Плохое зрение (1 ОЧКО)",
                  "Плохое зрение (3 пункта )", "Other (5 очков)"
                ]}}
                """);
        assertEquals(List.of(3, 1, 3, 5), imported.flaws().stream()
                .map(CharacterDocument.CostedTrait::cost).toList());
        assertEquals(List.of("Bad Sight", "Плохое зрение", "Плохое зрение", "Other"),
                imported.flaws().stream().map(CharacterDocument.CostedTrait::name).toList());
        var exported = MAPPER.readTree(codec.exportJson(imported, false));
        assertEquals("Bad Sight (3 PTS.) ", exported.at("/Charsheet/flaws/0").asText());
        assertEquals(imported.flaws(), codec.importJson(exported.toString()).flaws());
    }

    @Test
    void doesNotInferV20CostsForForeignSystemsUsingTheFallbackManifest() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        for (String input : List.of(
                "{\"Charsheet\":{\"preset\":\"mage_v20\",\"merits\":[\"Ambidextrous\"]}}",
                "{\"systemId\":\"mta-v20\",\"merits\":[\"Ambidextrous\"]}")) {
            var imported = codec.importJson(input);
            assertEquals(0, imported.merits().getFirst().cost());
            var output = MAPPER.readTree(codec.exportJson(imported, false));
            assertEquals("Ambidextrous", output.at("/Charsheet/merits/0").asText());
            assertEquals(0, codec.importJson(output.toString()).merits().getFirst().cost());
        }
        for (String system : List.of("", "vtm-v20", "vtm_v20", "vampire_v20")) {
            var imported = codec.importJson("{\"systemId\":\"" + system
                    + "\",\"merits\":[\"Ambidextrous\"]}");
            assertEquals(1, imported.merits().getFirst().cost(), system);
        }
    }

    @Test
    void alternateVirtueExtensionPreservesForeignCollisions() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","_wodV20VirtueKinds":{
                  "conscience":{"foreign":true},"note":"keep"},
                  "_wodV20VirtueKinds:":{"conscience":"conviction","self_control":"instinct"}},
                  "Settings":{}}
                """);
        assertEquals(Map.of("conscience", "conviction", "self_control", "instinct"),
                imported.virtueKinds());
        JsonNode output = MAPPER.readTree(codec.exportJson(imported, false));
        assertTrue(output.at("/Charsheet/_wodV20VirtueKinds/conscience/foreign").asBoolean());
        assertEquals("keep", output.at("/Charsheet/_wodV20VirtueKinds/note").asText());
        assertEquals(imported.virtueKinds(), codec.importJson(output.toString()).virtueKinds());
    }

    @Test
    void roundTripsDisciplineAffiliationWithoutOverwritingForeignExtensions() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","disciplines":[
                  {"id":"d","name":"Auspex","value":1,
                   "_wodV20ClanDiscipline":{"foreign":true},"source":"keep"}
                ]},"Settings":{}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("clan-discipline.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            var before = doc.disciplines();
            var edited = new CharacterDocument.NamedTrait("d", "Auspex", 1, "", null, true);
            var saved = workspace.applyPatches(doc.id(), List.of(new TraitPatch("disciplines", null,
                    null, null, List.of(edited), null, null, before, null))).character();
            var exported = MAPPER.readTree(codec.exportJson(saved, false))
                    .at("/Charsheet/disciplines/0");
            assertTrue(exported.at("/_wodV20ClanDiscipline/foreign").asBoolean());
            assertTrue(exported.path("_wodV20ClanDiscipline:").asBoolean());
            assertEquals("keep", exported.path("source").asText());
            assertEquals(Boolean.TRUE, codec.importJson(codec.exportJson(saved, false))
                    .disciplines().getFirst().clanDiscipline());
        }
        var flat = codec.importJson("""
                {"disciplines":[{"name":"Auspex","value":1,"clanDiscipline":false}]}
                """);
        assertEquals(Boolean.FALSE, flat.disciplines().getFirst().clanDiscipline());
        assertEquals(Boolean.FALSE, codec.importJson(codec.exportJson(flat, false))
                .disciplines().getFirst().clanDiscipline());
    }

    @Test
    void restoresLegacyExportedSlotWithSpecialtyWithoutMovingForeignEntries() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","customAbilities":[
                  {"id":"talent1","name":"Dancing","value":4,"specialty":"Waltz"},
                  {"id":"skill1","name":"Foreign","value":2,"source":"keep"}
                ]},"Settings":{}}
                """);
        assertEquals("talent1", doc.customAbilities().getFirst().id());
        assertEquals("Waltz", doc.customAbilities().getFirst().specialty());
        assertFalse("skill1".equals(doc.customAbilities().getLast().id()));
        JsonNode sheet = MAPPER.readTree(codec.exportJson(doc, false)).path("Charsheet");
        assertEquals("Dancing", sheet.at("/abilitiesExtension/talentName1").asText());
        assertEquals("Waltz",
                sheet.at("/abilitiesExtension/_wodV20SlotSpecialties/talent1").asText());
        assertEquals("keep", sheet.at("/customAbilities/0/source").asText());
        assertEquals("talent1",
                codec.importJson(codec.exportJson(doc, false)).customAbilities().getFirst().id());
    }

    @Test
    void retainsSlotSpecialtyWhenItsNameAndRatingAreCleared() {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.customAbilities().add(new CharacterDocument.NamedTrait("talent1", "", 0, "Waltz"));
        var imported = codec.importJson(codec.exportJson(doc, false));
        assertEquals(List.of(new CharacterDocument.NamedTrait("talent1", "", 0, "Waltz")),
                imported.customAbilities());
    }

    @Test
    void roundTripsCustomSlotSpecialtiesWithoutMovingOrLosingForeignFields() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","abilitiesExtension":{
                  "talentName1":"Dancing","talentValue1":4,
                  "_wodV20SlotSpecialties":{"talent1":{"foreign":true},"source":"keep"}
                }},"Settings":{}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("slot-specialties.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var before = imported.customAbilities();
            var edited = new CharacterDocument.NamedTrait("talent1", "Dancing", 4, "Waltz");
            var updated = workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("customAbilities", null, null, null, List.of(edited), null, null,
                            before, null))).character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated, false)).path("Charsheet");
            assertEquals("Dancing", sheet.at("/abilitiesExtension/talentName1").asText());
            assertEquals(4, sheet.at("/abilitiesExtension/talentValue1").asInt());
            assertTrue(sheet.at("/abilitiesExtension/_wodV20SlotSpecialties/talent1/foreign")
                    .asBoolean());
            assertEquals("keep",
                    sheet.at("/abilitiesExtension/_wodV20SlotSpecialties/source").asText());
            assertEquals("Waltz",
                    sheet.at("/abilitiesExtension/_wodV20SlotSpecialties:/talent1").asText());
            assertFalse(sheet.path("customAbilities").isArray());
            var roundTrip = codec.importJson(codec.exportJson(updated, false));
            assertEquals(List.of(edited), roundTrip.customAbilities());
            var report = VampireV20Rules.evaluate(roundTrip, systems.require("vtm-v20"));
            assertEquals(3, report.abilityPriorities().stream()
                    .filter(group -> "talents".equals(group.groupId())).findFirst().orElseThrow()
                    .spent());
        }
    }

    @Test
    void largeImportedRatingsDoNotOverflowAssistantCalculations() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                  "attributes":{"strength":2147483647,"dexterity":2147483647,"stamina":-2147483648},
                  "abilities":{"alertness":-2147483648},
                  "virtues":{"conscience":2147483647,"self_control":2147483647},
                  "disciplines":[{"name":"One","value":2147483647},
                                 {"name":"Two","value":2147483647}],
                  "merits":[{"name":"One","cost":2147483647},{"name":"Two","cost":2147483647}],
                  "flaws":[{"name":"One","cost":2147483647},{"name":"Two","cost":2147483647}]
                },"Settings":{}}
                """);
        assertEquals(10, doc.humanity());
        var report = VampireV20Rules.evaluate(doc, systems.require("vtm-v20"));
        assertEquals(4_294_967_292L, report.attributePriorities().stream()
                .filter(group -> "physical".equals(group.groupId())).findFirst().orElseThrow()
                .spent());
        assertEquals(0, report.abilityPriorities().stream()
                .filter(group -> "talents".equals(group.groupId())).findFirst().orElseThrow()
                .spent());
        assertEquals(4_294_967_294L, report.disciplines().spent());
        assertEquals(4_294_967_294L, report.freebies().meritCost());
        assertEquals(4_294_967_294L, report.freebies().flawBonusRaw());
        assertEquals(7, report.freebies().flawBonus());
        assertEquals(10, report.baselineHumanity());
        assertTrue(report.freebies().remaining() < 0);
        assertTrue(report.issues().stream().anyMatch(issue -> "FLAW_CAP".equals(issue.code())));
        assertTrue(report.issues().stream().anyMatch(issue -> "TRAIT_MINIMUM".equals(issue.code())
                && "stamina".equals(issue.params().get("trait"))));
        assertTrue(report.issues().stream().anyMatch(issue -> "TRAIT_MINIMUM".equals(issue.code())
                && "alertness".equals(issue.params().get("trait"))));
        assertTrue(report.issues().stream().anyMatch(issue -> "VIRTUE_CAP".equals(issue.code())
                && "conscience".equals(issue.params().get("trait"))));
        var roundTrip = codec.importJson(codec.exportJson(doc, false));
        assertEquals(Integer.MIN_VALUE, roundTrip.attributes().get("stamina"));
        assertEquals(Integer.MAX_VALUE, roundTrip.merits().getFirst().cost());
    }

    @Test
    void generationChangesPersistAndRoundTripTheirAutomaticFlaws() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var doc = CharacterDocument.newVampireV20("generation-transitions", "Ёж");
        try (var storage = new StorageEngine(tempDir.resolve("generation-transitions.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            for (int generation : List.of(14, 15, 13, 14)) {
                workspace.applyPatches(doc.id(), List.of(
                        new TraitPatch("meta", "generation", null, generation, null, null, null)));
                var loaded = workspace.load(doc.id()).orElseThrow();
                int bonus = generation == 14 ? 2 : generation == 15 ? 4 : 0;
                assertEquals(generation, loaded.character().generation());
                assertEquals(bonus, loaded.report().freebies().flawBonus());
                assertEquals(bonus == 0 ? 0 : 1, loaded.character().flaws().size());
                if (bonus > 0) {
                    assertEquals(bonus, loaded.character().flaws().getFirst().cost());
                }
                var imported = codec.importJson(codec.exportJson(loaded.character(), false));
                assertEquals("Ёж", imported.name());
                assertEquals(generation, imported.generation());
                assertEquals(bonus, VampireV20Rules.evaluate(imported, systems.require("vtm-v20"))
                        .freebies().flawBonus());
            }
            var generationFlaw = workspace.load(doc.id()).orElseThrow().character().flaws()
                    .getFirst();
            var otherFlaw = new CharacterDocument.CostedTrait("other", "Other", 6);
            var withOtherFlaw = workspace.applyPatches(doc.id(),
                    List.of(new TraitPatch("flaws", null, null, null, null,
                            List.of(generationFlaw, otherFlaw), null)));
            assertEquals(8, withOtherFlaw.report().freebies().flawBonusRaw());
            assertEquals(7, withOtherFlaw.report().freebies().flawBonus());
            var fifteenth = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null)));
            assertEquals(10, fifteenth.report().freebies().flawBonusRaw());
            assertEquals(7, fifteenth.report().freebies().flawBonus());
            var thirteenth = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "generation", null, 13, null, null, null)));
            assertEquals(6, thirteenth.report().freebies().flawBonus());
            assertEquals("Other", thirteenth.character().flaws().getFirst().name());
        }
    }

    @Test
    void preservesDuplicateGenerationFlawDetailsAfterSwitchAndExport() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","profile":{"generation":"14"},"flaws":[
                  {"id":"first","name":"Fourteenth Generation","cost":2},
                  {"id":"second","name":"Четырнадцатое поколение","cost":2,"detail":"Пётр"}
                ]},"Settings":{}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("generation-duplicate.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null)));
            var loaded = workspace.load(imported.id()).orElseThrow();
            assertEquals(4, loaded.report().freebies().flawBonus());
            assertTrue(loaded.report().issues().stream()
                    .anyMatch(issue -> "GENERATION_FLAW_MISMATCH".equals(issue.code())));
            var roundTrip = codec.importJson(codec.exportJson(loaded.character(), false));
            assertEquals("Пётр", roundTrip.flaws().getFirst().detail());
            assertEquals(4,
                    VampireV20Rules.evaluate(roundTrip, systems.require("vtm-v20")).freebies()
                            .flawBonus());
        }
    }

    @Test
    void replacingGenerationFlawDoesNotReuseRemovedImportedTraitMetadata() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","profile":{"generation":"14"},"flaws":[
                  {"id":"generation-flaw-15","name":"Fourteenth Generation","cost":2,
                   "source":{"note":"only for the old flaw"}},
                  {"id":"other","name":"Other","cost":1,"source":"keep"}
                ]},"Settings":{}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("generation-flaw-metadata.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var changed = workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null))).character();
            assertTrue(changed.flaws().getLast().id().startsWith("generation-flaw-"));
            assertFalse("generation-flaw-15".equals(changed.flaws().getLast().id()));
            JsonNode flaws = MAPPER.readTree(codec.exportJson(changed, false))
                    .at("/Charsheet/flaws");
            assertEquals("keep", flaws.get(0).path("source").asText());
            assertTrue(flaws.get(1).isTextual());
            assertEquals("Пятнадцатое поколение (4pt)", flaws.get(1).asText());
            assertFalse(flaws.toString().contains("only for the old flaw"));
            workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("meta", "generation", null, 14, null, null, null)));
            changed = workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("meta", "generation", null, 15, null, null, null))).character();
            flaws = MAPPER.readTree(codec.exportJson(changed, false)).at("/Charsheet/flaws");
            assertEquals("keep", flaws.get(0).path("source").asText());
            assertTrue(flaws.get(1).isTextual());
            assertFalse(flaws.toString().contains("only for the old flaw"));
        }
    }

    @Test
    void editsImportedDuplicateTraitIdentifiersWithoutLosingExtensions() throws Exception {
        SystemRegistry systems = new SystemRegistry();
        InteropCodec codec = new InteropCodec(systems, null);
        CharacterDocument imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","disciplines":[
                  {"id":"same","name":"First","value":1,"source":"first"},
                  {"id":"same","name":"Second","value":2,"source":"second"},
                  {"id":"disciplines:1:same","name":"Third","value":3,"source":"third"}
                ],"flaws":[
                  {"id":"same","name":"Bad Sight","cost":1,"source":"first flaw"},
                  {"id":"same","name":"Bad Sight","cost":3,"source":"second flaw"}
                ]},"Settings":{}}
                """);
        var traits = imported.disciplines();
        assertEquals(3, traits.stream().map(CharacterDocument.NamedTrait::id).distinct().count());
        var edited = List.of(traits.get(0),
                new CharacterDocument.NamedTrait(traits.get(1).id(), "Changed", 4, ""),
                traits.get(2));
        var flaws = imported.flaws();
        assertEquals(2, flaws.stream().map(CharacterDocument.CostedTrait::id).distinct().count());
        var editedFlaws = List.of(flaws.get(0),
                new CharacterDocument.CostedTrait(flaws.get(1).id(), "Changed flaw", 2));
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("duplicate-traits.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var patch = new TraitPatch("disciplines", null, null, null, edited, null, null, traits,
                    null);
            var flawPatch = new TraitPatch("flaws", null, null, null, null, editedFlaws, null, null,
                    flaws);
            var updated = workspace.applyPatches(imported.id(), List.of(patch, flawPatch))
                    .character();
            var sheet = MAPPER.readTree(codec.exportJson(updated, true)).path("Charsheet");
            var exported = sheet.path("disciplines");
            assertEquals("First", exported.get(0).path("name").asText());
            assertEquals("first", exported.get(0).path("source").asText());
            assertEquals("Changed", exported.get(1).path("name").asText());
            assertEquals(4, exported.get(1).path("value").asInt());
            assertEquals("second", exported.get(1).path("source").asText());
            assertEquals("Third", exported.get(2).path("name").asText());
            assertEquals("third", exported.get(2).path("source").asText());
            assertEquals("first flaw", sheet.at("/flaws/0/source").asText());
            assertEquals("Changed flaw", sheet.at("/flaws/1/name").asText());
            assertEquals(2, sheet.at("/flaws/1/cost").asInt());
            assertEquals("second flaw", sheet.at("/flaws/1/source").asText());
        }
    }

    @Test
    void exportsImportedHealthArrayInVtmclFormat() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                "health":["bashing","lethal","aggravated","none","none","none","none"]}}
                """);
        assertEquals(List.of("bashing", "lethal", "aggravated", "none", "none", "none", "none"),
                doc.health());

        JsonNode health = MAPPER.readTree(codec.exportJson(doc, true)).at("/Charsheet/health");
        assertEquals(1, health.path("bruised").asInt());
        assertEquals(2, health.path("hurt").asInt());
        assertEquals(3, health.path("injured").asInt());
        assertEquals(doc.health(), codec.importJson(codec.exportJson(doc, true)).health());
    }

    @Test
    void importsNumericHealthArrayWithoutLosingDamage() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("{\"health\":[1,2,3,0]}");
        assertEquals(List.of("bashing", "lethal", "aggravated", "none", "none", "none", "none"),
                doc.health());
        assertEquals(doc.health(), codec.importJson(codec.exportJson(doc, true)).health());
    }

    @Test
    void importsNamedAndNumericTextDamageInHealthObject() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"health":{"bruised":"bashing","hurt":"2",
                "injured":"aggravated","source":"external"}}}
                """);
        assertEquals(List.of("bashing", "lethal", "aggravated", "none", "none", "none", "none"),
                doc.health());
        JsonNode output = MAPPER.readTree(codec.exportJson(doc, true));
        assertEquals("external", output.at("/Charsheet/health/source").asText());
        assertEquals(doc.health(), codec.importJson(output.toString()).health());
    }

    @Test
    void importsTextRatingsAndPreservesNonIntegerExtensionValues() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"attributes":{"strength":"4","externalRating":2.5,
                "externalCode":"004"},
                "abilities":{"animalken":"3"},"virtues":{"courage":"2"}}}
                """);
        assertEquals(4, doc.attributes().get("strength"));
        assertEquals(3, doc.abilities().get("animal_ken"));
        assertEquals(2, doc.virtues().get("courage"));
        JsonNode output = MAPPER.readTree(codec.exportJson(doc, true));
        assertEquals(2.5, output.at("/Charsheet/attributes/externalRating").asDouble());
        assertEquals("004", output.at("/Charsheet/attributes/externalCode").asText());
        assertEquals(4, output.at("/Charsheet/attributes/strength").asInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"profile\":[]}", "{\"state\":\"bad\"}", "{\"attributes\":[]}",
            "{\"abilities\":7}", "{\"virtues\":[]}", "{\"abilitiesExtension\":[]}",
            "{\"abilitiesExtension\":{\"talentName1\":{\"foreign\":true}}}",
            "{\"abilitiesExtension\":{\"skillValue2\":{\"rank\":2}}}",
            "{\"abilitiesExtension\":{\"talentValue2\":1.5}}",
            "{\"disciplines\":{}}", "{\"backgrounds\":\"bad\"}",
            "{\"merits\":{}}", "{\"flaws\":false}", "{\"health\":42}",
            "{\"profile\":{\"name\":{\"text\":\"A\"}}}",
            "{\"profile\":{\"generation\":{\"value\":13}}}",
            "{\"state\":{\"pathName\":[\"Humanity\"]}}",
            "{\"state\":{\"experience\":{\"total\":5}}}",
            "{\"state\":{\"humanity\":11}}", "{\"state\":{\"willpowerRating\":true}}",
            "{\"state\":{\"willpowerPool\":\"invalid\"}}", "{\"state\":{\"bloodpool\":-1}}",
            "{\"notes\":{\"richText\":\"A\"}}", "{\"characterImage\":{\"assetId\":\"a\"}}",
            "{\"attributes\":{\"strength\":\"invalid\"}}",
            "{\"abilities\":{\"animalken\":1.5}}",
            "{\"virtues\":{\"courage\":2147483648}}",
            "{\"health\":[4]}", "{\"health\":[\"other\"]}",
            "{\"health\":{\"bruised\":\"other\"}}", "{\"health\":{\"hurt\":99}}",
            "{\"health\":[0,0,0,0,0,0,0,1,1]}"
    })
    void rejectsUnsupportedKnownContainersBeforeCreatingACharacter(String sheet) {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        var error = assertThrows(IllegalArgumentException.class,
                () -> codec.importJson("{\"Charsheet\":" + sheet + "}"));
        assertEquals("JSON_SHEET_INVALID", error.getMessage());
    }

    @Test
    void acceptsValidTextStateRatingsAndPreservesUnknownStructuredFields() throws Exception {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var imported = codec.importJson("""
                {"Charsheet":{"profile":{"name":"A","foreign":{"data":1}},
                  "state":{"humanity":"7","willpowerRating":"5","willpowerPool":"4",
                    "bloodpool":"9","experience":"12 / 25","foreign":{"data":2}}}}
                """);
        assertEquals(7, imported.humanity());
        assertEquals(5, imported.willpowerPermanent());
        assertEquals(4, imported.willpowerTemporary());
        assertEquals(9, imported.bloodPool());
        var output = MAPPER.readTree(codec.exportJson(imported, false));
        assertEquals(1, output.at("/Charsheet/profile/foreign/data").asInt());
        assertEquals(2, output.at("/Charsheet/state/foreign/data").asInt());
        assertEquals("12 / 25", output.at("/Charsheet/state/experience").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"name\":[\"A\"]}", "{\"humanity\":\"bad\"}",
            "{\"willpower\":{\"permanent\":11}}", "{\"bloodPool\":1.5}"})
    void rejectsUnsupportedFlatScalarFields(String json) {
        var codec = new InteropCodec(new SystemRegistry(), null);
        assertEquals("JSON_SHEET_INVALID", assertThrows(IllegalArgumentException.class,
                () -> codec.importJson(json)).getMessage());
    }

    @Test
    void preservesAnOpaqueHealthExtensionWhenSavingExtraBruisedDamage() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        var imported = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20","health":{
                  "_wodV20ExtraBruised":{"source":"other application"}
                }},"Settings":{}}
                """);
        try (var storage = new StorageEngine(tempDir.resolve("extra-health.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            workspace.save(imported);
            var updated = workspace.applyPatches(imported.id(), List.of(
                    new TraitPatch("healthSlot", null, "lethal", 7, null, null, null))).character();
            JsonNode health = MAPPER.readTree(codec.exportJson(updated, false))
                    .at("/Charsheet/health");
            assertEquals("other application", health.at("/_wodV20ExtraBruised/source").asText());
            assertEquals(2, health.path("_wodV20ExtraBruised:").asInt());
            assertEquals("lethal",
                    codec.importJson(codec.exportJson(updated, false)).health().get(7));
        }
    }

    @Test
    void importsAnEightCellHealthArrayAndExportsTheExtraLevel() {
        var codec = new InteropCodec(new SystemRegistry(), null);
        var doc = codec.importJson("{\"health\":[0,1,2,3,0,0,0,2]}");
        assertEquals("lethal", doc.health().get(7));
        assertEquals(doc.health(), codec.importJson(codec.exportJson(doc, false)).health());
    }

    @Test
    void acceptsEmptyOptionalContainers() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"profile":null,"state":null,"attributes":null,
                "abilitiesExtension":null,"health":null}}
                """);
        JsonNode output = MAPPER.readTree(codec.exportJson(doc, true));
        assertTrue(output.at("/Charsheet/profile").isObject());
        assertTrue(output.at("/Charsheet/health").isObject());
    }

    @Test
    void importsTextRatingInCustomAbilitySlot() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"abilitiesExtension":{"talentName1":"Dance","talentValue1":"3"}}}
                """);
        assertEquals(3, doc.customAbilities().getFirst().value());
        assertEquals(3, MAPPER.readTree(codec.exportJson(doc, true))
                .at("/Charsheet/abilitiesExtension/talentValue1").asInt());
    }

    @Test
    void editsAndPreservesFreeformExperience() throws Exception {
        SystemRegistry systems = new SystemRegistry();
        InteropCodec codec = new InteropCodec(systems, null);
        try (InputStream input = getClass().getResourceAsStream("/fixtures/vtmcl/vtm-v20.json");
                StorageEngine storage = new StorageEngine(tempDir.resolve("experience.sqlite"))) {
            CharacterDocument doc = codec.importJson(
                    new String(input.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("12 / 25", doc.experienceText());
            ObjectNode legacy = MAPPER.valueToTree(doc);
            legacy.remove("experienceText");
            assertEquals("12 / 25",
                    MAPPER.treeToValue(legacy, CharacterDocument.class).experienceText());
            legacy.put("experienceTotal", 15);
            assertEquals("15",
                    MAPPER.treeToValue(legacy, CharacterDocument.class).experienceText());
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            workspace.save(doc);
            TraitPatch patch = new TraitPatch("experienceText", null, "13 / 25", null, null, null,
                    null);
            workspace.applyPatches(doc.id(), List.of(patch));
            CharacterDocument saved = workspace.load(doc.id()).orElseThrow().character();
            assertEquals("13 / 25", saved.experienceText());
            assertEquals("13 / 25", MAPPER.readTree(codec.exportJson(saved, true))
                    .at("/Charsheet/state/experience").asText());
            assertEquals("13 / 25",
                    codec.importJson(codec.exportJson(saved, true)).experienceText());
        }
    }

    @Test
    void unrelatedEditPreservesImportedBloodPoolAboveGenerationLimit() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("imported-blood.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20","profile":{"generation":"13th"},
                    "state":{"bloodpool":15}},"Settings":{}}
                    """);
            assertEquals(15, doc.bloodPool());
            workspace.save(doc);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "name", "Updated", null, null, null, null)));
            assertTrue(updated.report().issues().stream()
                    .anyMatch(issue -> "BLOOD_POOL_CAP".equals(issue.code())));
            CharacterDocument saved = workspace.load(doc.id()).orElseThrow().character();
            assertEquals(15, saved.bloodPool());
            assertEquals(15, MAPPER.readTree(codec.exportJson(saved, true))
                    .at("/Charsheet/state/bloodpool").asInt());
        }
    }

    @Test
    void communalHavenAspectsHaveIndependentRatingsAndRoundTrip() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("communal-haven.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            var dictionary = systems.require("vtm-v20").dictionaries().get("vtm_v20_backgrounds");
            assertTrue(
                    dictionary.containsAll(List.of("communal_haven_luxury", "communal_haven_size",
                            "communal_haven_security")));
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            String id = workspace.create("vtm-v20", "Test").character().id();
            var aspects = List.of(
                    new CharacterDocument.NamedTrait("h1", "Communal Haven Luxury", 1, ""),
                    new CharacterDocument.NamedTrait("h2", "Communal Haven Size", 2, ""),
                    new CharacterDocument.NamedTrait("h3", "Communal Haven Security", 3, ""));
            var updated = workspace.applyPatches(id, List.of(
                    new TraitPatch("backgrounds", null, null, null, aspects, null, null)));
            assertEquals(6, updated.report().backgrounds().spent());
            var imported = codec.importJson(codec.exportJson(updated.character(), true));
            assertEquals(List.of("Communal Haven Luxury", "Communal Haven Size",
                            "Communal Haven Security"),
                    imported.backgrounds().stream().map(CharacterDocument.NamedTrait::name)
                            .toList());
            assertEquals(List.of(1, 2, 3), imported.backgrounds().stream()
                    .map(CharacterDocument.NamedTrait::value).toList());
        }
    }

    @Test
    void domainAspectsHaveIndependentRatingsAndRoundTrip() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("domain-aspects.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            assertTrue(systems.require("vtm-v20").dictionaries().get("vtm_v20_backgrounds")
                    .containsAll(List.of("domain_size", "domain_security")));
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            String id = workspace.create("vtm-v20", "Test").character().id();
            var aspects = List.of(new CharacterDocument.NamedTrait("d1", "Domain Size", 1, ""),
                    new CharacterDocument.NamedTrait("d2", "Domain Security", 2, ""));
            var updated = workspace.applyPatches(id, List.of(
                    new TraitPatch("backgrounds", null, null, null, aspects, null, null)));
            assertEquals(3, updated.report().backgrounds().spent());
            var imported = codec.importJson(codec.exportJson(updated.character(), true));
            assertEquals(List.of("Domain Size", "Domain Security"), imported.backgrounds().stream()
                    .map(CharacterDocument.NamedTrait::name).toList());
            assertEquals(List.of(1, 2), imported.backgrounds().stream()
                    .map(CharacterDocument.NamedTrait::value).toList());
        }
    }

    @Test
    void sectStatusesCanBeTrackedIndependentlyAndRoundTrip() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("sect-status.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            assertTrue(systems.require("vtm-v20").dictionaries().get("vtm_v20_backgrounds")
                    .containsAll(List.of("status", "status_camarilla", "status_sabbat",
                            "anarch_status")));
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            InteropCodec codec = new InteropCodec(systems, null);
            String id = workspace.create("vtm-v20", "Test").character().id();
            var statuses = List.of(
                    new CharacterDocument.NamedTrait("s1", "Status Camarilla", 2, ""),
                    new CharacterDocument.NamedTrait("s2", "Status Sabbat", 1, ""));
            var updated = workspace.applyPatches(id, List.of(
                    new TraitPatch("backgrounds", null, null, null, statuses, null, null)));
            assertEquals(3, updated.report().backgrounds().spent());
            var imported = codec.importJson(codec.exportJson(updated.character(), true));
            assertEquals(List.of("Status Camarilla", "Status Sabbat"),
                    imported.backgrounds().stream()
                            .map(CharacterDocument.NamedTrait::name).toList());
            assertEquals(List.of(2, 1), imported.backgrounds().stream()
                    .map(CharacterDocument.NamedTrait::value).toList());
        }
    }

    @Test
    void warnsAboutImportedExcessWillpowerWithoutDiscardingIt() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("imported-willpower.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "state":{"willpowerRating":2,"willpowerPool":7}},"Settings":{}}
                    """);
            workspace.save(doc);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "name", "Updated", null, null, null, null)));
            assertTrue(updated.report().issues().stream().anyMatch(issue ->
                    "WILLPOWER_POOL_CAP".equals(issue.code())
                            && issue.params().get("value").equals(7)
                            && issue.params().get("cap").equals(2)));
            assertEquals(7, MAPPER.readTree(codec.exportJson(updated.character(), true))
                    .at("/Charsheet/state/willpowerPool").asInt());
            var corrected = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("willpowerTemporary", null, null, 2, null, null, null)));
            assertTrue(corrected.report().issues().stream()
                    .noneMatch(issue -> "WILLPOWER_POOL_CAP".equals(issue.code())));
        }
    }

    @Test
    void changingGenerationWarnsAboutDisciplineCapAndPreservesRating() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("generation.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, new SystemRegistry());
            CharacterDocument doc = CharacterDocument.newVampireV20("generation-test", "Test");
            workspace.save(doc);
            var discipline = new CharacterDocument.NamedTrait("d", "Presence", 6, "");
            var customAbility = new CharacterDocument.NamedTrait("talent1", "Custom", 6, "");
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "generation", null, 7, null, null, null),
                    new TraitPatch("bloodPool", null, null, 20, null, null, null),
                    new TraitPatch("disciplines", null, null, null, List.of(discipline), null,
                            null),
                    new TraitPatch("customAbilities", null, null, null, List.of(customAbility),
                            null, null)));
            var changed = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "generation", null, 13, null, null, null)));
            assertEquals(10, changed.character().bloodPool());
            assertEquals(6, changed.character().disciplines().getFirst().value());
            assertEquals(6, changed.character().customAbilities().getFirst().value());
            assertTrue(changed.report().issues().stream()
                    .anyMatch(issue -> "TRAIT_CAP".equals(issue.code())
                            && "Presence".equals(issue.params().get("trait"))));
            var renamed = new CharacterDocument.NamedTrait("d", "Presence renamed", 6, "");
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("disciplines", null, null, null, List.of(renamed), null, null)));
            assertEquals(6,
                    workspace.load(doc.id()).orElseThrow().character().disciplines().getFirst()
                            .value());
            var increased = new CharacterDocument.NamedTrait("d", "Presence renamed", 7, "");
            var clamped = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("disciplines", null, null, null, List.of(increased), null,
                            null)));
            assertEquals(5, clamped.character().disciplines().getFirst().value());
        }
    }

    @Test
    void temporaryWillpowerCannotExceedPermanentRating() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("willpower.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, new SystemRegistry());
            CharacterDocument doc = CharacterDocument.newVampireV20("willpower-test", "Test");
            workspace.save(doc);
            TraitPatch permanent = new TraitPatch("willpowerPermanent", null, null, 3, null, null,
                    null);
            TraitPatch temporary = new TraitPatch("willpowerTemporary", null, null, 8, null, null,
                    null);
            CharacterDocument updated = workspace.applyPatches(doc.id(),
                            List.of(permanent, temporary))
                    .character();
            assertEquals(3, updated.willpowerTemporary());
            assertEquals(3,
                    workspace.load(doc.id()).orElseThrow().character().willpowerTemporary());
        }
    }

    @Test
    void preservesMultipleHealthChangesAcrossStorageAndJson() {
        SystemRegistry systems = new SystemRegistry();
        InteropCodec codec = new InteropCodec(systems, null);
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("health.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = CharacterDocument.newVampireV20("health-test", "Test");
            workspace.save(doc);
            List<String> first = List.of("bashing", "none", "none", "none", "none", "none", "none");
            List<String> second = List.of("bashing", "lethal", "aggravated", "none", "none", "none",
                    "none");
            workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("health", null, null, null, null, null, first),
                    new TraitPatch("health", null, null, null, null, null, second)));
            CharacterDocument saved = workspace.load(doc.id()).orElseThrow().character();
            assertEquals(second, saved.health());
            assertEquals(second, codec.importJson(codec.exportJson(saved, true)).health());
        }
    }

    @Test
    void persistsFreebieMode() {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("modes.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, new SystemRegistry());
            CharacterDocument doc = CharacterDocument.newVampireV20("mode-test", "Test");
            workspace.save(doc);
            TraitPatch patch = new TraitPatch("mode", null, "freebie", null, null, null, null);
            assertEquals("freebie", workspace.applyPatches(doc.id(), List.of(patch))
                    .character().mode());
            assertEquals("freebie", workspace.load(doc.id()).orElseThrow().character().mode());
        }
    }

    @Test
    void exportsNewSheetWithAppVersionAndUndatedFileName() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = CharacterDocument.newVampireV20("internal", "Лис /夜?");
        String json = codec.exportJson(doc, true);
        JsonNode root = MAPPER.readTree(json);
        assertEquals(List.of("Version", "Charsheet", "Settings"), keys(root));
        assertEquals(APP_VERSION, root.path("Version").asText());
        assertEquals("vampire_v20", root.at("/Charsheet/preset").asText());
        assertEquals("13th", root.at("/Charsheet/profile/generation").asText());
        assertEquals("0", root.at("/Charsheet/state/experience").textValue());
        assertEquals(10, root.at("/Charsheet/state/bloodpool").intValue());
        assertTrue(root.at("/Settings/charsheetBackImage_v2").asText()
                .startsWith("data:image/webp;base64,"));
        assertTrue(json.startsWith("{\n  \"Version\": \""));
        assertTrue(json.contains("\"disciplines\": []"));
        assertFalse(json.contains("internal"));
        assertEquals("vampire_v20_Лис 夜.json", codec.fileName(doc));
    }

    @ParameterizedTest
    @ValueSource(strings = {"vampire_v20", "vampire_da_v20", "vampire_v3_revised",
            "hunter_v20", "changeling_v20", "mage_v20"})
    void preservesOriginalSheetAcrossStorageAndEdits(String preset) throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/fixtures/vtmcl/vtm-v20.json");
                StorageEngine storage = new StorageEngine(tempDir.resolve("sheet.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            InteropCodec codec = new InteropCodec(systems, null);
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("vampire_v20", preset);
            ObjectNode reference = (ObjectNode) MAPPER.readTree(json);
            CharacterDocument doc = codec.importJson(json);
            assertEquals("Лис", doc.name());
            assertEquals(4, doc.generation());
            assertEquals(3, doc.abilities().get("animal_ken"));
            assertEquals("Dance", doc.customAbilities().getFirst().name());
            assertEquals(1, doc.flaws().getFirst().cost());
            assertEquals("aggravated", doc.health().getFirst());
            workspace.save(doc);
            CharacterDocument loaded = workspace.load(doc.id()).orElseThrow().character();
            reference.put("Version", APP_VERSION);
            assertEquals(reference, MAPPER.readTree(codec.exportJson(loaded, true)));

            TraitPatch rename = new TraitPatch("meta", "name", "Лиса", null, null, null, null);
            CharacterDocument edited = workspace.applyPatches(doc.id(), List.of(rename))
                    .character();
            reference.withObject("/Charsheet/profile").put("name", "Лиса");
            assertEquals(preset + "_Лиса.json", codec.fileName(edited));
            assertEquals(reference, MAPPER.readTree(codec.exportJson(edited, true)));
        }
    }

    @Test
    void retainsUnknownCostedTraitFieldsAfterEditing() throws Exception {
        String input = """
                {"Version":"test","Charsheet":{"preset":"vampire_v20",
                "merits":[{"id":"m1","name":"Old","cost":1,"source":"book"}],
                "flaws":[{"name":"Flaw","cost":2,"extra":{"page":10}}]},"Settings":{}}
                """;
        SystemRegistry systems = new SystemRegistry();
        InteropCodec codec = new InteropCodec(systems, null);
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("costed.sqlite"))) {
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson(input);
            workspace.save(doc);
            TraitPatch merit = new TraitPatch("merits", null, null, null, null,
                    List.of(new CharacterDocument.CostedTrait("m1", "New", 3)), null);
            TraitPatch flaw = new TraitPatch("flaws", null, null, null, null,
                    List.of(new CharacterDocument.CostedTrait("flaws0", "Flaw", 4)), null);
            CharacterDocument updated = workspace.applyPatches(doc.id(), List.of(merit, flaw))
                    .character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated, true)).path("Charsheet");
            assertEquals("New", sheet.at("/merits/0/name").asText());
            assertEquals(3, sheet.at("/merits/0/cost").asInt());
            assertEquals("book", sheet.at("/merits/0/source").asText());
            assertEquals(4, sheet.at("/flaws/0/cost").asInt());
            assertEquals(10, sheet.at("/flaws/0/extra/page").asInt());
        }
    }

    @Test
    void preservesNestedExtensionsFromFlatJson() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("flat-extensions.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"system":"vtm_v20",
                    "attributeSpecialties":{"strength":"Old","extension":{"book":"A"}},
                    "disciplines":[{"id":"d","name":"Presence","value":2,"source":{"book":"B"}}],
                    "merits":[{"id":"m","name":"Merit","cost":1,"source":{"book":"C"}}]}
                    """);
            workspace.save(doc);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("attributeSpecialty", "strength", "New", null, null, null,
                            null)));
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated.character(), true))
                    .path("Charsheet");
            assertEquals("New", sheet.at("/attributeSpecialties/strength").asText());
            assertEquals("A", sheet.at("/attributeSpecialties/extension/book").asText());
            assertEquals("B", sheet.at("/disciplines/0/source/book").asText());
            assertEquals("C", sheet.at("/merits/0/source/book").asText());
        }
    }

    @Test
    void preservesFlatAbilityGroupsAndOpaqueGroupExtensions() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("flat-ability-group.sqlite"))) {
            var systems = new SystemRegistry();
            var codec = new InteropCodec(systems, null);
            var workspace = new CharacterWorkspace(storage, systems);
            var imported = codec.importJson("""
                    {"systemId":"vtm-v20","customAbilities":[
                      {"id":"a","name":"Dancing","value":3,"specialty":"",
                       "abilityGroup":"talents","_wodV20AbilityGroup":{"foreign":true}}]}
                    """);
            assertEquals("talents", imported.customAbilities().getFirst().abilityGroup());
            assertEquals(3, VampireV20Rules.evaluate(imported, systems.require("vtm-v20"))
                    .abilityPriorities().stream().filter(group -> "talents".equals(group.groupId()))
                    .findFirst().orElseThrow().spent());
            workspace.save(imported);
            var edited = new CharacterDocument.NamedTrait("a", "Dancing", 3, "", "skills");
            var saved = workspace.applyPatches(imported.id(),
                    List.of(new TraitPatch("customAbilities", null,
                            null, null, List.of(edited), null, null))).character();
            String json = codec.exportJson(saved, false);
            JsonNode item = MAPPER.readTree(json).at("/Charsheet/customAbilities/0");
            assertEquals("skills", item.path("abilityGroup").asText());
            assertTrue(item.at("/_wodV20AbilityGroup/foreign").asBoolean());
            assertEquals("skills",
                    codec.importJson(json).customAbilities().getFirst().abilityGroup());
        }
    }

    @Test
    void addsAbilityGroupWithoutOverwritingForeignExtensionValues() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("foreign-ability-group.sqlite"))) {
            var systems = new SystemRegistry();
            var codec = new InteropCodec(systems, null);
            var workspace = new CharacterWorkspace(storage, systems);
            var imported = codec.importJson("""
                    {"Charsheet":{"customAbilities":[{"id":"a","name":"Dancing","value":2,
                     "abilityGroup":{"foreign":1},"_wodV20AbilityGroup":{"foreign":2}}]}}
                    """);
            workspace.save(imported);
            var edited = new CharacterDocument.NamedTrait("a", "Dancing", 2, "", "skills");
            var saved = workspace.applyPatches(imported.id(),
                    List.of(new TraitPatch("customAbilities", null,
                            null, null, List.of(edited), null, null))).character();
            String json = codec.exportJson(saved, false);
            JsonNode item = MAPPER.readTree(json).at("/Charsheet/customAbilities/0");
            assertEquals(1, item.at("/abilityGroup/foreign").asInt());
            assertEquals(2, item.at("/_wodV20AbilityGroup/foreign").asInt());
            assertEquals("skills", item.path("_wodV20AbilityGroup:").asText());
            var reimported = codec.importJson(json);
            assertEquals("skills", reimported.customAbilities().getFirst().abilityGroup());
            workspace.save(reimported);
            var cleared = new CharacterDocument.NamedTrait("a", "Dancing", 2, "");
            var updated = workspace.applyPatches(reimported.id(),
                    List.of(new TraitPatch("customAbilities", null,
                            null, null, List.of(cleared), null, null))).character();
            JsonNode clearedItem = MAPPER.readTree(codec.exportJson(updated, false))
                    .at("/Charsheet/customAbilities/0");
            assertEquals(1, clearedItem.at("/abilityGroup/foreign").asInt());
            assertEquals(2, clearedItem.at("/_wodV20AbilityGroup/foreign").asInt());
            assertFalse(clearedItem.has("_wodV20AbilityGroup:"));
        }
    }

    @ParameterizedTest
    @CsvSource({"da-vampire,vampire_da_v20", "vtm-revised,vampire_v3_revised",
            "hh2,hunter_v20", "ctd-v20,changeling_v20", "mta-v20,mage_v20",
            "third-party-system,third-party-system"})
    void preservesForeignSystemIdentityFromFlatFiles(String systemId, String expectedPreset)
            throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument imported = codec.importJson(
                "{\"systemId\":\"" + systemId + "\",\"name\":\"Test\"}");
        String exported = codec.exportJson(imported, true);
        assertEquals(expectedPreset, MAPPER.readTree(exported).at("/Charsheet/preset").asText());
        assertEquals(expectedPreset,
                MAPPER.readTree(codec.exportJson(codec.importJson(exported), true))
                        .at("/Charsheet/preset").asText());
    }

    @Test
    void preservesLegacySystemFieldAndDoesNotFlagVampireAliases() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        var foreign = codec.importJson("{\"system\":\"mage_v20\"}");
        assertEquals("mage_v20", MAPPER.readTree(codec.exportJson(foreign, true))
                .at("/Charsheet/preset").asText());
        for (String alias : List.of("vtm-v20", "vtm_v20", "vampire_v20")) {
            var vampire = codec.importJson("{\"system\":\"" + alias + "\"}");
            assertEquals("vampire_v20", MAPPER.readTree(codec.exportJson(vampire, true))
                    .at("/Charsheet/preset").asText());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void preservesOpaqueListItemsWithoutTurningThemIntoTraits(boolean nativeFile) throws Exception {
        String content = """
                "backgrounds":[{"name":"Allies","value":2},"external",{"extension":{"id":7}}],
                "merits":["Merit (1pt)",42,{"extension":{"id":8}}],
                "customAbilities":[{"name":"Dance","value":2},false,{"extension":{"id":9}}]
                """;
        String json = nativeFile
                ? "{\"Charsheet\":{\"preset\":\"vampire_v20\"," + content + "},\"Settings\":{}}"
                : "{\"system\":\"vtm-v20\"," + content + "}";
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("opaque-" + nativeFile + ".sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson(json);
            assertEquals(1, doc.backgrounds().size());
            assertEquals(1, doc.merits().size());
            assertEquals(1, doc.customAbilities().size());
            workspace.save(doc);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "name", "Updated", null, null, null, null)));
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated.character(), true))
                    .path("Charsheet");
            assertEquals("external", sheet.at("/backgrounds/1").asText());
            assertEquals(7, sheet.at("/backgrounds/2/extension/id").asInt());
            assertEquals(42, sheet.at("/merits/1").asInt());
            assertEquals(8, sheet.at("/merits/2/extension/id").asInt());
            assertTrue(sheet.at("/customAbilities/1").isBoolean());
            assertEquals(9, sheet.at("/customAbilities/2/extension/id").asInt());

            var cleared = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("backgrounds", null, null, null, List.of(), null, null),
                    new TraitPatch("merits", null, null, null, null, List.of(), null),
                    new TraitPatch("customAbilities", null, null, null, List.of(), null, null)));
            sheet = MAPPER.readTree(codec.exportJson(cleared.character(), true)).path("Charsheet");
            assertEquals("external", sheet.at("/backgrounds/0").asText());
            assertEquals(7, sheet.at("/backgrounds/1/extension/id").asInt());
            assertEquals(42, sheet.at("/merits/0").asInt());
            assertEquals(8, sheet.at("/merits/1/extension/id").asInt());
            assertTrue(sheet.at("/customAbilities/0").isBoolean());
            assertEquals(9, sheet.at("/customAbilities/1/extension/id").asInt());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void preservesNonstandardNamedListEntriesAsOpaque(boolean nativeFile) throws Exception {
        String content = """
                "backgrounds":[{"name":"Allies","value":2},
                  {"name":"Structured","value":{"rank":3}},
                  {"name":"Negative","value":-1},
                  {"name":"Special","value":2,"specialty":{"custom":true}}],
                "merits":["Merit (1pt)",{"name":"Variable","cost":{"min":1,"max":3}}],
                "customAbilities":[{"name":"Dance","value":2},
                  {"name":"External","value":2.5}]
                """;
        String json = nativeFile ? "{\"Charsheet\":{" + content + "}}" : "{" + content + "}";
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("structured-" + nativeFile + ".sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson(json);
            assertEquals(2, doc.backgrounds().size());
            assertEquals(1, doc.merits().size());
            assertEquals(1, doc.customAbilities().size());
            workspace.save(doc);
            CharacterDocument edited = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("meta", "name", "Updated", null, null, null, null))).character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(edited, true)).path("Charsheet");
            assertEquals(3, sheet.at("/backgrounds/1/value/rank").asInt());
            assertEquals(-1, sheet.at("/backgrounds/2/value").asInt());
            assertTrue(sheet.at("/backgrounds/3/specialty/custom").asBoolean());
            assertEquals(3, sheet.at("/merits/1/cost/max").asInt());
            assertEquals(2.5, sheet.at("/customAbilities/1/value").asDouble());

            CharacterDocument cleared = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("backgrounds", null, null, null, List.of(), null, null),
                            new TraitPatch("merits", null, null, null, null, List.of(), null),
                            new TraitPatch("customAbilities", null, null, null, List.of(), null,
                                    null)))
                    .character();
            JsonNode afterRemoval = MAPPER.readTree(codec.exportJson(cleared, true))
                    .path("Charsheet");
            assertEquals(3, afterRemoval.at("/backgrounds/0/value/rank").asInt());
            assertEquals(3, afterRemoval.at("/merits/0/cost/max").asInt());
            assertEquals(2.5, afterRemoval.at("/customAbilities/0/value").asDouble());
        }
    }

    @Test
    void preservesUnknownSpecialtyFieldsAfterEditing() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("specialties.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "attributeSpecialties":{"strength":"Old","extension":{"book":"A"}},
                    "abilitySpecialties":{"drive":"Old","extension":{"book":"B"}}},"Settings":{}}
                    """);
            workspace.save(doc);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("attributeSpecialty", "strength", "New", null, null, null, null),
                    new TraitPatch("abilitySpecialty", "drive", "New", null, null, null, null)));
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated.character(), true))
                    .path("Charsheet");
            assertEquals("New", sheet.at("/attributeSpecialties/strength").asText());
            assertEquals("A", sheet.at("/attributeSpecialties/extension/book").asText());
            assertEquals("New", sheet.at("/abilitySpecialties/drive").asText());
            assertEquals("B", sheet.at("/abilitySpecialties/extension/book").asText());
        }
    }

    @Test
    void renamingImportedMeritDoesNotChangeItsOverLimitCost() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("cost-cap.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "merits":[{"id":"m","name":"Original","cost":20,"source":"external"}]},
                    "Settings":{}}
                    """);
            workspace.save(doc);
            var renamed = new CharacterDocument.CostedTrait("m", "Renamed", 20);
            var saved = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("merits", null, null, null, null, List.of(renamed),
                             null)))
                    .character();
            assertEquals(20, saved.merits().getFirst().cost());
            JsonNode merit = MAPPER.readTree(codec.exportJson(saved, true))
                    .at("/Charsheet/merits/0");
            assertEquals("Renamed", merit.path("name").asText());
            assertEquals(20, merit.path("cost").asInt());
            assertEquals("external", merit.path("source").asText());
            var increased = new CharacterDocument.CostedTrait("m", "Renamed", 21);
            var clamped = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("merits", null, null, null, null, List.of(increased), null)));
            assertEquals(15, clamped.character().merits().getFirst().cost());
        }
    }

    @Test
    void importsBlankTraitIdsAsEditableAndPreservesExtensions() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("blank-trait-ids.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "disciplines":[{"id":" ","name":"First","value":1,"source":"A"},
                                   {"id":"disciplines0","name":"Second","value":2,"source":"B"}],
                    "merits":[{"id":"","name":"Merit","cost":1,"source":"C"}]}}
                    """);
            assertFalse(doc.disciplines().getFirst().id().isBlank());
            assertFalse(doc.disciplines().getFirst().id().equals(doc.disciplines().getLast().id()));
            assertFalse(doc.merits().getFirst().id().isBlank());
            workspace.save(doc);
            var first = doc.disciplines().getFirst();
            var edited = new CharacterDocument.NamedTrait(first.id(), first.name(), 3,
                    first.specialty());
            var merit = doc.merits().getFirst();
            var editedMerit = new CharacterDocument.CostedTrait(merit.id(), merit.name(), 2);
            var updated = workspace.applyPatches(doc.id(), List.of(
                    new TraitPatch("disciplines", null, null, null,
                            List.of(edited, doc.disciplines().getLast()), null, null,
                            doc.disciplines(), null),
                    new TraitPatch("merits", null, null, null, null, List.of(editedMerit), null,
                            null, doc.merits()))).character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(updated, true)).path("Charsheet");
            assertEquals(3, sheet.at("/disciplines/0/value").asInt());
            assertEquals("A", sheet.at("/disciplines/0/source").asText());
            assertEquals("B", sheet.at("/disciplines/1/source").asText());
            assertEquals(2, sheet.at("/merits/0/cost").asInt());
            assertEquals("C", sheet.at("/merits/0/source").asText());
        }
    }

    @Test
    void preservesEntriesWithDuplicateExternalIds() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        CharacterDocument doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                "disciplines":[{"id":"same","name":"First","value":1,"source":"A"},
                               {"id":"same","name":"Second","value":2,"source":"B"}],
                "merits":[{"id":"same","name":"First merit","cost":1,"source":"C"},
                          {"id":"same","name":"Second merit","cost":2,"source":"D"}]},"Settings":{}}
                """);
        assertFalse(doc.disciplines().get(0).id().equals(doc.disciplines().get(1).id()));
        assertFalse(doc.merits().get(0).id().equals(doc.merits().get(1).id()));
        JsonNode sheet = MAPPER.readTree(codec.exportJson(doc, true)).path("Charsheet");
        assertEquals("First", sheet.at("/disciplines/0/name").asText());
        assertEquals("A", sheet.at("/disciplines/0/source").asText());
        assertEquals("Second", sheet.at("/disciplines/1/name").asText());
        assertEquals("B", sheet.at("/disciplines/1/source").asText());
        assertEquals("C", sheet.at("/merits/0/source").asText());
        assertEquals("D", sheet.at("/merits/1/source").asText());
    }

    @Test
    void preservesCustomAbilityWhenItsIdMatchesAStandardSlot() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("custom-slot.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "abilitiesExtension":{"talentName1":"Slot","talentValue1":2},
                    "customAbilities":[{"id":"talent1","name":"Foreign","value":3,
                    "source":{"book":"External"}}]},"Settings":{}}
                    """);
            assertEquals(2, doc.customAbilities().size());
            assertFalse(
                    doc.customAbilities().get(0).id().equals(doc.customAbilities().get(1).id()));
            workspace.save(doc);
            var editedSlot = new CharacterDocument.NamedTrait("talent1", "Edited", 2, "");
            var saved = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("customAbilities", null, null, null,
                                    List.of(editedSlot, doc.customAbilities().get(1)), null, null)))
                    .character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(saved, true)).path("Charsheet");
            assertEquals("Edited", sheet.at("/abilitiesExtension/talentName1").asText());
            assertEquals("Foreign", sheet.at("/customAbilities/0/name").asText());
            assertEquals("talent1", sheet.at("/customAbilities/0/id").asText());
            assertEquals("External", sheet.at("/customAbilities/0/source/book").asText());
            CharacterDocument reimported = codec.importJson(codec.exportJson(saved, true));
            assertEquals(List.of("Edited", "Foreign"), reimported.customAbilities().stream()
                    .map(CharacterDocument.NamedTrait::name).toList());
        }
    }

    @Test
    void preservesUnknownFieldsOnCustomAbilityObjects() throws Exception {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        String input = """
                {"Version":"test","Charsheet":{"preset":"vampire_v20",
                "customAbilities":[{"id":"foreign","name":"Dancing","value":3,
                "source":{"book":"External"}}]},"Settings":{}}
                """;
        CharacterDocument doc = codec.importJson(input);
        JsonNode sheet = MAPPER.readTree(codec.exportJson(doc, true)).path("Charsheet");
        assertEquals("Dancing", sheet.at("/customAbilities/0/name").asText());
        assertEquals(3, sheet.at("/customAbilities/0/value").asInt());
        assertEquals("External", sheet.at("/customAbilities/0/source/book").asText());
    }

    @Test
    void exportFileNameDoesNotSplitASupplementaryCharacter() {
        InteropCodec codec = new InteropCodec(new SystemRegistry(), null);
        String prefix = "vampire_v20_";
        assertEquals(prefix + "Ёжик.json",
                codec.fileName(CharacterDocument.newVampireV20("id", "Ёжик")));
        String name = "A".repeat(249 - prefix.length()) + "🦇" + "Z";
        String result = codec.fileName(CharacterDocument.newVampireV20("id", name));
        assertEquals(prefix + "A".repeat(249 - prefix.length()) + ".json", result);
        assertTrue(result.length() <= 255);
        String fits = "A".repeat(248 - prefix.length()) + "🦇Z";
        assertEquals(prefix + "A".repeat(248 - prefix.length()) + "🦇.json",
                codec.fileName(CharacterDocument.newVampireV20("id", fits)));
    }

    @Test
    void chosenFlawCostSurvivesSavingAndVtmclRoundTrip() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("costed-flaw.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = workspace.create("vtm-v20", "Test").character();
            var flaw = new CharacterDocument.CostedTrait("bad-sight", "Плохое зрение", 3);
            var saved = workspace.applyPatches(doc.id(), List.of(new TraitPatch("flaws", null, null,
                    null, null, List.of(flaw), null)));
            assertEquals(3, saved.report().freebies().flawBonus());

            CharacterDocument reimported = codec.importJson(
                    codec.exportJson(saved.character(), true));
            assertEquals("Плохое зрение", reimported.flaws().getFirst().name());
            assertEquals(3, reimported.flaws().getFirst().cost());
            assertEquals(3, VampireV20Rules.evaluate(reimported, systems.require("vtm-v20"))
                    .freebies().flawBonus());
        }
    }

    @Test
    void editsUnassignedCustomAbilityWithoutLosingItsExtraFields() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("custom-unassigned.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "abilitiesExtension":{"talentName1":"Slot","talentValue1":2},
                    "customAbilities":[{"id":"foreign","name":"Dancing","value":3,
                    "source":{"book":"External"}}]},"Settings":{}}
                    """);
            workspace.save(doc);
            var edited = new CharacterDocument.NamedTrait("foreign", "Dancing revised", 4, "",
                    "skills");
            var changed = workspace.applyPatches(doc.id(), List.of(
                            new TraitPatch("customAbilities", null, null, null,
                                    List.of(doc.customAbilities().getFirst(), edited), null, null)))
                    .character();
            JsonNode sheet = MAPPER.readTree(codec.exportJson(changed, true)).path("Charsheet");
            assertEquals("Slot", sheet.at("/abilitiesExtension/talentName1").asText());
            assertEquals("Dancing revised", sheet.at("/customAbilities/0/name").asText());
            assertEquals(4, sheet.at("/customAbilities/0/value").asInt());
            assertEquals("External", sheet.at("/customAbilities/0/source/book").asText());
            assertEquals("skills", sheet.at("/customAbilities/0/_wodV20AbilityGroup").asText());
            var reimported = codec.importJson(codec.exportJson(changed, true));
            assertEquals("skills", reimported.customAbilities().get(1).abilityGroup());
            assertEquals(3, VampireV20Rules.evaluate(reimported, systems.require("vtm-v20"))
                    .abilityPriorities()
                    .stream().filter(group -> "skills".equals(group.groupId())).findFirst()
                    .orElseThrow().spent());
            workspace.save(reimported);
            var cleared = new CharacterDocument.NamedTrait("foreign", "Dancing revised", 4, "");
            var unassigned = workspace.applyPatches(reimported.id(),
                    List.of(new TraitPatch("customAbilities", null,
                            null, null, List.of(reimported.customAbilities().getFirst(), cleared),
                            null, null))).character();
            JsonNode unassignedItem = MAPPER.readTree(codec.exportJson(unassigned, true))
                    .at("/Charsheet/customAbilities/0");
            assertFalse(unassignedItem.has("_wodV20AbilityGroup"));
            assertEquals("External", unassignedItem.at("/source/book").asText());
        }
    }

    @Test
    void preservesFlatExternalPortraitUntilExplicitlyCleared() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("external-portrait.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);
            CharacterDocument doc = codec.importJson("""
                    {"system":"vtm-v20","portrait":"https://example.invalid/portrait.png"}
                    """);
            assertEquals("https://example.invalid/portrait.png",
                    MAPPER.readTree(codec.exportJson(doc, true))
                            .at("/Charsheet/characterImage").asText());
            assertEquals("", MAPPER.readTree(codec.exportJson(doc, false))
                    .at("/Charsheet/characterImage").asText());
            assertEquals("", MAPPER.readTree(codec.exportJson(doc.withPortrait(null), true))
                    .at("/Charsheet/characterImage").asText());
        }
    }

    @Test
    void restoresFlatPortraitReferenceWhenItsLocalAssetExists() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("flat-reference-local.sqlite"))) {
            var media = new MediaStore(tempDir.resolve("flat-reference-media/blobs"), storage);
            var codec = new InteropCodec(new SystemRegistry(), media);
            var reference = media.storeDataUri(TINY_PNG_URI).orElseThrow();
            var flat = MAPPER.createObjectNode().put("systemId", "vtm-v20");
            ObjectNode originalReference = MAPPER.valueToTree(reference);
            originalReference.put("foreign", "preserve");
            flat.set("portrait", originalReference);
            var imported = codec.importJson(flat.toString());
            assertEquals(reference, imported.portrait());
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            workspace.save(imported);
            JsonNode exported = MAPPER.readTree(codec.exportJson(imported, true));
            assertEquals(TINY_PNG_URI, exported.at("/Charsheet/characterImage").asText());
            assertEquals(originalReference, exported.path("portrait"));
        }
    }

    @Test
    void preservesUnresolvedFlatPortraitReferenceUntilReplacedOrCleared() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("flat-reference-missing.sqlite"))) {
            var media = new MediaStore(tempDir.resolve("flat-reference-missing-media/blobs"),
                    storage);
            var codec = new InteropCodec(new SystemRegistry(), media);
            var existing = media.storeDataUri(TINY_PNG_URI).orElseThrow();
            ObjectNode ref = MAPPER.valueToTree(existing);
            ref.put("sha256", "different");
            ref.put("foreign", "preserve");
            ObjectNode flat = MAPPER.createObjectNode().put("systemId", "vtm-v20");
            flat.set("portrait", ref);
            var imported = codec.importJson(flat.toString());
            assertNull(imported.portrait());
            assertTrue(imported.hasLegacyPortraitReference());
            assertEquals("PORTRAIT_MISSING", assertThrows(IllegalArgumentException.class,
                    () -> codec.exportJson(imported, true)).getMessage());
            String exported = codec.exportJson(imported, false);
            assertEquals(ref, MAPPER.readTree(exported).path("portrait"));
            var roundTrip = codec.importJson(exported);
            assertTrue(roundTrip.hasLegacyPortraitReference());
            var workspace = new CharacterWorkspace(storage, new SystemRegistry());
            workspace.save(roundTrip);
            var cleared = workspace.setPortrait(roundTrip.id(), null).character();
            assertFalse(cleared.hasLegacyPortraitReference());
            JsonNode remaining = MAPPER.readTree(codec.exportJson(cleared, true)).path("portrait");
            assertEquals("preserve", remaining.path("foreign").asText());
            assertFalse(remaining.has("assetId"));
        }
    }

    @Test
    void missingPortraitDoesNotProduceAnIncompleteEmbeddedExport() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("missing-portrait.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);
            CharacterDocument doc = codec.importJson("""
                    {"system":"vtm_v20","portrait":"%s"}
                    """.formatted(TINY_PNG_URI));
            Files.delete(tempDir.resolve("media/blobs").resolve(doc.portrait().sha256() + ".png"));
            var error = assertThrows(IllegalArgumentException.class,
                    () -> codec.exportJson(doc, true));
            assertEquals("PORTRAIT_MISSING", error.getMessage());
            assertEquals("", MAPPER.readTree(codec.exportJson(doc, false))
                    .at("/Charsheet/characterImage").asText());
        }
    }

    @Test
    void corruptPortraitDoesNotProduceAnIncompleteEmbeddedExport() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("corrupt-portrait.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);
            CharacterDocument doc = codec.importJson("""
                    {"system":"vtm_v20","portrait":"%s"}
                    """.formatted(TINY_PNG_URI));
            Files.write(tempDir.resolve("media/blobs").resolve(doc.portrait().sha256() + ".png"),
                    new byte[]{1, 2, 3});
            var error = assertThrows(IllegalArgumentException.class,
                    () -> codec.exportJson(doc, true));
            assertEquals("PORTRAIT_MISSING", error.getMessage());
            assertEquals("", MAPPER.readTree(codec.exportJson(doc, false))
                    .at("/Charsheet/characterImage").asText());
        }
    }

    @Test
    void importsAndExportsPercentEncodedPortrait() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("percent-portrait.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);
            CharacterDocument doc = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "characterImage":"data:image/png,%01%02%03"}}
                    """);
            assertEquals("data:image/png;base64,AQID", MAPPER.readTree(codec.exportJson(doc, true))
                    .at("/Charsheet/characterImage").asText());
        }
    }

    @Test
    void importsUppercaseDataUriSchemeAndImageType() throws Exception {
        try (StorageEngine storage = new StorageEngine(
                tempDir.resolve("uppercase-portrait.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);
            var imported = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "characterImage":"DATA:IMAGE/PNG;BASE64,AQID"}}
                    """);
            assertNotNull(imported.portrait());
            assertEquals("data:image/png;base64,AQID",
                    MAPPER.readTree(codec.exportJson(imported, true))
                            .at("/Charsheet/characterImage").asText());
            var escaped = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20",
                    "characterImage":"data:image/png;base64,%2Bw%3D%3D"}}
                    """);
            assertEquals("data:image/png;base64,+w==",
                    MAPPER.readTree(codec.exportJson(escaped, true))
                            .at("/Charsheet/characterImage").asText());
        }
    }

    @Test
    void changingPortraitClearsImportedImageWithoutLosingOtherFields() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("portrait.sqlite"))) {
            SystemRegistry systems = new SystemRegistry();
            CharacterWorkspace workspace = new CharacterWorkspace(storage, systems);
            InteropCodec codec = new InteropCodec(systems, null);
            CharacterDocument imported = codec.importJson("""
                    {"Charsheet":{"preset":"vampire_v20","characterImage":"legacy-image-url",
                    "extension":"keep"},"Settings":{}}
                    """);
            assertEquals("legacy-image-url", MAPPER.readTree(codec.exportJson(imported, true))
                    .at("/Charsheet/characterImage").asText());
            workspace.save(imported);
            CharacterDocument cleared = workspace.setPortrait(imported.id(), null).character();
            JsonNode exported = MAPPER.readTree(codec.exportJson(cleared, true));
            assertEquals("", exported.at("/Charsheet/characterImage").asText());
            assertEquals("keep", exported.at("/Charsheet/extension").asText());
        }
    }

    @Test
    void preservesUnknownFieldsAndExtractsPortrait() throws Exception {
        try (StorageEngine storage = new StorageEngine(tempDir.resolve("interop.sqlite"))) {
            MediaStore media = new MediaStore(tempDir.resolve("media").resolve("blobs"), storage);
            InteropCodec codec = new InteropCodec(new SystemRegistry(), media);

            String input = """
                    {
                      "system": "vtm_v20",
                      "name": "Helena",
                      "clan": "toreador",
                      "generation": 10,
                      "portrait": "%s",
                      "attributes": { "charisma": 4, "appearance": 4 },
                      "abilitySpecialties": { "drive": "Race" },
                      "disciplines": [{ "id": "d", "name": "Presence", "value": 2 }],
                      "merits": [{ "name": "Acute Sense", "cost": 1 }],
                      "unknownCustomField": { "foo": "bar", "num": 42 }
                    }
                    """.formatted(TINY_PNG_URI);

            CharacterDocument doc = codec.importJson(input);
            assertEquals("vtm-v20", doc.systemId());
            assertEquals("Helena", doc.name());
            assertEquals(10, doc.generation());
            assertEquals(4, doc.attributes().get("charisma"));
            assertNotNull(doc.portrait());
            assertTrue(doc.extraFields().containsKey("unknownCustomField"));

            String exportedWithPortrait = codec.exportJson(doc, true);
            JsonNode out = MAPPER.readTree(exportedWithPortrait);
            assertEquals("vampire_v20", out.at("/Charsheet/preset").asText());
            assertEquals("Acute Sense (1pt)", out.at("/Charsheet/merits/0").asText());
            assertEquals("Race", out.at("/Charsheet/abilitySpecialties/drive").asText());
            assertEquals("d", out.at("/Charsheet/disciplines/0/id").asText());
            assertEquals("bar", out.path("unknownCustomField").path("foo").asText());
            assertEquals(42, out.path("unknownCustomField").path("num").asInt());
            assertEquals(TINY_PNG_URI, out.at("/Charsheet/characterImage").textValue());
            assertEquals("characterImage", keys(out.get("Charsheet")).getLast());
            assertEquals("charsheetBackImage_v2", keys(out.get("Settings")).getLast());

            out.withObject("/Charsheet/profile").put("extra", "saved");
            out.withObject("/Charsheet/disciplines/0").put("source", "external");
            out.withObject("/unknownCustomField").put("art", TINY_PNG_URI).put("caption", "Hi");
            CharacterDocument restored = codec.importJson(out.toString());
            assertFalse(restored.extraFields().get("Charsheet").toString().contains(TINY_PNG_URI));
            JsonNode again = MAPPER.readTree(codec.exportJson(restored, true));
            assertEquals(out, again);
            assertEquals("art", keys(again.get("unknownCustomField")).getLast());

            String exportedWithoutPortrait = codec.exportJson(doc, false);
            JsonNode outNoPortrait = MAPPER.readTree(exportedWithoutPortrait);
            assertEquals("", outNoPortrait.at("/Charsheet/characterImage").textValue());
            assertFalse(exportedWithoutPortrait.contains(TINY_PNG_URI));
        }
    }

    @Test
    void roundTripsPageTwoDetailsRitualsCombatAndPreservesForeignExtensions() throws Exception {
        var systems = new SystemRegistry();
        var codec = new InteropCodec(systems, null);
        try (var storage = new StorageEngine(tempDir.resolve("page2.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, systems);
            String id = workspace.create("vtm-v20", "Лукреция").character().id();
            var baseline = workspace.load(id).orElseThrow().character();
            JsonNode blankExport = MAPPER.readTree(codec.exportJson(baseline, false));
            assertFalse(blankExport.path("Charsheet").has("_wodV20Details"));

            var rituals = List.of(new CharacterDetails.RitualEntry("r1", "Ward", "2"));
            var otherTraits = List.of(
                    new CharacterDocument.NamedTrait("ot1", "Lore: Kindred", 2, ""));
            var combat = List.of(new CharacterDetails.CombatEntry(
                    "c1", "Dagger", "4", "Str+1", "-", "-", "-", "P"));
            workspace.applyPatches(id, List.of(
                    new TraitPatch("detail", "history", "Old chronicle", null, null, null, null),
                    new TraitPatch("detail", "goals", "Rule the Elysium", null, null, null, null),
                    new TraitPatch("detail", "appearanceDescription", "Pale", null, null, null,
                            null),
                    new TraitPatch("detail", "apparentAge", "24", null, null, null, null),
                    new TraitPatch("detail", "sex", "F", null, null, null, null),
                    new TraitPatch("detail", "dateOfBirth", "1890", null, null, null, null),
                    new TraitPatch("detail", "dateOfDeath", "1914", null, null, null, null),
                    new TraitPatch("detail", "race", "Human", null, null, null, null),
                    new TraitPatch("detail", "hair", "Black", null, null, null, null),
                    new TraitPatch("detail", "eyes", "Green", null, null, null, null),
                    new TraitPatch("detail", "heightWeight", "170/58", null, null, null, null),
                    new TraitPatch("detail", "build", "Slim", null, null, null, null),
                    new TraitPatch("detail", "nationality", "Italian", null, null, null, null),
                    new TraitPatch("detail", "alliesAndContacts", "Judge", null, null, null,
                            null),
                    new TraitPatch("detail", "possessions", "Silver dagger", null, null, null,
                            null),
                    new TraitPatch("otherTraits", null, null, null, otherTraits, null, null),
                    new TraitPatch("rituals", null, null, null, null, null, null, null, null,
                            false, false, null, null, null, null, rituals, List.of(), null, null),
                    new TraitPatch("combat", null, null, null, null, null, null, null, null,
                            false, false, null, null, null, null, null, null, combat, List.of())
            ), "p2-session");

            var saved = workspace.load(id).orElseThrow().character();
            String exported = codec.exportJson(saved, false);
            JsonNode root = MAPPER.readTree(exported);
            assertEquals("Old chronicle", root.at("/Charsheet/charHistory").asText());
            assertEquals("Rule the Elysium", root.at("/Charsheet/goals").asText());
            assertEquals("24", root.at("/Charsheet/profile/age").asText());
            assertEquals("F", root.at("/Charsheet/profile/sex").asText());
            assertEquals("Ward", root.at("/Charsheet/rituals/0/name").asText());
            assertEquals("2", root.at("/Charsheet/rituals/0/level").asText());
            assertEquals("Lore: Kindred", root.at("/Charsheet/otherTraits/0/name").asText());
            assertEquals("Dagger", root.at("/Charsheet/_wodV20Details/combat/0/name").asText());

            ObjectNode foreign = (ObjectNode) root.deepCopy();
            foreign.withObject("/Charsheet").remove("_wodV20Details");
            foreign.withObject("/Charsheet").putObject("_wodV20Details").put("other", true);
            foreign.withObject("/Charsheet/rituals/0").put("source", "V20");
            var imported = codec.importJson(foreign.toString());
            assertEquals("Ward", imported.details().rituals().getFirst().name());
            var reexported = MAPPER.readTree(codec.exportJson(imported, false));
            assertTrue(reexported.at("/Charsheet/_wodV20Details/other").asBoolean());
            assertEquals("V20", reexported.at("/Charsheet/rituals/0/source").asText());

            var restored = codec.importJson(exported);
            assertTrue(restored.details().hasExtensionFields());
            assertEquals("1890", restored.details().dateOfBirth());
            assertEquals("1914", restored.details().dateOfDeath());
            assertEquals("Black", restored.details().hair());
            assertEquals("Italian", restored.details().nationality());
            assertEquals("Str+1", restored.details().combat().getFirst().damage());

            var undone = workspace.changeHistory(id, "p2-session", "undo-p2", false).character();
            assertEquals("", undone.details().history());
            assertTrue(undone.details().combat().isEmpty());
            assertFalse(undone.details().hasExtensionFields());
        }
    }
}
