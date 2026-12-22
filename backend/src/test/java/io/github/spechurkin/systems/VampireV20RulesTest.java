package io.github.spechurkin.systems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.spechurkin.interop.InteropCodec;
import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDocument;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class VampireV20RulesTest {

    private final SystemRegistry registry = new SystemRegistry();

    @Test
    void existingGenerationFlawKeepsItsDetailWhenCostIsCorrected() {
        var existing = new CharacterDocument.CostedTrait("imported", "Fourteenth Generation", 9,
                "Сир — Пётр");
        var duplicate = new CharacterDocument.CostedTrait("duplicate", "Четырнадцатое поколение", 2,
                "Заметка");
        var updated = VampireV20Rules.withGenerationFlaw(List.of(existing, duplicate), 13, 14,
                null);
        assertEquals(2, updated.size());
        assertEquals("imported", updated.getFirst().id());
        assertEquals(2, updated.getFirst().cost());
        assertEquals("Сир — Пётр", updated.getFirst().detail());
        assertEquals(duplicate, updated.getLast());
        assertEquals(9, existing.cost());
        var changed = VampireV20Rules.withGenerationFlaw(updated, 14, 15, "generation-flaw-test");
        assertEquals(2, changed.size());
        assertEquals(duplicate, changed.getFirst());
        assertEquals(4, changed.getLast().cost());
    }

    @Test
    void emptyFlightRowDoesNotConsumeGargoylesFreeDot() {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        var mapper = new ObjectMapper();
        var json = mapper.valueToTree(doc);
        ((ObjectNode) json).put("clan", "Горгульи");
        var gargoyle = mapper.convertValue(json, CharacterDocument.class);
        gargoyle.disciplines().add(new CharacterDocument.NamedTrait("empty", "Полёт", 0, ""));
        gargoyle.disciplines().add(new CharacterDocument.NamedTrait("flight", "Flight", 1, ""));
        gargoyle.disciplines().add(new CharacterDocument.NamedTrait("fort", "Fortitude", 3, ""));
        var report = VampireV20Rules.evaluate(gargoyle, registry.require("vtm-v20"));
        assertEquals(3, report.disciplines().spent());
        assertEquals(0, report.freebies().spentOnTraits());
    }

    @Test
    void unnamedImportedMeritsAndFlawsDoNotChangeFreebiePoints() throws Exception {
        var codec = new InteropCodec(registry, null);
        var doc = codec.importJson("""
                {"Charsheet":{"preset":"vampire_v20",
                  "merits":[{"cost":3},{"name":"Valid Merit","cost":2}],
                  "flaws":[" (3pt)",{"name":" ","cost":4},{"name":"Valid Flaw","cost":1}]}}
                """);
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(2, report.freebies().meritCost());
        assertEquals(1, report.freebies().flawBonus());
        assertEquals(14, report.freebies().remaining());
        var reimported = codec.importJson(codec.exportJson(doc, false));
        assertEquals(3, reimported.flaws().size());
        assertEquals(1, VampireV20Rules.evaluate(reimported, registry.require("vtm-v20"))
                .freebies().flawBonus());
    }

    @Test
    void quotesNewAndImprovedSecondaryBloodMagicPaths() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        var report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertEquals(List.of(new AssistantReport.XpQuote(0, 7), new AssistantReport.XpQuote(1, 4),
                new AssistantReport.XpQuote(2, 8), new AssistantReport.XpQuote(3, 12),
                new AssistantReport.XpQuote(4, 16)), report.xpQuotes().get("secondaryPath"));
        json.put("generation", 15);
        report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertEquals(new AssistantReport.XpQuote(2, 8),
                report.xpQuotes().get("secondaryPath").getLast());
        json.put("generation", 4);
        report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertEquals(new AssistantReport.XpQuote(4, 16),
                report.xpQuotes().get("secondaryPath").getLast());
    }

    @Test
    void chargesTwoFreebiePointsPerHumanityOrPathDotAndOnePerWillpowerDot() throws Exception {
        var mapper = new ObjectMapper();
        for (String path : List.of("Humanity", "Path of Caine")) {
            ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
            json.put("mode", "freebie").put("pathName", path).put("humanity", 4)
                    .put("willpowerPermanent", 2);
            var report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                    registry.require("vtm-v20"));
            assertEquals(5, report.freebies().spentOnTraits(), path);
            assertEquals(10, report.freebies().remaining(), path);
        }
    }

    @Test
    void startingAllocationMustRaiseAlternateVirtuesToAtLeastOne() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("mode", "freebie");
        json.putObject("virtueKinds").put("conscience", "conviction");
        ((ObjectNode) json.path("virtues")).put("conscience", 1).put("self_control", 4)
                .put("courage", 5);
        json.putObject("initialVirtues").put("conscience", 0).put("self_control", 4)
                .put("courage", 5);
        var report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
        ((ObjectNode) json.path("initialVirtues")).put("conscience", 1).put("self_control", 3);
        report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
    }

    @Test
    void usesValidStartingVirtuesToCalculateFreebieCosts() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        ((ObjectNode) json.path("virtues")).put("conscience", 5).put("self_control", 5);
        json.put("humanity", 10).put("mode", "freebie");
        json.putObject("initialVirtues").put("conscience", 4).put("self_control", 5)
                .put("courage", 1);
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(9, report.baselineHumanity());
        assertEquals(4, report.freebies().spentOnTraits());
        assertEquals(11, report.freebies().remaining());
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
        ((ObjectNode) json.path("initialVirtues")).put("courage", 2);
        report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                registry.require("vtm-v20"));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
    }

    @Test
    void warnsWhenPurchasedVirtuesMakeTheStartingBaselineAmbiguous() throws Exception {
        var mapper = new ObjectMapper();
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.virtues().put("conscience", 5);
        doc.virtues().put("self_control", 5);
        assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
        ObjectNode json = mapper.valueToTree(doc);
        json.put("mode", "experience");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "VIRTUE_BASELINE_UNCERTAIN".equals(issue.code())));
    }

    @Test
    void suggestsCheckingZeroAppearanceUnlessClanOrFlawExplainsIt() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("clan", "Brujah");
        ((ObjectNode) json.path("attributes")).put("appearance", 0);
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "APPEARANCE_ZERO_REASON".equals(issue.code())));
        doc.flaws().add(new CharacterDocument.CostedTrait("f", "Чудовищная внешность", 3));
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "APPEARANCE_ZERO_REASON".equals(issue.code())));
        json.put("clan", "Nosferatu");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "APPEARANCE_ZERO_REASON".equals(issue.code())));
        json.put("clan", "Brujah");
        json.put("mode", "experience");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "APPEARANCE_ZERO_REASON".equals(issue.code())));
    }

    @Test
    void warnsAboutInvalidImportedDynamicTraitRatingsWithoutChangingThem() {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.customAbilities().add(new CharacterDocument.NamedTrait("a", "Способность", -1, ""));
        doc.disciplines().add(new CharacterDocument.NamedTrait("d", "Дисциплина", -2, ""));
        doc.backgrounds().add(new CharacterDocument.NamedTrait("b1", "Богатство", -3, ""));
        doc.backgrounds().add(new CharacterDocument.NamedTrait("b2", "Связи", 6, ""));
        doc.backgrounds().add(new CharacterDocument.NamedTrait("b3", "Союзники", 5, ""));

        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(3,
                report.issues().stream().filter(issue -> "TRAIT_MINIMUM".equals(issue.code()))
                        .count());
        var backgroundWarnings = report.issues().stream()
                .filter(issue -> "BACKGROUND_CAP".equals(issue.code())).toList();
        assertEquals(1, backgroundWarnings.size());
        assertEquals("Связи", backgroundWarnings.getFirst().params().get("trait"));
        assertEquals(-3, doc.backgrounds().getFirst().value());
        assertEquals(6, doc.backgrounds().get(1).value());
    }

    @Test
    void recognizesTheVirtuesOfThePathOfAsakku() {
        var expected = java.util.Map.of("conscience", "conviction", "self_control", "instinct");
        for (String name : List.of("Path of Asakku", "Path of the Asakku", "Путь Асакку")) {
            assertEquals(expected, VampireV20Rules.pathVirtuesFor(name), name);
        }
    }

    @Test
    void recognizesTheCorePathOfParadoxWithoutAVariantSuffix() {
        var expected = java.util.Map.of("conscience", "conviction", "self_control", "self_control");
        assertEquals(expected, VampireV20Rules.pathVirtuesFor("Path of Paradox"));
        assertEquals(expected, VampireV20Rules.pathVirtuesFor("Путь Парадокса"));
        assertTrue(VampireV20Rules.pathVirtuesFor("Path of Paradox (Samsara)").isEmpty());
    }

    @Test
    void quotesCaitiffAndPanderDisciplineExperienceAtSixTimesCurrentRating() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        for (String clan : List.of("Caitiff", "Каитиф", "Pander", "Пандер")) {
            json.put("clan", clan);
            var report = VampireV20Rules.evaluate(mapper.treeToValue(json, CharacterDocument.class),
                    registry.require("vtm-v20"));
            var quotes = report.xpQuotes().get("caitiffDiscipline");
            assertEquals(new AssistantReport.XpQuote(0, 10), quotes.getFirst());
            assertEquals(new AssistantReport.XpQuote(1, 6), quotes.get(1));
            assertEquals(new AssistantReport.XpQuote(4, 24), quotes.getLast());
            assertFalse(report.xpQuotes().containsKey("clanDiscipline"));
            assertFalse(report.xpQuotes().containsKey("otherDiscipline"));
        }
    }

    @Test
    void experienceQuotesRespectThinBloodDisciplineCaps() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("generation", 14);
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.flaws().add(new CharacterDocument.CostedTrait("f", "Fourteenth Generation", 2));
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(new AssistantReport.XpQuote(3, 15),
                report.xpQuotes().get("clanDiscipline").getLast());
        assertEquals(new AssistantReport.XpQuote(3, 21),
                report.maximumXpQuotes().get("otherDiscipline").getLast());
        assertEquals(new AssistantReport.XpQuote(8, 32),
                report.maximumXpQuotes().get("attribute").getLast());
        doc.flaws().set(0, new CharacterDocument.CostedTrait("f", "Пятнадцатое поколение", 4));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(new AssistantReport.XpQuote(3, 15),
                report.xpQuotes().get("clanDiscipline").getLast());
        json = mapper.valueToTree(doc);
        json.put("generation", 15);
        doc = mapper.treeToValue(json, CharacterDocument.class);
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(new AssistantReport.XpQuote(2, 10),
                report.xpQuotes().get("clanDiscipline").getLast());
        assertEquals(new AssistantReport.XpQuote(2, 14),
                report.xpQuotes().get("otherDiscipline").getLast());
    }

    @Test
    void chargesOutOfClanDisciplinesEvenWhenStartingDotsRemain() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("clan", "Бруха");
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.disciplines().add(new CharacterDocument.NamedTrait("a", "Стремительность", 2, ""));
        doc.disciplines().add(new CharacterDocument.NamedTrait("b", "Auspex", 1, ""));
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals("clan", report.disciplineClassifications().get("a"));
        assertEquals("other", report.disciplineClassifications().get("b"));
        assertEquals(2, report.disciplines().spent());
        assertEquals(0, report.disciplines().overage());
        assertEquals(7, report.freebies().spentOnTraits());
        assertEquals(8, report.freebies().remaining());
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "NON_CLAN_DISCIPLINES".equals(issue.code())));

        doc.disciplines()
                .set(1, new CharacterDocument.NamedTrait("b", "Auspex", 1, "", null, true));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals("other", report.disciplineClassifications().get("b"));
        assertEquals(0, report.freebies().spentOnTraits());
    }

    @Test
    void handlesCaitiffUnknownLineagesAndTheGargoyleFlightDot() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("clan", "Каитиф");
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.disciplines().add(new CharacterDocument.NamedTrait("a", "Custom power", 3, ""));
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals("clan", report.disciplineClassifications().get("a"));
        assertEquals(0, report.freebies().spentOnTraits());

        json = mapper.valueToTree(doc);
        json.put("clan", "Children of Osiris");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals("unknown", report.disciplineClassifications().get("a"));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "DISCIPLINE_CLASSIFICATION_UNKNOWN".equals(issue.code())));
        doc.disciplines().set(0,
                new CharacterDocument.NamedTrait("a", "Custom power", 3, "", null, false));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals("unknown", report.disciplineClassifications().get("a"));
        assertEquals(21, report.freebies().spentOnTraits());
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "DISCIPLINE_CLASSIFICATION_UNKNOWN".equals(issue.code())));

        json.put("clan", "Горгульи");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.disciplines().clear();
        doc.disciplines().add(new CharacterDocument.NamedTrait("flight", "Полет", 1, ""));
        doc.disciplines().add(new CharacterDocument.NamedTrait("fort", "Стойкость", 3, ""));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(3, report.disciplines().spent());
        assertEquals(0, report.freebies().spentOnTraits());
        assertTrue(
                report.issues().stream().anyMatch(issue -> "GARGOYLE_FLIGHT".equals(issue.code())));
        doc.disciplines().add(new CharacterDocument.NamedTrait("duplicate", "Flight", 1, ""));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(7, report.freebies().spentOnTraits());
    }

    @Test
    void recognizesImportedClanAndDisciplineAliases() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("clan", "Баали");
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.disciplines().add(new CharacterDocument.NamedTrait("d", "Daimoinon", 1, ""));
        assertEquals("clan", VampireV20Rules.evaluate(doc, registry.require("vtm-v20"))
                .disciplineClassifications().get("d"));
        json = mapper.valueToTree(doc);
        json.put("clan", "Ангра-Майнью");
        doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.disciplines().set(0, new CharacterDocument.NamedTrait("d", "Спиритус", 1, ""));
        assertEquals("clan", VampireV20Rules.evaluate(doc, registry.require("vtm-v20"))
                .disciplineClassifications().get("d"));
    }

    @Test
    void allowsEarlySpecialtiesAndRequiresThemForCraftsAndPerformance() {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.abilities().put("crafts", 1);
        doc.abilities().put("performance", 2);
        doc.abilities().put("science", 1);
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertEquals(List.of("expression", "crafts", "performance", "academics", "law", "science",
                        "technology"),
                report.earlySpecialtyAbilities());
        assertEquals(2,
                report.issues().stream().filter(issue -> "SPECIALTY_REQUIRED".equals(issue.code()))
                        .count());
        doc.abilitySpecialties().put("crafts", "Woodworking");
        doc.abilitySpecialties().put("performance", "Singing");
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "SPECIALTY_REQUIRED".equals(issue.code())));
    }

    @Test
    void warnsAboutIncompatibleGenerationAndStartingStatusBackgrounds() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("generation", 14);
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        doc.flaws().add(new CharacterDocument.CostedTrait("f", "Четырнадцатое поколение", 2));
        for (String name : List.of("Generation", "Поколение")) {
            doc.backgrounds().clear();
            doc.backgrounds().add(new CharacterDocument.NamedTrait("g", name, 1, ""));
            assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                    .anyMatch(issue -> "THIN_BLOOD_GENERATION_BACKGROUND".equals(issue.code())));
            assertEquals(1, doc.backgrounds().getFirst().value());
        }
        for (String name : List.of("Status", "Статус", "Status: Camarilla", "Статус в Камарилье",
                "Status: Sabbat", "Статус в Шабаше")) {
            doc.backgrounds().clear();
            doc.backgrounds().add(new CharacterDocument.NamedTrait("s", name, 1, ""));
            assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                    .anyMatch(issue -> "FOURTEENTH_GENERATION_STATUS".equals(issue.code())), name);
        }
        doc.backgrounds().set(0, new CharacterDocument.NamedTrait("s", "Status", 0, ""));
        assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "FOURTEENTH_GENERATION_STATUS".equals(issue.code())));
        doc.backgrounds().set(0, new CharacterDocument.NamedTrait("s", "Status", 2, ""));
        json = mapper.valueToTree(doc);
        json.put("mode", "experience");
        var experienced = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(
                VampireV20Rules.evaluate(experienced, registry.require("vtm-v20")).issues().stream()
                        .anyMatch(issue -> "FOURTEENTH_GENERATION_STATUS".equals(issue.code())));
        json.put("generation", 15);
        json.withArray("/flaws").removeAll();
        var fifteenth = mapper.treeToValue(json, CharacterDocument.class);
        fifteenth.backgrounds().add(new CharacterDocument.NamedTrait("g", "Generation", 1, ""));
        assertTrue(
                VampireV20Rules.evaluate(fifteenth, registry.require("vtm-v20")).issues().stream()
                        .anyMatch(
                                issue -> "THIN_BLOOD_GENERATION_BACKGROUND".equals(issue.code())));
    }

    @Test
    void warnsWhenCaitiffStartsWithStatusWithoutChangingIt() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        for (String clan : List.of("Caitiff", "Каитиф")) {
            json.put("clan", clan);
            var doc = mapper.treeToValue(json, CharacterDocument.class);
            for (String status : List.of("Status", "Статус в Камарилье", "Status: Sabbat")) {
                doc.backgrounds().clear();
                doc.backgrounds().add(new CharacterDocument.NamedTrait("s", status, 1, ""));
                assertTrue(
                        VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                                .anyMatch(issue -> "CAITIFF_STARTING_STATUS".equals(issue.code())));
                assertEquals(1, doc.backgrounds().getFirst().value());
            }
            doc.backgrounds().set(0, new CharacterDocument.NamedTrait("s", "Anarch Status", 1, ""));
            assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                    .anyMatch(issue -> "CAITIFF_STARTING_STATUS".equals(issue.code())));
            doc.backgrounds().set(0, new CharacterDocument.NamedTrait("s", "Status", 0, ""));
            assertFalse(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                    .anyMatch(issue -> "CAITIFF_STARTING_STATUS".equals(issue.code())));
            doc.backgrounds().set(0, new CharacterDocument.NamedTrait("s", "Status", 1, ""));
            ObjectNode experienced = mapper.valueToTree(doc);
            experienced.put("mode", "experience");
            assertFalse(VampireV20Rules.evaluate(
                            mapper.treeToValue(experienced, CharacterDocument.class),
                            registry.require("vtm-v20")).issues().stream()
                    .anyMatch(issue -> "CAITIFF_STARTING_STATUS".equals(issue.code())));
        }
    }

    @Test
    void checksFlawLimitsWithoutChangingCharacterRatings() throws Exception {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.attributes().put("appearance", 4);
        doc.attributes().put("strength", 3);
        doc.attributes().put("stamina", 3);
        doc.flaws().add(new CharacterDocument.CostedTrait("a", "Disfigured", 2));
        doc.flaws().add(new CharacterDocument.CostedTrait("b", "Торчащие клыки", 3));
        doc.flaws().add(new CharacterDocument.CostedTrait("c", "MONSTROUS", 3));
        doc.flaws().add(new CharacterDocument.CostedTrait("d", "Ребенок", 3));
        doc.flaws().add(new CharacterDocument.CostedTrait("e", "Weak-Willed", 3));
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(doc);
        json.put("clan", "Носферату").put("willpowerPermanent", 5);
        doc = mapper.treeToValue(json, CharacterDocument.class);

        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        for (String code : List.of("FLAW_DISFIGURED", "FLAW_PERMANENT_FANGS", "FLAW_MONSTROUS",
                "FLAW_MONSTROUS_CLAN", "FLAW_CHILD", "FLAW_WEAK_WILLED")) {
            assertTrue(report.issues().stream().anyMatch(issue -> code.equals(issue.code())), code);
        }
        assertEquals(2, report.issues().stream().filter(issue -> "FLAW_CHILD".equals(issue.code()))
                .count());
        assertEquals(4, doc.attributes().get("appearance"));
        assertEquals(5, doc.willpowerPermanent());

        json.put("mode", "experience").put("clan", "Brujah").put("willpowerPermanent", 4);
        json.withObject("/attributes").put("appearance", 0);
        doc = mapper.treeToValue(json, CharacterDocument.class);
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().startsWith("FLAW_")));
    }

    @Test
    void checksThinBloodFlawsAgainstGenerationAndDisciplineLimits() throws Exception {
        var mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("generation", 14);
        var doc = mapper.treeToValue(json, CharacterDocument.class);
        var missing = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertTrue(missing.issues().stream()
                .anyMatch(issue -> "GENERATION_FLAW_MISSING".equals(issue.code())));
        assertEquals(new AssistantReport.XpQuote(3, 15),
                missing.xpQuotes().get("clanDiscipline").getLast());

        doc.flaws().add(new CharacterDocument.CostedTrait("f", " Четырнадцатое поколение ", 2));
        doc.disciplines().add(new CharacterDocument.NamedTrait("d", "Auspex", 5, ""));
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertFalse(report.issues().stream()
                .anyMatch(issue -> issue.code().startsWith("GENERATION_FLAW_")));
        assertTrue(
                report.issues().stream().anyMatch(issue -> "THIN_BLOOD_RULES".equals(issue.code())
                        && "assistant.thinBloodFourteenthInfo".equals(issue.messageKey())));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "THIN_BLOOD_DISCIPLINE_CAP".equals(issue.code())
                        && Integer.valueOf(4).equals(issue.params().get("cap"))));
        assertEquals(5, doc.disciplines().getFirst().value());

        doc.flaws().set(0, new CharacterDocument.CostedTrait("f", "Fifteenth Generation", 4));
        doc.disciplines().set(0, new CharacterDocument.NamedTrait("d", "Auspex", 4, ""));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "GENERATION_FLAW_MISMATCH".equals(issue.code())));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "GENERATION_FLAW_MISSING".equals(issue.code())));
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "THIN_BLOOD_DISCIPLINE_CAP".equals(issue.code())));
        assertTrue(report.issues().stream()
                .anyMatch(issue -> "assistant.thinBloodFourteenthInfo".equals(issue.messageKey())));
    }

    @Test
    void warnsWhenAnImportedAbilityCannotBeCountedUntilItsCategoryIsSelected() {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        doc.customAbilities().add(new CharacterDocument.NamedTrait("foreign", "Dancing", 3, ""));
        doc.customAbilities().add(new CharacterDocument.NamedTrait("talent1", "Known slot", 2, ""));
        doc.customAbilities().add(new CharacterDocument.NamedTrait("empty", "Empty", 0, ""));

        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        var warnings = report.issues().stream()
                .filter(issue -> "ABILITY_GROUP_UNSET".equals(issue.code())).toList();
        assertEquals(1, warnings.size());
        assertEquals("Dancing", warnings.getFirst().params().get("trait"));
        assertEquals(3, warnings.getFirst().params().get("value"));

        doc.customAbilities()
                .set(0, new CharacterDocument.NamedTrait("foreign", "Dancing", 3, "", "skills"));
        report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "ABILITY_GROUP_UNSET".equals(issue.code())));
        assertEquals(3, report.abilityPriorities().stream()
                .filter(group -> "skills".equals(group.groupId()))
                .findFirst().orElseThrow().spent());
    }

    @Test
    void suppliesGenerationLimitsForPendingChanges() {
        var doc = CharacterDocument.newVampireV20("id", "Test");
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        for (int generation = 4; generation <= 15; generation++) {
            assertEquals(VampireV20Rules.traitMaxForGeneration(generation),
                    report.traitLimits().get(generation));
            assertEquals(VampireV20Rules.bloodPoolMax(generation),
                    report.bloodPoolLimits().get(generation));
            assertEquals(VampireV20Rules.bloodPerTurn(generation),
                    report.bloodPerTurnLimits().get(generation));
        }
        assertEquals(new AssistantReport.XpQuote(4, 16),
                report.xpQuotes().get("attribute").getLast());
        assertEquals(new AssistantReport.XpQuote(8, 32),
                report.maximumXpQuotes().get("attribute").getLast());
    }

    @Test
    void recognizesGenerationBackgroundsUsingTheSameNameMatchingAsTheUi() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.backgrounds().add(new CharacterDocument.NamedTrait("a", " Поколение. ", 3, ""));
        var report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        var warning = report.issues().stream()
                .filter(issue -> "GENERATION_MISMATCH".equals(issue.code()))
                .findFirst().orElseThrow();
        assertEquals(3, warning.params().get("value"));
        assertEquals(10, warning.params().get("expected"));
        assertEquals(" Поколение. ", doc.backgrounds().getFirst().name());

        doc.backgrounds().add(new CharacterDocument.NamedTrait("b", "GENERATION!", 1, ""));
        assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "GENERATION_DUPLICATE".equals(issue.code())));
    }

    @Test
    void includesImportedCustomAbilitiesInTheirPriorityGroup() throws Exception {
        try (var input = getClass().getResourceAsStream("/fixtures/vtmcl/vtm-v20.json")) {
            Assertions.assertNotNull(input);
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            ObjectNode root = (ObjectNode) new ObjectMapper().readTree(json);
            ObjectNode extension = root.withObject("/Charsheet/abilitiesExtension");
            extension.put("talentName1", "Custom talent").put("talentValue1", 2);
            extension.put("knowledgeName1", "Custom knowledge").put("knowledgeValue1", 4);
            CharacterDocument doc = new InteropCodec(registry, null).importJson(root.toString());
            AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
            long skills = report.abilityPriorities().stream()
                    .filter(group -> "skills".equals(group.groupId()))
                    .findFirst().orElseThrow().spent();
            assertEquals(6, skills);
            assertEquals(2, report.abilityPriorities().stream()
                    .filter(group -> "talents".equals(group.groupId()))
                    .findFirst().orElseThrow().spent());
            assertEquals(3, report.abilityPriorities().stream()
                    .filter(group -> "knowledges".equals(group.groupId()))
                    .findFirst().orElseThrow().spent());
            assertTrue(
                    report.issues().stream().anyMatch(issue -> "ABIL_INIT_CAP".equals(issue.code())
                            && "Custom knowledge".equals(issue.params().get("trait"))));
        }
    }

    @Test
    void computesGenerationLimits() {
        assertEquals(10, VampireV20Rules.bloodPoolMax(13));
        assertEquals(1, VampireV20Rules.bloodPerTurn(13));
        assertEquals(5, VampireV20Rules.traitMaxForGeneration(13));

        assertEquals(15, VampireV20Rules.bloodPoolMax(8));
        assertEquals(3, VampireV20Rules.bloodPerTurn(8));
        assertEquals(5, VampireV20Rules.traitMaxForGeneration(8));

        assertEquals(20, VampireV20Rules.bloodPoolMax(7));
        assertEquals(4, VampireV20Rules.bloodPerTurn(7));
        assertEquals(6, VampireV20Rules.traitMaxForGeneration(7));
    }

    @Test
    void warnsWhenGenerationAndBackgroundDoNotMatchDuringCreation() throws Exception {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.backgrounds().add(new CharacterDocument.NamedTrait("bg", " Поколение ", 3, ""));
        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));
        var warning = report.issues().stream()
                .filter(issue -> "GENERATION_MISMATCH".equals(issue.code()))
                .findFirst().orElseThrow();
        assertEquals(10, warning.params().get("expected"));
        assertEquals(13, warning.params().get("actual"));

        ObjectMapper mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(doc);
        json.put("generation", 10);
        CharacterDocument matching = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(
                VampireV20Rules.evaluate(matching, registry.require("vtm-v20")).issues().stream()
                        .anyMatch(issue -> "GENERATION_MISMATCH".equals(issue.code())));

        json.put("generation", 13).put("mode", "experience");
        CharacterDocument experienced = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(
                VampireV20Rules.evaluate(experienced, registry.require("vtm-v20")).issues().stream()
                        .anyMatch(issue -> "GENERATION_MISMATCH".equals(issue.code())));
    }

    @Test
    void warnsForMissingAndDuplicateGenerationBackgrounds() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode json = mapper.valueToTree(CharacterDocument.newVampireV20("id", "Test"));
        json.put("generation", 9).put("mode", "freebie");
        CharacterDocument doc = mapper.treeToValue(json, CharacterDocument.class);
        assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "GENERATION_MISMATCH".equals(issue.code())
                        && Integer.valueOf(0).equals(issue.params().get("value"))));

        doc.backgrounds().add(new CharacterDocument.NamedTrait("a", "Generation", 4, ""));
        doc.backgrounds().add(new CharacterDocument.NamedTrait("b", "поколение", 4, ""));
        assertTrue(VampireV20Rules.evaluate(doc, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> "GENERATION_DUPLICATE".equals(issue.code())));
        json = mapper.valueToTree(doc);
        json.put("generation", 7);
        CharacterDocument elder = mapper.treeToValue(json, CharacterDocument.class);
        assertFalse(VampireV20Rules.evaluate(elder, registry.require("vtm-v20")).issues().stream()
                .anyMatch(issue -> issue.code().startsWith("GENERATION_")));
    }

    @Test
    void quotesExperienceCostsFromManifestAndRespectsTraitLimits() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));

        assertEquals(new AssistantReport.XpQuote(1, 4),
                report.xpQuotes().get("attribute").getFirst());
        assertEquals(new AssistantReport.XpQuote(4, 16),
                report.xpQuotes().get("attribute").getLast());
        assertEquals(new AssistantReport.XpQuote(0, 3),
                report.xpQuotes().get("ability").getFirst());
        assertEquals(new AssistantReport.XpQuote(0, 10),
                report.xpQuotes().get("clanDiscipline").getFirst());
        assertEquals(new AssistantReport.XpQuote(4, 28),
                report.xpQuotes().get("otherDiscipline").getLast());
        assertEquals(new AssistantReport.XpQuote(4, 8), report.xpQuotes().get("virtue").getLast());
        assertEquals(new AssistantReport.XpQuote(9, 18),
                report.xpQuotes().get("humanity").getLast());
        assertEquals(new AssistantReport.XpQuote(9, 9),
                report.xpQuotes().get("willpower").getLast());
    }

    @Test
    void chargesFreebiesForAbilityDotsAboveCreationCapEvenWithUnspentPriorityPoints() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.abilities().put("alertness", 4);
        doc.customAbilities().add(new CharacterDocument.NamedTrait("skill1", "Custom", 5, ""));

        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));

        assertEquals(6, report.freebies().spentOnTraits());
        assertEquals(9, report.freebies().remaining());
        assertEquals(3, report.abilityPriorities().stream()
                .filter(group -> "talents".equals(group.groupId())).findFirst().orElseThrow()
                .spent());
        assertFalse(report.issues().stream()
                .anyMatch(issue -> "ABIL_OVER_PRIORITY".equals(issue.code())));
    }

    @Test
    void countsAssignedImportedAbilitiesInTheChosenGroupAndChargesDotsAboveTheCap() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.customAbilities()
                .add(new CharacterDocument.NamedTrait("foreign", "Dancing", 5, "", "skills"));
        doc.customAbilities().add(new CharacterDocument.NamedTrait("unassigned", "Other", 3, ""));
        doc.customAbilities()
                .add(new CharacterDocument.NamedTrait("talent1", "Slot", 2, "", "skills"));

        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));

        assertEquals(3, report.abilityPriorities().stream()
                .filter(group -> "skills".equals(group.groupId())).findFirst().orElseThrow()
                .spent());
        assertEquals(2, report.abilityPriorities().stream()
                .filter(group -> "talents".equals(group.groupId())).findFirst().orElseThrow()
                .spent());
        assertEquals(4, report.freebies().spentOnTraits());
    }

    @Test
    void assignsPriorityBasedOnDotsEligibleForCreationPoints() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.abilities().put("alertness", 7);
        for (String key : List.of("animal_ken", "crafts", "drive", "etiquette")) {
            doc.abilities().put(key, 3);
        }

        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));

        assertEquals("skills", report.abilityPriorities().getFirst().groupId());
        assertEquals(8, report.freebies().spentOnTraits());
    }

    @Test
    void doesNotChargeTwiceWhenDotsAboveCapAlsoExceedPriorityBudget() {
        CharacterDocument doc = CharacterDocument.newVampireV20("id", "Test");
        doc.abilities().put("alertness", 4);
        for (String key : List.of("athletics", "awareness", "brawl", "empathy")) {
            doc.abilities().put(key, 3);
        }

        AssistantReport report = VampireV20Rules.evaluate(doc, registry.require("vtm-v20"));

        assertEquals(6, report.freebies().spentOnTraits());
        assertEquals(9, report.freebies().remaining());
    }

    @Test
    void capsFlawBonusAtSevenAndTracksFreebies() {
        SystemManifest manifest = registry.require("vtm-v20");
        CharacterDocument base = CharacterDocument.newVampireV20("id-1", "Test");
        CharacterDocument withFlaws = new CharacterDocument(
                base.id(), base.systemId(), base.schemaVersion(), base.mode(),
                base.name(), base.player(), base.chronicle(), base.nature(), base.demeanor(),
                base.concept(), base.clan(), base.generation(), base.sire(), base.portrait(),
                base.attributes(), base.attributeSpecialties(), base.abilities(),
                base.abilitySpecialties(),
                base.customAbilities(), base.disciplines(), base.backgrounds(), base.virtues(),
                base.virtueKinds(),
                base.initialVirtues(),
                List.of(new CharacterDocument.CostedTrait("m1", "Iron Will", 3)),
                List.of(new CharacterDocument.CostedTrait("f1", "Prey Exclusion", 10)),
                base.pathName(), base.pathBearing(), base.humanity(),
                base.willpowerPermanent(), base.willpowerTemporary(), base.bloodPool(),
                base.health(), base.experienceTotal(), base.experienceText(), base.notes(),
                base.extraFields()
        );

        AssistantReport report = VampireV20Rules.evaluate(withFlaws, manifest);
        assertEquals(7, report.freebies().flawBonus());
        assertEquals(10, report.freebies().flawBonusRaw());
        assertEquals(22, report.freebies().totalBudget());
        assertEquals(19, report.freebies().remaining());
        assertTrue(report.issues().stream().anyMatch(i -> "FLAW_CAP".equals(i.code())));
    }
}
