import assert from "node:assert/strict";
import test from "node:test";
import { applyPendingEdits, projectAssistantLimits, withScalarBase } from "../../src/workspace/pendingEdits.ts";

test("keeps later edits when an earlier failed edit is replaced by saved state", () => {
  const saved = { character: { name: "Saved", player: "Original" } };
  const later = { kind: "meta", key: "player", stringValue: "New player" };
  const restored = applyPendingEdits(saved, [later]);
  assert.equal(restored.character.name, "Saved");
  assert.equal(restored.character.player, "New player");
});

test("keeps starting virtue changes and their conflict bases while saving", () => {
  const state = { character: { initialVirtues: {} } };
  const first = withScalarBase(state.character, {
    kind: "initialVirtue",
    key: "conscience",
    intValue: 3
  });
  assert.equal(first.baseIntValue, -1);
  const projected = applyPendingEdits(state, [first]);
  assert.equal(projected.character.initialVirtues.conscience, 3);
  const reset = withScalarBase(projected.character, {
    kind: "initialVirtue",
    key: "conscience",
    intValue: -1
  });
  assert.equal(reset.baseIntValue, 3);
  assert.deepEqual(applyPendingEdits(projected, [reset]).character.initialVirtues, {});
});

test("projects alternate virtue selection and its next edit while saving", () => {
  const state = { character: { virtues: { conscience: 1 }, virtueKinds: {} } };
  const selection = { kind: "virtueKind", key: "conscience", stringValue: "conviction" };
  assert.equal(withScalarBase(state.character, selection).baseStringValue, "conscience");
  const projected = applyPendingEdits(state, [selection,
    { kind: "virtue", key: "conscience", intValue: 0 }]);
  assert.equal(projected.character.virtueKinds.conscience, "conviction");
  assert.equal(projected.character.virtues.conscience, 0);
  assert.equal(withScalarBase(projected.character, { ...selection, stringValue: "conscience" })
      .baseStringValue, "conviction");
});

test("projects a path's Virtues together and records their original values", () => {
  const state = { character: { pathName: "Path of Caine", virtueKinds: { conscience: "conviction" } } };
  const patch = withScalarBase(state.character, {
    kind: "applyPathVirtues", stringValue: "Path of Caine",
    pathVirtues: { conscience: "conviction", self_control: "instinct" }
  });
  assert.deepEqual(patch.baseVirtueKinds, { conscience: "conviction", self_control: "self_control" });
  assert.deepEqual(applyPendingEdits(state, [patch]).character.virtueKinds,
      { conscience: "conviction", self_control: "instinct" });
});

