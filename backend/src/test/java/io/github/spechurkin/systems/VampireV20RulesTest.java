package io.github.spechurkin.systems;

import io.github.spechurkin.systems.calculators.VampireV20Rules;
import io.github.spechurkin.workspace.CharacterDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VampireV20RulesTest {
    private final SystemRegistry registry = new SystemRegistry();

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
    void capsFlawBonusAtSevenAndTracksFreebies() {
        SystemManifest manifest = registry.require("vtm-v20");
        CharacterDocument base = CharacterDocument.newVampireV20("id-1", "Test");
        CharacterDocument withFlaws = new CharacterDocument(
            base.id(), base.systemId(), base.schemaVersion(), base.mode(),
            base.name(), base.player(), base.chronicle(), base.nature(), base.demeanor(),
            base.concept(), base.clan(), base.generation(), base.sire(), base.portrait(),
            base.attributes(), base.attributeSpecialties(), base.abilities(), base.abilitySpecialties(),
            base.customAbilities(), base.disciplines(), base.backgrounds(), base.virtues(),
            List.of(new CharacterDocument.CostedTrait("m1", "Iron Will", 3)),
            List.of(new CharacterDocument.CostedTrait("f1", "Prey Exclusion", 10)),
            base.pathName(), base.pathBearing(), base.humanity(),
            base.willpowerPermanent(), base.willpowerTemporary(), base.bloodPool(),
            base.health(), base.experienceTotal(), base.notes(), base.extraFields()
        );

        AssistantReport report = VampireV20Rules.evaluate(withFlaws, manifest);
        assertEquals(7, report.freebies().flawBonus());
        assertEquals(10, report.freebies().flawBonusRaw());
        assertEquals(22, report.freebies().totalBudget());
        assertEquals(19, report.freebies().remaining());
        assertTrue(report.issues().stream().anyMatch(i -> "FLAW_CAP".equals(i.code())));
    }
}
