import assert from "node:assert/strict";
import test from "node:test";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";

test("sheet displays existing specialties without requiring a high rating", async () => {
  const server = await createServer({
    server: {
      middlewareMode: true, hmr: false,
      watch: { ignored: ["**/*"] }
    }, appType: "custom", logLevel: "silent"
  });
  try {
    const { VampireV20Sheet } = await server.ssrLoadModule("/src/sheet/vampire/VampireV20Sheet.tsx");
    const { I18nContext } = await server.ssrLoadModule("/src/i18n/useI18n.ts");
    const character = {
      id: "test", name: "", generation: 13, attributes: { strength: 2 },
      attributeSpecialties: { strength: "Мышцы" }, abilities: { crafts: 2 },
      abilitySpecialties: { crafts: "Ёлки" }, customAbilities: [],
      disciplines: [
        { id: "d", name: "Auspex", value: 1, specialty: "Зрение" },
        { id: "d4", name: "Dominate", value: 4, specialty: "" }
      ],
      backgrounds: [{ id: "b", name: "Allies", value: 1, specialty: null }],
      virtues: {}, merits: [], flaws: [], pathName: "Humanity", pathBearing: "", humanity: 5,
      willpowerPermanent: 3, willpowerTemporary: 3, bloodPool: 5, health: [],
      experienceText: "0", notes: "", clan: "followers_of_set", nature: "thrill_seeker"
    };
    const manifest = {
      sections: [
        {
          id: "header_meta", titleKey: "meta", fields: [
            { id: "nature", type: "combobox", labelKey: "nature", dictionaryRef: "archetypes" },
            { id: "clan", type: "combobox", labelKey: "clan", dictionaryRef: "vtm_v20_clans" },
            { id: "generation", type: "select_number", labelKey: "generation", min: 4, max: 15 }
          ]
        },
        {
          id: "attributes",
          titleKey: "attributes",
          groups: [{ id: "physical", titleKey: "physical", items: ["strength"] }]
        },
        {
          id: "abilities",
          titleKey: "abilities",
          groups: [{ id: "skills", titleKey: "skills", items: ["crafts"] }]
        }
      ],
      dictionaries: {
        archetypes: ["thrill_seeker", "jester"],
        vtm_v20_clans: ["followers_of_set", "toreador"]
      }
    };
    const report = { traitMax: 5, bloodPoolMax: 10, bloodPerTurn: 1, disciplineClassifications: {} };
    const markup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        {
          value: {
            localeCode: "ru",
            t: (key, values) => values
                ? `${key}:${Object.values(values).join("|")}`
                : key
          }
        },
        React.createElement(VampireV20Sheet, {
          character, manifest, report, portraitVersion: "0",
          inert: false, portraitBusy: false, onPatch: () => {
          }, onUploadPortrait: () => {
          }, onClearPortrait: () => {
          }
        })));
    for (const value of ["Мышцы", "Ёлки", "Зрение"]) assert.match(markup, new RegExp(`value="${value}"`));
    const specialtiesStart = markup.indexOf("vtm-specialties-summary");
    const attrStart = markup.indexOf(">physical<");
    const abilEnd = markup.indexOf("sheet.sections.advantages");
    assert.ok(specialtiesStart > abilEnd && attrStart > 0);
    const attrAndAbilMarkup = markup.slice(attrStart, abilEnd);
    assert.equal(
        (attrAndAbilMarkup.match(/class="no-print"><input[^>]*trait-specialty/g) ?? []).length,
        2
    );
    assert.equal(
        (attrAndAbilMarkup.match(/trait-specialty/g) ?? []).length,
        4 // 2 screen inputs + 2 print spans, both inside .no-print wrappers
    );
    assert.match(attrAndAbilMarkup, /value="Мышцы"/);
    assert.match(attrAndAbilMarkup, /value="Ёлки"/);
    const disciplinesMarkup = markup.slice(abilEnd, specialtiesStart);
    assert.match(disciplinesMarkup, /sheet\.fields\.disciplineKindFor:Ясновидение/);
    assert.match(disciplinesMarkup, /class="no-print"><input[^>]*aria-label="sheet\.fields\.specialtyFor:Доминирование"/);
    assert.match(disciplinesMarkup, /class="no-print"><input[^>]*aria-label="sheet\.fields\.specialtyFor:Ясновидение"/);
    const specialtiesMarkup = markup.slice(specialtiesStart, markup.indexOf("sheet.fields.humanity"));
    assert.match(specialtiesMarkup, /<span>Мышцы<\/span>/);
    assert.match(specialtiesMarkup, /<span>Ёлки<\/span>/);
    assert.match(specialtiesMarkup, /<span>Ясновидение<\/span><span>Зрение<\/span>/);
    assert.match(markup, /<option value="Followers of Set">Последователи Сета<\/option>/);
    assert.match(markup, /<option value="Thrill-Seeker">Сорвиголова<\/option>/);
    assert.match(markup, /value="Последователи Сета"/);
    assert.match(markup, /value="Сорвиголова"/);
    assert.doesNotMatch(markup, /<option value="followers_of_set"/);
    assert.doesNotMatch(markup, /<option value="thrill_seeker"/);
    assert.match(markup, /<span class="print-choice-value sheet-input">13<\/span>/);
    assert.match(markup, /data-sheet-page="1"/);
    assert.match(markup, /data-sheet-page="2"/);
    const page1 = markup.slice(markup.indexOf("data-sheet-page=\"1\""), markup.indexOf("data-sheet-page=\"2\""));
    const page2 = markup.slice(markup.indexOf("data-sheet-page=\"2\""));
    assert.doesNotMatch(page1, /<img\b/);
    assert.match(page2, /<img\b[^>]*class="no-print"[^>]*width="144" height="180"/);
    assert.equal((markup.match(/<img\b/g) ?? []).length, 1);
    const withPortrait = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "ru", t: (key) => key } },
        React.createElement(VampireV20Sheet, {
          character: {
            ...character,
            portrait: { assetId: "p1", sha256: "abc", mimeType: "image/png", localPath: "", remoteUrl: null }
          }, manifest, report, portraitVersion: "0", inert: false, portraitBusy: false,
          onPatch: () => {
          }, onUploadPortrait: () => {
          }, onClearPortrait: () => {
          }
        })));
    assert.match(withPortrait, /<img\b[^>]*src="\/media\/p1\?v=0"/);
    assert.doesNotMatch(withPortrait, /<img\b[^>]*class="no-print"/);
    assert.match(markup, /class="small sheet-hint no-print"/);
    assert.doesNotMatch(markup, /text-muted/);
    assert.match(markup, /sheet\.fields\.emptyList/);

    const invalidPool = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "ru", t: (key) => key } },
        React.createElement(VampireV20Sheet, {
          character: {
            ...character, willpowerPermanent: 0,
            willpowerTemporary: 2
          }, manifest, report, portraitVersion: "0", inert: false, portraitBusy: false,
          onPatch: () => {
          }, onUploadPortrait: () => {
          }, onClearPortrait: () => {
          }
        })));
    assert.match(invalidPool, /aria-label="sheet.fields.willpower \(sheet.fields.temporary\) 1" aria-pressed="true"/);
    assert.match(invalidPool, /aria-label="sheet.fields.willpower \(sheet.fields.temporary\) 3" aria-pressed="false" disabled=""/);
  } finally {
    await server.close();
  }
});
