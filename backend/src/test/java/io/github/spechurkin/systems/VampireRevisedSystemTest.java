package io.github.spechurkin.systems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.spechurkin.bridge.KremaBridge;
import io.github.spechurkin.i18n.LocaleManager;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.media.MediaStore;
import io.github.spechurkin.storage.StorageEngine;
import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDocument;
import io.github.spechurkin.workspace.CharacterWorkspace;
import io.github.spechurkin.workspace.TraitPatch;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VampireRevisedSystemTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final SystemRegistry registry = new SystemRegistry();

    @TempDir
    Path tempDir;

    @Test
    void registryExposesBothV20AndRevisedWithDistinctMetadata() {
        var ids = registry.summaries().stream().map(SystemManifest.SystemSummary::id).toList();
        assertEquals(List.of("vtm-v20", "vtm-revised"), ids);

        var revised = registry.require("vtm-revised");
        assertEquals("vtm-revised", revised.skinId());
        assertEquals("systems.vtm_revised.title", revised.titleKey());
        assertEquals("revised", revised.edition());
        assertEquals("vampire_v3_revised", revised.interopProfile().vtmclSystemKey());
        assertEquals(revised.id(),
                registry.findByVtmclKey("vampire_v3_revised").orElseThrow().id());
    }

    @Test
    void revisedDocumentAndRulesUseRevisedAbilitiesAndHumanityFreebieCost() {
        var revised = registry.require("vtm-revised");
        var doc = CharacterDocument.newForManifest("rev-1", "Viktor", revised);

        assertEquals("vtm-revised", doc.systemId());
        assertTrue(doc.abilities().containsKey("dodge"));
        assertTrue(doc.abilities().containsKey("security"));
        assertTrue(doc.abilities().containsKey("linguistics"));
        assertFalse(doc.abilities().containsKey("awareness"));
        assertFalse(doc.abilities().containsKey("larceny"));
        assertFalse(doc.abilities().containsKey("technology"));

        ObjectNode json = MAPPER.valueToTree(doc);
        json.put("mode", "freebie").put("humanity", 4);
        ((ObjectNode) json.path("abilities"))
                .put("dodge", 2)
                .put("security", 3)
                .put("linguistics", 1);
        var updated = MAPPER.convertValue(json, CharacterDocument.class);
        var report = VampireV20Rules.evaluate(updated, revised);

        var talents = report.abilityPriorities().stream()
                .filter(p -> "talents".equals(p.groupId())).findFirst().orElseThrow();
        var skills = report.abilityPriorities().stream()
                .filter(p -> "skills".equals(p.groupId())).findFirst().orElseThrow();
        var knowledges = report.abilityPriorities().stream()
                .filter(p -> "knowledges".equals(p.groupId())).findFirst().orElseThrow();
        assertEquals(2, talents.spent());
        assertEquals(3, skills.spent());
        assertEquals(1, knowledges.spent());

        // Revised charges 1 freebie point per Humanity dot (vs 2 in V20).
        assertEquals(2, report.freebies().spentOnTraits());
        assertEquals(13, report.freebies().remaining());
    }

    @Test
    void bridgeBootstrapsActiveRevisedManifestAndServesGetSystemManifest() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("revised-bridge.sqlite"));
                var locales = new LocaleManager(tempDir.resolve("locales"))) {
            var workspace = new CharacterWorkspace(storage, registry);
            var media = new MediaStore(tempDir.resolve("media/blobs"), storage);
            var bridge = new KremaBridge(storage, registry, workspace,
                    new InteropCodec(registry, media), locales, media);

            var created = workspace.create("vtm-revised", "Marcus");
            workspace.applyPatches(created.character().id(), List.of(
                    new TraitPatch("ability", "dodge", null, 3, null, null, null),
                    new TraitPatch("ability", "security", null, 2, null, null, null),
                    new TraitPatch("ability", "linguistics", null, 1, null, null, null)));

            var bootstrap = bridge.bootstrap();
            assertEquals("vtm-revised", bootstrap.activeManifest().id());
            assertEquals(2, bootstrap.systems().size());
            assertEquals("vtm-v20",
                    ((SystemManifest) bridge.dispatch("GetSystemManifest",
                            MAPPER.createObjectNode().put("systemId", "vtm-v20"))).id());
        }
    }

    @Test
    void interopRoundTripsRevisedPresetAndAbilities() throws Exception {
        var codec = new InteropCodec(registry, null);
        var revised = registry.require("vtm-revised");
        var doc = CharacterDocument.newForManifest("rev-interop", "Elena", revised);
        ObjectNode json = MAPPER.valueToTree(doc);
        ((ObjectNode) json.path("abilities"))
                .put("dodge", 2)
                .put("security", 1)
                .put("linguistics", 3);
        var prepared = MAPPER.convertValue(json, CharacterDocument.class);

        assertEquals("vampire_v3_revised_Elena.json", codec.fileName(prepared));
        String exported = codec.exportJson(prepared, false);
        var exportedTree = MAPPER.readTree(exported);
        assertEquals("vampire_v3_revised", exportedTree.at("/Charsheet/preset").asText());
        assertEquals(2, exportedTree.at("/Charsheet/abilities/dodge").asInt());
        assertEquals(1, exportedTree.at("/Charsheet/abilities/security").asInt());
        assertEquals(3, exportedTree.at("/Charsheet/abilities/linguistics").asInt());

        var reimported = codec.importJson(exported);
        assertEquals("vtm-revised", reimported.systemId());
        assertEquals(2, reimported.abilities().get("dodge"));
        assertEquals(1, reimported.abilities().get("security"));
        assertEquals(3, reimported.abilities().get("linguistics"));
    }

    @Test
    void revisedFreebieBaselineTracksRevisedOnlyAbilities() throws Exception {
        try (var storage = new StorageEngine(tempDir.resolve("revised-freebies.sqlite"))) {
            var workspace = new CharacterWorkspace(storage, registry);
            var created = workspace.create("vtm-revised", "Nadia");
            String id = created.character().id();
            workspace.applyPatches(id, List.of(
                    new TraitPatch("ability", "dodge", null, 1, null, null, null),
                    new TraitPatch("ability", "security", null, 1, null, null, null),
                    new TraitPatch("ability", "linguistics", null, 1, null, null, null),
                    new TraitPatch("beginFreebies", null, null, null, null, null, null)));

            var updated = workspace.applyPatches(id, List.of(
                    new TraitPatch("ability", "dodge", null, 2, null, null, null),
                    new TraitPatch("ability", "security", null, 3, null, null, null),
                    new TraitPatch("ability", "linguistics", null, 2, null, null, null)));

            var freebies = updated.report().freebies();
            assertTrue(freebies.started());
            assertEquals(8L, freebies.traitCosts().get("ability"));
            assertEquals(8L, freebies.spentOnTraits());
            assertEquals(7L, freebies.remaining());
        }
    }
}
