import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { URL } from "node:url";
import { backgroundEffectKey, backgroundRatingKey } from "../../src/sheet/catalog/backgroundRatings.ts";

const readJson = (url) => JSON.parse(readFileSync(new URL(url, import.meta.url), "utf8"));
const groups = readJson("../../../backend/src/main/resources/systems/vtm-choice-groups.json").backgrounds;
const en = readJson("../../../backend/src/main/resources/locales/en.json");
const ru = readJson("../../../backend/src/main/resources/locales/ru.json");
const manifest = readJson("../../../backend/src/main/resources/systems/v20/vtm-v20.json");
const choices = ["Anarch Status", "Status Camarilla", "Status Sabbat", "Anarch Information Exchange",
  "Armory", "Communal Haven Luxury", "Communal Haven Size", "Communal Haven Security",
  "Domain Size", "Domain Security", "Contacts", "Black Hand Membership", "Generation", "Herd",
  "Resources", "Retainers", "Allies", "Alternate Identity", "Fame", "Influence", "Mentor", "Rituals",
  "Spirit Slaves", "Blasphemous Shrine", "Memento De Morte", "Cult"].map((value) => {
  const normalize = (text) => text.toLowerCase().replaceAll(/[^\p{L}\p{N}]/gu, "");
  const group = groups.find((item) => normalize(item.en) === normalize(value));
  return { value, label: group.ru, aliases: [group.en, group.ru] };
});

test("background descriptions match imported names and exist in both locales", () => {
  for (const choice of choices) {
    for (let rating = 1; rating <= 5; rating++) {
      const key = backgroundRatingKey(choice.aliases[0], rating, choices);
      assert.equal(backgroundRatingKey(choice.aliases[1], rating, choices), key);
      const category = key.split(".", 3)[2];
      assert.ok(en.sheet.backgroundRatings[category][rating]);
      assert.ok(ru.sheet.backgroundRatings[category][rating]);
    }
  }
  assert.equal(backgroundRatingKey("Status", 1, choices), undefined);
  assert.equal(backgroundRatingKey("Anarch Status", 0, choices), undefined);
  assert.equal(backgroundRatingKey("Членство в Чёрной Руке".normalize("NFD"), 3, choices),
      "sheet.backgroundRatings.blackHand.3");
  assert.equal(backgroundRatingKey("Членство в Черной Руке", 3, choices), "sheet.backgroundRatings.blackHand.3");
  assert.equal(backgroundRatingKey(" Поколение. ", 3, choices), "sheet.backgroundRatings.generation.3");
});

test("each background in the manifest has a translated description or a variant hint", () => {
  const normalize = (text) => text.toLowerCase().replaceAll(/[^\p{L}\p{N}]/gu, "");
  const options = manifest.dictionaries.vtm_v20_backgrounds.map((id) => {
    const value = id.split("_").map((part) => part[0].toUpperCase() + part.slice(1)).join(" ");
    const group = groups.find((item) => normalize(item.en) === normalize(value));
    assert.ok(group, `Missing aliases for ${id}`);
    return { value, label: group.ru, aliases: [group.en, group.ru] };
  });
  for (const option of options) {
    for (let rating = 1; rating <= 5; rating++) {
      const key = backgroundRatingKey(option.value, rating, options);
      assert.ok(key, `Missing description for ${option.value}`);
      const parts = key.split(".");
      for (const locale of [en, ru]) {
        assert.ok(parts.reduce((current, part) => current?.[part], locale), `Missing translation: ${key}`);
      }
    }
  }
});

test("compound background hints are available before spending a dot", () => {
  const options = ["Domain", "Communal Haven", "Status"].map((value) => ({ value, label: value }));
  assert.equal(backgroundRatingKey("Domain", 0, options), "sheet.backgroundHints.domain");
  assert.equal(backgroundRatingKey("Communal Haven", 0, options), "sheet.backgroundHints.haven");
  assert.equal(backgroundRatingKey("Status", 0, options), "sheet.backgroundHints.status");
});

test("shared background effects resolve for both languages and only for selected ratings", () => {
  for (const choice of choices.filter((item) => ["Domain Size", "Domain Security", "Contacts", "Herd", "Fame",
    "Anarch Information Exchange", "Anarch Status", "Status Camarilla", "Status Sabbat",
    "Black Hand Membership", "Rituals"].includes(item.value))) {
    const key = backgroundEffectKey(choice.aliases[0], 1, choices);
    assert.equal(backgroundEffectKey(choice.aliases[1], 1, choices), key);
    assert.equal(backgroundEffectKey(choice.value, 0, choices), undefined);
    const effect = key.split(".", 3)[2];
    assert.ok(en.sheet.backgroundEffects[effect]);
    assert.ok(ru.sheet.backgroundEffects[effect]);
  }
  assert.equal(backgroundEffectKey("Resources", 1, choices), undefined);
});
