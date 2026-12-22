import assert from "node:assert/strict";
import test from "node:test";
import { IntlMessageFormat } from "intl-messageformat";
import compendium from "../../../backend/src/main/resources/systems/vtm-compendium.json" with { type: "json" };
import groups from "../../../backend/src/main/resources/systems/vtm-choice-groups.json" with { type: "json" };
import costs from "../../../backend/src/main/resources/systems/vtm-costed-traits.json" with { type: "json" };
import ru from "../../../backend/src/main/resources/locales/ru.json" with { type: "json" };
import {
  buildCostedChoices, costedChoiceIssue, costedChoiceKey, findCostedChoice
} from "../../src/sheet/catalog/costedChoices.ts";
import { normalizeChoice } from "../../src/sheet/catalog/choiceLabels.ts";

const expectedGroups = {
  ru: ["Физические", "Ментальные", "Социальные", "Сверхъестественные",
    "Баали", "Горгульи", "Дочери Какофонии", "Истинные Бруха", "Киасиды", "Нагараджа",
    "Предвестники Черепов", "Салюбри", "Самеди", "Аласторы", "Ассамиты", "Бруха", "Вентру",
    "Гангрелы", "Джованни", "Каитиф", "Ласомбра", "Малкавиане", "Носферату",
    "Последователи Сета", "Равнос", "Тореадор", "Тремер", "Цимисхи"],
  en: ["Physical", "Mental", "Social", "Supernatural", "Baali", "Daughters of Cacophony",
    "Gargoyles", "Harbingers of Skulls", "Kiasyd", "Nagaraja", "Salubri", "Samedi", "True Brujah",
    "Alastors", "Assamites", "Brujah", "Caitiff", "Followers of Set", "Gangrel", "Giovanni",
    "Lasombra", "Malkavians", "Nosferatu", "Ravnos", "Toreador", "Tremere", "Tzimisce", "Ventrue"]
};

for (const kind of ["merits", "flaws"]) {
  for (const locale of ["ru", "ru-RU", "en", "en-US"]) {
    test(`${kind} follow the requested group order in ${locale}`, () => {
      const choices = buildCostedChoices(compendium[kind], groups[kind], costs[kind], locale);
      assert.equal(choices.length, compendium[kind].reduce((sum, name) => sum + costs[kind][name].length, 0));
      assert.deepEqual(Object.keys(costs[kind]).toSorted(), [...compendium[kind]].toSorted());
      assert.ok(choices.every((choice) => Number.isInteger(choice.cost) && choice.cost > 0));
      assert.equal(new Set(choices.map(costedChoiceKey)).size, choices.length);
      assert.deepEqual([...new Set(choices.map((choice) => choice.group))],
          expectedGroups[locale.startsWith("ru") ? "ru" : "en"]);
      assert.ok(choices.every((choice) => choice.group && choice.label));
      const collator = new Intl.Collator(locale, { sensitivity: "base" });
      for (let i = 1; i < choices.length; i++) {
        if (choices[i - 1].group === choices[i].group) {
          assert.ok(collator.compare(choices[i - 1].label, choices[i].label) <= 0);
        }
      }
    });
  }
}

test("keeps distinct costs for each variant and matches imported names", () => {
  const choices = buildCostedChoices(compendium.flaws, groups.flaws, costs.flaws, "ru");
  const variants = choices.filter((choice) => choice.value === "Плохое зрение");
  assert.deepEqual(variants.map((choice) => choice.cost), [1, 3]);
  assert.notEqual(costedChoiceKey(variants[0]), costedChoiceKey(variants[1]));
  assert.equal(findCostedChoice(choices, "Bad Sight", 3)?.value, "Плохое зрение");
  assert.equal(findCostedChoice(choices, "Bad Sight", 2), undefined);
  assert.equal(costedChoiceIssue(choices, "Bad Sight", 0), "missingCost");
  assert.equal(costedChoiceIssue(choices, "Bad Sight", 2), "invalidCost");
  assert.equal(costedChoiceIssue(choices, "Bad Sight", 3), undefined);
  assert.equal(costedChoiceIssue(choices, "Unknown imported flaw", 2), undefined);
  assert.equal(costedChoiceIssue(choices, "Unknown imported flaw", 0), "missingCost");
  assert.equal(costedChoiceIssue(choices, "", 0), undefined);
  assert.equal(findCostedChoice(choices, "Unknown imported flaw", 2), undefined);
  const merits = buildCostedChoices(compendium.merits, groups.merits, costs.merits, "ru");
  assert.equal(findCostedChoice(merits, "Каскадёр".normalize("NFD"), 3)?.value, "Каскадёр");
  assert.equal(findCostedChoice(merits, "Каскадер", 3)?.value, "Каскадёр");
  const format = new IntlMessageFormat(ru.sheet.fields.costedOption, "ru");
  assert.equal(format.format({
    name: variants[0].label,
    cost: variants[0].cost
  }), "Плохое зрение (1 пункт)");
  assert.equal(format.format({
    name: variants[1].label,
    cost: variants[1].cost
  }), "Плохое зрение (3 пункта)");
});

test("normalized merit and flaw aliases do not identify different traits", () => {
  for (const kind of ["merits", "flaws"]) {
    const owners = new Map();
    for (const choice of buildCostedChoices(compendium[kind], groups[kind], costs[kind], "ru")) {
      for (const alias of [choice.value, ...(choice.aliases ?? [])]) {
        const key = normalizeChoice(alias);
        assert.ok(!owners.has(key) || owners.get(key) === choice.value, alias);
        owners.set(key, choice.value);
      }
    }
  }
});