test("projects generation flaws while saves are pending without disturbing other flaws", () => {
  const definitions = {
    14: {
      id: "generation-flaw-14", name: "Четырнадцатое поколение", cost: 2,
      aliases: ["Четырнадцатое поколение", "Fourteenth Generation"]
    },
    15: {
      id: "generation-flaw-15", name: "Пятнадцатое поколение", cost: 4,
      aliases: ["Пятнадцатое поколение", "Fifteenth Generation"]
    }
  };
  const unrelated = { id: "generation-flaw-14", name: "Other", cost: 1 };
  const state = {
    character: { generation: 13, bloodPool: 10, flaws: [unrelated] },
    report: { generationFlaws: definitions, bloodPoolLimits: { 13: 10, 14: 10, 15: 10 } }
  };
  const change = (generation) => ({ kind: "meta", key: "generation", intValue: generation });
  const fourteen = applyPendingEdits(state, [change(14)]);
  assert.deepEqual(fourteen.character.flaws, [unrelated,
    { id: "generation-flaw-14:", name: definitions[14].name, cost: 2 }]);
  const fifteen = applyPendingEdits(state, [change(14), change(15)]);
  assert.deepEqual(fifteen.character.flaws, [unrelated,
    { id: "generation-flaw-15", name: definitions[15].name, cost: 4 }]);
  assert.deepEqual(applyPendingEdits(state, [change(14), change(15), change(13)]).character.flaws, [unrelated]);
  const existing = { id: "imported", name: "FOURTEENTH generation", cost: 1 };
  const reused = applyPendingEdits({
    ...state,
    character: { ...state.character, flaws: [existing] }
  }, [change(14)]);
  assert.deepEqual(reused.character.flaws, [{ ...existing, cost: 2 }]);
  const removedWithReservedId = { id: "generation-flaw-15", name: definitions[14].name, cost: 2 };
  const collision = applyPendingEdits({
    ...state, character: {
      ...state.character, generation: 14,
      flaws: [removedWithReservedId]
    }
  }, [change(15)]);
  assert.deepEqual(collision.character.flaws,
      [{ id: "generation-flaw-15:", name: definitions[15].name, cost: 4 }]);
  const generated = applyPendingEdits(state, [{
    ...change(14),
    generationFlawId: "generation-flaw-new"
  }]);
  assert.equal(generated.character.flaws.at(-1).id, "generation-flaw-new");
  const duplicate = { id: "duplicate", name: definitions[14].name, cost: 2, detail: "Пётр" };
  const duplicated = {
    ...fourteen, character: {
      ...fourteen.character,
      flaws: [...fourteen.character.flaws, duplicate]
    }
  };
  const switched = applyPendingEdits(duplicated, [change(15)]);
  assert.ok(switched.character.flaws.some((flaw) => flaw.id === duplicate.id && flaw.detail === "Пётр"));
  assert.equal(switched.character.flaws.at(-1).cost, 4);
});

test("keeps later clicks visible while an earlier save returns", () => {
  const saved = {
    revision: 1,
    character: {
      attributes: { strength: 1 }, abilities: { alertness: 1 }, virtues: { courage: 1 },
      humanity: 2, willpowerPermanent: 3, willpowerTemporary: 3, bloodPool: 8
    }
  };
  const first = { kind: "ability", key: "alertness", intValue: 2 };
  const second = { kind: "ability", key: "alertness", intValue: 1 };
  const optimistic = applyPendingEdits(saved, [first, second]);
  assert.equal(optimistic.character.abilities.alertness, 1);
  const firstResponse = {
    ...saved, revision: 2, character: {
      ...saved.character,
      abilities: { alertness: 2 }, bloodPool: 9
    }
  };
  const displayed = applyPendingEdits(firstResponse, [second]);
  assert.equal(displayed.character.abilities.alertness, 1);
  assert.equal(displayed.character.bloodPool, 9);
  assert.equal(firstResponse.character.abilities.alertness, 2);
});

test("keeps the latest generation selected while earlier changes are saving", () => {
  const firstResponse = { revision: 2, character: { generation: 10, bloodPool: 8 } };
  const result = applyPendingEdits(firstResponse, [
    { kind: "meta", key: "generation", intValue: 9 },
    { kind: "meta", key: "generation", intValue: 8 }
  ]);
  assert.equal(result.character.generation, 8);
  assert.equal(result.character.bloodPool, 8);
  assert.equal(firstResponse.character.generation, 10);
});

test("applies queued willpower changes in order", () => {
  const state = { character: { willpowerPermanent: 5, willpowerTemporary: 5 } };
  const result = applyPendingEdits(state, [
    { kind: "willpowerPermanent", intValue: 2 },
    { kind: "willpowerTemporary", intValue: 4 }
  ]);
  assert.equal(result.character.willpowerPermanent, 2);
  assert.equal(result.character.willpowerTemporary, 2);
});

test("keeps pending ratings when a portrait response arrives first", () => {
  const portraitResponse = {
    revision: 3, character: {
      portrait: { assetId: "portrait-1" }, attributes: { strength: 1 }
    }
  };
  const displayed = applyPendingEdits(portraitResponse, [
    { kind: "attribute", key: "strength", intValue: 3 }
  ]);
  assert.equal(displayed.character.attributes.strength, 3);
  assert.equal(displayed.character.portrait.assetId, "portrait-1");
  assert.equal(portraitResponse.character.attributes.strength, 1);
});

