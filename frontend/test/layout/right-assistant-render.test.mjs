import assert from "node:assert/strict";
import test from "node:test";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";

test("assistant renders starting Virtues and secondary path experience costs", async () => {
  const server = await createServer({
    server: { middlewareMode: true, hmr: false, watch: { ignored: ["**/*"] } },
    appType: "custom",
    logLevel: "silent"
  });
  try {
    const { RightAssistant } = await server.ssrLoadModule("/src/layout/RightAssistant.tsx");
    const { I18nContext } = await server.ssrLoadModule("/src/i18n/useI18n.ts");
    const manifest = { sections: [{ id: "attributes", groups: [{ items: ["strength"] }] }] };
    const pool = { spent: 8, allowed: 7, overage: 1 };
    const report = {
      xpQuotes: {},
      traitMax: 5,
      bloodPoolMax: 10,
      bloodPerTurn: 1,
      baselineHumanity: 5,
      baselineWillpower: 2,
      virtues: pool,
      disciplines: pool,
      backgrounds: pool,
      attributePriorities: [],
      abilityPriorities: [],
      issues: [],
      freebies: { started: false }
    };
    const character = {
      attributes: { strength: 1 },
      abilities: {},
      customAbilities: [],
      disciplines: [],
      humanity: 2,
      willpowerPermanent: 1,
      experienceTotal: 12,
      virtues: { conscience: 2, self_control: 3, courage: 4 },
      virtueKinds: { conscience: "conviction" },
      initialVirtues: { conscience: 4, self_control: 0, courage: 8 }
    };
    const markup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key, values) => values?.virtue ?? key } },
        React.createElement(RightAssistant, {
          manifest, report, character, mode: "creation", experienceText: "0",
          inert: false, pending: false, onPatch: () => {
          }
        })));
    const controls = [...markup.matchAll(/<select[^>]*aria-label="([^"]+)"[^>]*>(.*?)<\/select>/g)];
    assert.equal(controls.length, 3);
    const conviction = controls.find((match) => match[1] === "sheet.virtueNames.conviction")[2];
    assert.match(conviction, /<option value="2">2<\/option>/);
    assert.match(conviction, /<option value="4" disabled="" selected="">4<\/option>/);
    const selfControl = controls.find((match) => match[1] === "sheet.virtueNames.self_control")[2];
    assert.match(selfControl, /<option value="0" disabled="" selected="">0<\/option>/);
    const courage = controls.find((match) => match[1] === "sheet.virtueNames.courage")[2];
    assert.match(courage, /<option value="8" disabled="" selected="">8<\/option>/);

    const experienceMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        {
          value: {
            localeCode: "en", t: (key, values) => key === "assistant.xpCost"
                ? `XP ${values.cost}` : key
          }
        },
        React.createElement(RightAssistant, {
          manifest, report: {
            ...report,
            xpQuotes: { secondaryPath: [{ current: 0, cost: 7 }] }
          }, character, mode: "experience",
          experienceText: "12", inert: false, pending: false, onPatch: () => {
          }
        })));
    assert.match(experienceMarkup, /value="secondaryPath" selected=""/);
    assert.match(experienceMarkup, /value="0" selected=""/);
    assert.match(experienceMarkup, /XP 7/);
    assert.match(experienceMarkup, /assistant\.xpSecondaryPathHint/);
    const purchaseMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest, report: {
            ...report,
            xpQuotes: { attribute: [{ current: 1, cost: 4 }] }
          }, character, mode: "experience",
          experienceText: "12", inert: false, pending: false, onPatch: () => {
          }
        })));
    assert.match(purchaseMarkup, /id="xp-purchase-target"/);
    assert.match(purchaseMarkup, /<button type="button" class="btn btn-sm btn-danger w-100 mt-2">assistant\.xpPurchase<\/button>/);
    const pendingMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest, report: {
            ...report,
            xpQuotes: { secondaryPath: [{ current: 0, cost: 7 }] }
          }, character, mode: "experience",
          experienceText: "12", inert: false, pending: true, onPatch: () => {
          }
        })));
    assert.match(pendingMarkup, /assistant\.updating/);
    assert.doesNotMatch(pendingMarkup, /id="xp-kind"|assistant\.xpNextCost/);

    const freebieAndIssuesMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest,
          report: {
            ...report,
            freebies: {
              started: true,
              traitCosts: {},
              baseBudget: 15,
              flawBonus: 0,
              flawBonusRaw: 0,
              meritCost: 0,
              spentOnTraits: 18,
              totalSpent: 18,
              totalBudget: 15,
              remaining: -3
            },
            issues: [
              {
                severity: "warning",
                code: "FREEBIE_OVER",
                messageKey: "assistant.warnFreebieNegative",
                params: {}
              },
              { severity: "error", code: "TEST_ERR", messageKey: "assistant.testError", params: {} }
            ]
          },
          character,
          mode: "freebie",
          experienceText: "",
          inert: false,
          pending: false,
          onPatch: () => {
          }
        })));
    assert.match(freebieAndIssuesMarkup, /assistant-over/);
    assert.match(freebieAndIssuesMarkup, /assistant\.freebieOverBudget/);
    assert.match(freebieAndIssuesMarkup, /severity-warning[\s\S]*assistant\.severity\.warning/);
    assert.match(freebieAndIssuesMarkup, /severity-error[\s\S]*assistant\.severity\.error/);
    assert.match(freebieAndIssuesMarkup, /assistant\.freebieFinish/);
    assert.match(freebieAndIssuesMarkup, /disabled=""[^>]*>assistant\.modeExperience/);

    const beforeFreebiesMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest,
          report: { ...report, freebies: { started: false } },
          character,
          mode: "freebie",
          experienceText: "0",
          inert: false,
          pending: false,
          onPatch: () => {
          }
        })));
    assert.match(beforeFreebiesMarkup, /assistant\.freebieStartOnCreation/);
    assert.doesNotMatch(beforeFreebiesMarkup, />assistant\.freebieStart<\/button>/);
    assert.doesNotMatch(beforeFreebiesMarkup, /assistant\.freebieFinish/);

    const creationMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest,
          report: { ...report, freebies: { started: false } },
          character,
          mode: "creation",
          experienceText: "0",
          inert: false,
          pending: false,
          onPatch: () => {
          }
        })));
    assert.match(creationMarkup, />assistant\.freebieStart<\/button>/);

    const emptyXpMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(RightAssistant, {
          manifest, report, character, mode: "experience",
          experienceText: " ".repeat(3), inert: false, pending: false, onPatch: () => {
          }
        })));
    assert.match(emptyXpMarkup, /<strong>0<\/strong>/);

    const { TopHeader } = await server.ssrLoadModule("/src/layout/TopHeader.tsx");
    const headerMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        { value: { localeCode: "en", t: (key) => key } },
        React.createElement(TopHeader, {
          systemTitle: "Vampire: The Masquerade V20",
          leftOpen: false, rightOpen: false, onToggleLeft: () => {
          }, onToggleRight: () => {
          }
        })));
    assert.match(headerMarkup, /aria-hidden="true"/);
    assert.doesNotMatch(headerMarkup, /✦|☰/);

    const localizedIssuesMarkup = renderToStaticMarkup(React.createElement(I18nContext.Provider,
        {
          value: {
            localeCode: "ru",
            t: (key, values) => values?.trait ? `${key}:${values.trait}` : key
          }
        },
        React.createElement(RightAssistant, {
          manifest,
          report: {
            ...report,
            issues: [
              {
                severity: "warning",
                code: "THIN_BLOOD_DISCIPLINE_CAP",
                messageKey: "assistant.warnThinBloodDisciplineCap",
                params: { trait: "Auspex", value: 4, cap: 3 }
              },
              {
                severity: "warning",
                code: "BACKGROUND_CAP",
                messageKey: "assistant.warnBackgroundCap",
                params: { trait: "Resources", value: 6, cap: 5 }
              }
            ]
          },
          character,
          mode: "creation",
          experienceText: "0",
          inert: false,
          pending: false,
          onPatch: () => {
          }
        })));
    assert.match(localizedIssuesMarkup, /assistant\.warnThinBloodDisciplineCap:Ясновидение/);
    assert.match(localizedIssuesMarkup, /assistant\.warnBackgroundCap:Богатство/);
  } finally {
    await server.close();
  }
});
