import assert from "node:assert/strict";
import test from "node:test";
import { backgroundLabel, choiceLabel, disciplineLabel } from "../../src/sheet/catalog/choiceLabels.ts";

test("displays translated imported choices while preserving unknown names", () => {
  const options = [{
    value: "Memento De Morte", label: "Память о смерти",
    aliases: ["Memento de Morte", "Память о смерти"]
  }];
  assert.equal(choiceLabel(options, "MEMENTO-DE-MORTE"), "Память о смерти");
  assert.equal(choiceLabel(options, "память о смерти"), "Память о смерти");
  assert.equal(choiceLabel(options, "A custom name"), "A custom name");
  assert.equal(choiceLabel(options, ""), "");
});

test("matches equivalent composed and decomposed Unicode names", () => {
  const options = [{
    value: "Black Hand Membership", label: "Членство в Чёрной Руке",
    aliases: ["Членство в Чёрной Руке"]
  }];
  assert.equal(choiceLabel(options, "Членство в Чёрной Руке".normalize("NFD")), "Членство в Чёрной Руке");
  assert.equal(choiceLabel(options, "Членство в Черной Руке"), "Членство в Чёрной Руке");
});

test("translates discipline names in both directions and keeps custom names", () => {
  assert.equal(disciplineLabel("Auspex", "ru-RU"), "Ясновидение");
  assert.equal(disciplineLabel("Ясновидение", "en"), "Auspex");
  assert.equal(disciplineLabel("Своя дисциплина", "ru"), "Своя дисциплина");
});

test("translates background names in both directions and keeps custom names", () => {
  assert.equal(backgroundLabel("Resources", "ru-RU"), "Богатство");
  assert.equal(backgroundLabel("Status Camarilla", "ru"), "Статус в Камарилье");
  assert.equal(backgroundLabel("Богатство", "en"), "Resources");
  assert.equal(backgroundLabel("Свой факт", "ru"), "Свой факт");
});