test("keeps later text edits without masking unrelated saved changes", () => {
  const firstResponse = {
    revision: 2, character: {
      name: "Ann", notes: "Old note", clan: "brujah",
      attributeSpecialties: { strength: "Old" }, abilitySpecialties: {}
    }
  };
  const result = applyPendingEdits(firstResponse, [
    { kind: "meta", key: "name", stringValue: "Anna" },
    { kind: "notes", stringValue: "New note" },
    { kind: "attributeSpecialty", key: "strength", stringValue: "Lifting" }
  ]);
  assert.equal(result.character.name, "Anna");
  assert.equal(result.character.notes, "New note");
  assert.equal(result.character.attributeSpecialties.strength, "Lifting");
  assert.equal(result.character.clan, "brujah");
  assert.equal(firstResponse.character.name, "Ann");
  assert.equal(applyPendingEdits(firstResponse, []).character.name, "Ann");
});

test("uses the projected value as the base for a subsequent text or rating edit", () => {
  const state = { character: { name: "Ann", attributes: { strength: 1 }, health: ["none"] } };
  const projected = applyPendingEdits(state, [
    { kind: "meta", key: "name", stringValue: "Anna" },
    { kind: "attribute", key: "strength", intValue: 2 }
  ]);
  assert.equal(withScalarBase(projected.character,
      { kind: "meta", key: "name", stringValue: "Anne" }).baseStringValue, "Anna");
  assert.equal(withScalarBase(projected.character,
      { kind: "attribute", key: "strength", intValue: 3 }).baseIntValue, 2);
  assert.equal(withScalarBase(projected.character,
      { kind: "healthSlot", intValue: 0, stringValue: "bashing" }).baseStringValue, "none");
});

test("tracks pending mode and generation when preparing later edits", () => {
  const state = {
    character: { mode: "creation", generation: 8, bloodPool: 15 },
    report: { bloodPoolLimits: { 8: 15, 13: 10 } }
  };
  const projected = applyPendingEdits(state, [
    { kind: "mode", stringValue: "freebie" },
    { kind: "meta", key: "generation", intValue: 13 }
  ]);
  assert.equal(withScalarBase(projected.character,
      { kind: "mode", stringValue: "experience" }).baseStringValue, "freebie");
  assert.equal(withScalarBase(projected.character, {
    kind: "bloodPool",
    intValue: 9
  }).baseIntValue, 10);
  const multiple = applyPendingEdits(state, [
    { kind: "meta", key: "generation", intValue: 13 },
    { kind: "meta", key: "generation", intValue: 8 },
    { kind: "bloodPool", intValue: 14 }
  ]);
  assert.equal(withScalarBase(multiple.character, {
    kind: "bloodPool",
    intValue: 13
  }).baseIntValue, 14);
  const unchanged = applyPendingEdits({ ...state, character: { ...state.character, generation: 13 } },
      [{ kind: "meta", key: "generation", intValue: 13 }]);
  assert.equal(unchanged.character.bloodPool, 15);
});

test("uses server-provided limits while generation changes are awaiting save", () => {
  const report = {
    generation: 4, traitMax: 9, bloodPoolMax: 50, bloodPerTurn: 10,
    traitLimits: { 4: 9, 13: 5 }, bloodPoolLimits: { 4: 50, 13: 10 },
    bloodPerTurnLimits: { 4: 10, 13: 1 }
  };
  const projected = projectAssistantLimits(report, 13);
  assert.equal(projected.traitMax, 5);
  assert.equal(projected.bloodPoolMax, 10);
  assert.equal(projected.bloodPerTurn, 1);
  assert.equal(report.traitMax, 9);
  assert.equal(projectAssistantLimits(report, 99).traitMax, 9);
});

