import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { URL } from "node:url";
import { IntlMessageFormat } from "intl-messageformat";
import { choiceLabel, normalizeChoice as normalize, sameChoice } from "../../src/sheet/catalog/choiceLabels.ts";

const read = (path) => JSON.parse(readFileSync(new URL(path, import.meta.url), "utf8"));
const choices = read("../../../backend/src/main/resources/systems/vtm-choices.json").clans;
const disciplineChoices = read("../../../backend/src/main/resources/systems/vtm-choice-groups.json").disciplines;
const catalog = read("../../../backend/src/main/resources/systems/vtm-clan-disciplines.json");

test("every offered clan has an automatic rule or an explicit manual choice", () => {
  const names = new Set(catalog.disciplines.map((item) => item.name));
  for (const choice of choices) {
    const rule = catalog.clans.find((item) => item.name === choice.en);
    assert.ok(rule, `Missing clan: ${choice.en}`);
    assert.ok(rule.aliases.some((alias) => normalize(alias) === normalize(choice.ru)), choice.en);
    assert.equal(Number(Boolean(rule.freeChoice)) + Number(Boolean(rule.manual))
        + Number(Boolean(rule.disciplines)), 1, choice.en);
    for (const discipline of rule.disciplines ?? []) assert.ok(names.has(discipline), discipline);
    if (rule.freeFirstDot) assert.ok(rule.disciplines.includes(rule.freeFirstDot), rule.name);
  }
});

test("clan aliases do not select conflicting rules", () => {
  const owners = new Map();
  for (const clan of catalog.clans) {
    for (const alias of clan.aliases) {
      const key = normalize(alias);
      assert.ok(!owners.has(key) || owners.get(key) === clan.name, alias);
      owners.set(key, clan.name);
    }
  }
});

test("the legacy Ahrimanes alias displays the corrected Russian name", () => {
  const clan = choices.find((item) => item.en === "Ahrimanes");
  assert.equal(choiceLabel([{
        value: clan.en,
        label: clan.ru,
        aliases: clan.aliases
      }], "Ангра-Майнью"),
      "Аримейн");
});

test("legacy plural Russian clan names display singular labels and use vtmcl groups", () => {
  const options = choices.map((clan) => ({
    value: clan.en,
    label: clan.ru,
    aliases: clan.aliases
  }));
  assert.equal(choiceLabel(options, "Каппадокийцы"), "Каппадокиец");
  assert.equal(choiceLabel(options, "Ассамиты"), "Ассамит");
  assert.equal(choiceLabel(options, "Горгульи"), "Горгулья");
  assert.equal(choiceLabel(options, "Пандеры"), "Пандер");
  assert.equal(choiceLabel(options, "Каитифы"), "Каитиф");
  assert.equal(choiceLabel(options, "Предвестники Черепов"), "Предвестники Черепов");

  const allowedGroups = new Map([
    ["Camarilla", "Камарилья"],
    ["Sabbat", "Шабаш"],
    ["Independent", "Независимые"],
    ["Camarilla bloodlines", "Линии крови Камарильи"],
    ["Sabbat bloodlines", "Линии крови Шабаша"],
    ["Independent bloodlines", "Линии крови независимых"],
    ["Exterminated bloodlines", "Истреблённые линии крови"]
  ]);
  for (const clan of choices) {
    assert.equal(allowedGroups.get(clan.group?.en), clan.group?.ru, clan.en);
  }
});

test("offered discipline names match the server's aliases", () => {
  for (const choice of disciplineChoices) {
    const rule = catalog.disciplines.find((item) => item.name === choice.en);
    assert.ok(rule, `Missing discipline: ${choice.en}`);
    for (const label of [choice.en, choice.ru]) {
      assert.ok(rule.aliases.some((alias) => normalize(alias) === normalize(label)), label);
    }
  }
});

test("out-of-clan cost uses natural singular and plural wording", () => {
  const ru = read("../../../backend/src/main/resources/locales/ru.json");
  const en = read("../../../backend/src/main/resources/locales/en.json");
  const russian = new IntlMessageFormat(ru.assistant.warnNonClanDisciplines, "ru");
  const english = new IntlMessageFormat(en.assistant.warnNonClanDisciplines, "en");
  assert.match(russian.format({ dots: 1, cost: 7 }), /1 точка за 7 свободных пунктов/);
  assert.match(russian.format({ dots: 2, cost: 14 }), /2 точки за 14 свободных пунктов/);
  assert.match(english.format({ dots: 1, cost: 7 }), /1 dot cost 7 freebie points/);
});

test("recognizes translated names and spelling variants as the same discipline", () => {
  const options = [{ value: "Auspex", label: "Прорицание", aliases: ["Auspex", "Прорицание"] },
    { value: "Celerity", label: "Стремительность" }];
  assert.equal(sameChoice(options, "auspex ", "Прорицание"), true);
  assert.equal(sameChoice(options, "Прорицание", "Стремительность"), false);
  assert.equal(sameChoice(options, "Зелёный путь", "Зеленый путь"), true);
});