test("uses the complete server quote list when a lower generation raises the trait limit", () => {
  const normalQuotes = { attribute: [{ current: 4, cost: 16 }] };
  const maximumQuotes = { attribute: [{ current: 4, cost: 16 }, { current: 8, cost: 32 }] };
  const report = {
    generation: 13, traitMax: 5, traitLimits: { 4: 9, 13: 5 },
    bloodPoolMax: 10, bloodPerTurn: 1, xpQuotes: normalQuotes, maximumXpQuotes: maximumQuotes
  };
  assert.deepEqual(projectAssistantLimits(report, 4).xpQuotes, maximumQuotes);
  assert.deepEqual(projectAssistantLimits(report, 13).xpQuotes, normalQuotes);
  assert.deepEqual(projectAssistantLimits({
    ...report,
    maximumXpQuotes: undefined
  }, 4).xpQuotes, normalQuotes);
});

test("keeps pending list edits separate from a renamed entry and other records", () => {
  const before = {
    id: "a",
    name: "Old",
    value: 1,
    specialty: "",
    abilityGroup: null,
    clanDiscipline: null
  };
  const latest = { id: "a", name: "Remote", value: 1, specialty: "" };
  const remoteAddition = { id: "b", name: "Other", value: 2, specialty: "" };
  const localEdit = { ...before, value: 3 };
  const state = { character: { backgrounds: [latest, remoteAddition] } };
  const merged = applyPendingEdits(state, [{
    kind: "backgrounds", baseNamedList: [before],
    namedList: [localEdit]
  }]);
  assert.deepEqual(merged.character.backgrounds, [localEdit, remoteAddition]);
  assert.deepEqual(state.character.backgrounds, [latest, remoteAddition]);

  const removed = applyPendingEdits(state, [{
    kind: "backgrounds",
    baseNamedList: [before],
    namedList: []
  }]);
  assert.deepEqual(removed.character.backgrounds, [remoteAddition]);
});

test("keeps a pending imported ability category with its original name", () => {
  const before = {
    id: "foreign", name: "Dance", value: 2, specialty: "", abilityGroup: null,
    clanDiscipline: null
  };
  const latest = { ...before, name: "Dancing" };
  const edited = { ...before, abilityGroup: "skills" };
  const state = { character: { customAbilities: [latest] } };
  const result = applyPendingEdits(state, [{
    kind: "customAbilities", baseNamedList: [before],
    namedList: [edited]
  }]);
  assert.deepEqual(result.character.customAbilities, [edited]);
});

test("keeps the name and cost of a pending flaw together", () => {
  const before = { id: "f1", name: "Плохое зрение", cost: 1 };
  const latest = { id: "f1", name: "Другое", cost: 1 };
  const edited = { ...before, cost: 3 };
  const other = { id: "f2", name: "Другая запись", cost: 2 };
  const state = { character: { flaws: [latest, other] } };
  const result = applyPendingEdits(state, [{
    kind: "flaws",
    baseCostedList: [before],
    costedList: [edited]
  }]);
  assert.deepEqual(result.character.flaws, [edited, other]);
});

test("keeps a pending merit detail attached to its selected name and cost", () => {
  const before = { id: "m", name: "Язык", cost: 1, detail: "Французский" };
  const latest = { id: "m", name: "Другое", cost: 2, detail: "" };
  const edited = { ...before, detail: "Немецкий" };
  const state = { character: { merits: [latest] } };
  const result = applyPendingEdits(state, [{
    kind: "merits",
    baseCostedList: [before],
    costedList: [edited]
  }]);
  assert.deepEqual(result.character.merits, [edited]);
});

test("keeps a pending discipline affiliation alongside a remote rating change", () => {
  const before = { id: "d", name: "Auspex", value: 1, specialty: "" };
  const latest = { ...before, value: 2 };
  const edited = { ...before, clanDiscipline: false };
  const result = applyPendingEdits({ character: { disciplines: [latest] } }, [{
    kind: "disciplines", baseNamedList: [before], namedList: [edited]
  }]);
  assert.deepEqual(result.character.disciplines, [{ ...latest, clanDiscipline: false }]);
});

test("treats omitted and null optional fields as the same server value", () => {
  const before = { id: "d", name: "Auspex", value: 1, specialty: "" };
  const latest = { ...before, clanDiscipline: true };
  const edited = { ...before, value: 2, clanDiscipline: null };
  const result = applyPendingEdits({ character: { disciplines: [latest] } }, [{
    kind: "disciplines", baseNamedList: [before], namedList: [edited]
  }]);
  assert.deepEqual(result.character.disciplines, [{ ...latest, value: 2 }]);
});

test("keeps a pending discipline name and affiliation together", () => {
  const before = {
    id: "d", name: "Fortitude", value: 1, specialty: "", abilityGroup: null,
    clanDiscipline: null
  };
  const latest = { ...before, clanDiscipline: true };
  const edited = { ...before, name: "Auspex" };
  const result = applyPendingEdits({ character: { disciplines: [latest] } }, [{
    kind: "disciplines", baseNamedList: [before], namedList: [edited]
  }]);
  assert.deepEqual(result.character.disciplines, [edited]);
});

test("keeps a pending discipline name and rating together during a conflict", () => {
  const before = {
    id: "d", name: "Fortitude", value: 1, specialty: "", abilityGroup: null,
    clanDiscipline: null
  };
  const renamed = { ...before, name: "Auspex" };
  const increased = { ...before, value: 2 };
  for (const [latest, edited] of [[renamed, increased], [increased, renamed]]) {
    const result = applyPendingEdits({ character: { disciplines: [latest] } }, [{
      kind: "disciplines", baseNamedList: [before], namedList: [edited]
    }]);
    assert.deepEqual(result.character.disciplines, [edited]);
  }
});

test("keeps health slot changes independent", () => {
  const state = { character: { health: ["none", "lethal", "none", "none", "none", "none", "none"] } };
  const result = applyPendingEdits(state, [{
    kind: "healthSlot",
    intValue: 0,
    stringValue: "bashing"
  }]);
  assert.deepEqual(result.character.health.slice(0, 2), ["bashing", "lethal"]);
  assert.equal(state.character.health[0], "none");
  const extra = applyPendingEdits(state, [{
    kind: "healthSlot",
    intValue: 7,
    stringValue: "lethal"
  }]);
  assert.equal(extra.character.health[7], "lethal");
  assert.equal(withScalarBase(state.character,
      { kind: "healthSlot", intValue: 7, stringValue: "lethal" }).baseStringValue, "none");
});

test("tracks pending page-two descriptive fields and lists", () => {
  const state = { character: { details: undefined } };
  const patchText = withScalarBase(state.character, {
    kind: "detail", key: "dateOfBirth", stringValue: "1894-05-12"
  });
  assert.equal(patchText.baseStringValue, "");
  const updated = applyPendingEdits(state, [
    patchText,
    { kind: "detail", key: "history", stringValue: "Embraced in Vienna" },
    {
      kind: "otherTraits", baseNamedList: [], namedList: [
        { id: "ot1", name: "Lore: Kindred", value: 2, specialty: "" }
      ]
    },
    {
      kind: "rituals", baseRitualList: [], ritualList: [
        { id: "r1", name: "Ward", level: "2" }
      ]
    },
    {
      kind: "combat", baseCombatList: [], combatList: [
        {
          id: "c1",
          name: "Dagger",
          difficulty: "4",
          damage: "Str+1",
          range: "-",
          rate: "-",
          clip: "-",
          size: "P"
        }
      ]
    }
  ]);
  assert.equal(updated.character.details.dateOfBirth, "1894-05-12");
  assert.equal(updated.character.details.history, "Embraced in Vienna");
  assert.equal(updated.character.details.otherTraits[0].name, "Lore: Kindred");
  assert.equal(updated.character.details.rituals[0].level, "2");
  assert.equal(updated.character.details.combat[0].damage, "Str+1");
  assert.equal(withScalarBase(updated.character, {
    kind: "detail", key: "dateOfBirth", stringValue: "1895"
  }).baseStringValue, "1894-05-12");
});
