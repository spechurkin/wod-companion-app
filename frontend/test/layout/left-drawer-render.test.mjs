import assert from "node:assert/strict";
import test from "node:test";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";

test("left drawer displays edition tags and picker trigger only when multiple systems exist", async () => {
  const server = await createServer({
    server: { middlewareMode: true, hmr: false, watch: { ignored: ["**/*"] } },
    appType: "custom",
    logLevel: "silent"
  });
  try {
    const { LeftDrawer } = await server.ssrLoadModule("/src/layout/LeftDrawer.tsx");
    const { I18nContext } = await server.ssrLoadModule("/src/i18n/useI18n.ts");
    const messages = {
      "systems.vtm_v20.title": "Vampire: The Masquerade V20",
      "systems.vtm_revised.title": "Vampire: The Masquerade Revised",
      "app.drawer.editions.v20": "V20",
      "app.drawer.editions.revised": "Revised"
    };
    const t = (key) => messages[key] ?? key;
    const baseProps = {
      inert: false,
      activeCharacterId: "c1",
      canUndo: false,
      canRedo: false,
      settings: { theme: "light", localeCode: "en" },
      locales: [{ code: "en", nativeName: "English", englishName: "English", direction: "ltr" }],
      summaries: [
        {
          id: "c1", systemId: "vtm-v20", name: "Alice", player: "", chronicle: "", portraitId: null, revision: 1,
          updatedAt: ""
        },
        {
          id: "c2", systemId: "vtm-revised", name: "Viktor", player: "", chronicle: "", portraitId: null, revision: 1,
          updatedAt: ""
        }
      ],
      onSelectCharacter: () => {
      },
      onCreateCharacter: () => {
      },
      onDeleteCharacter: () => {
      },
      onUndo: () => {
      },
      onRedo: () => {
      },
      onImportJson: async () => {
      },
      onExportJson: async () => {
      },
      onPrint: () => {
      },
      onChangeTheme: () => {
      },
      onChangeLocale: () => {
      }
    };

    const multiMarkup = renderToStaticMarkup(React.createElement(
        I18nContext.Provider,
        { value: { localeCode: "en", t } },
        React.createElement(LeftDrawer, {
          ...baseProps,
          systems: [
            {
              id: "vtm-v20", titleKey: "systems.vtm_v20.title", skinId: "vtm-v20", edition: "v20", gameLine: "vampire"
            },
            {
              id: "vtm-revised", titleKey: "systems.vtm_revised.title", skinId: "vtm-revised", edition: "revised",
              gameLine: "vampire"
            }
          ]
        })
    ));
    assert.match(multiMarkup, /aria-expanded="false"/);
    assert.match(multiMarkup, /data-sheet-skin="vtm-v20"/);
    assert.match(multiMarkup, /data-sheet-skin="vtm-revised"/);
    assert.match(multiMarkup, /title="Alice — Vampire: The Masquerade V20"/);
    assert.match(multiMarkup, /title="Viktor — Vampire: The Masquerade Revised"/);

    const singleMarkup = renderToStaticMarkup(React.createElement(
        I18nContext.Provider,
        { value: { localeCode: "en", t } },
        React.createElement(LeftDrawer, {
          ...baseProps,
          summaries: [baseProps.summaries[0]],
          systems: [
            { id: "vtm-v20", titleKey: "systems.vtm_v20.title", skinId: "vtm-v20", edition: "v20", gameLine: "vampire" }
          ]
        })
    ));
    assert.doesNotMatch(singleMarkup, /aria-expanded=/);
    assert.doesNotMatch(singleMarkup, /char-list-meta/);
  } finally {
    await server.close();
  }
});

test("assistant renders system-specific freebie rate from manifest", async () => {
  const server = await createServer({
    server: { middlewareMode: true, hmr: false, watch: { ignored: ["**/*"] } },
    appType: "custom",
    logLevel: "silent"
  });
  try {
    const { RightAssistant } = await server.ssrLoadModule("/src/layout/RightAssistant.tsx");
    const { I18nContext } = await server.ssrLoadModule("/src/i18n/useI18n.ts");
    const messages = {
      "assistant.freebieTraitNames.humanity": "Humanity / Path",
      "assistant.freebieTraitRate": "{name} ({cost} per dot)"
    };
    const t = (key, values) => (messages[key] ?? key)
        .replace("{name}", values?.name ?? "")
        .replace("{cost}", String(values?.cost ?? ""));
    const pool = { spent: 0, allowed: 0, overage: 0 };
    const report = {
      xpQuotes: {},
      traitMax: 5,
      bloodPoolMax: 10,
      bloodPerTurn: 1,
      baselineHumanity: 2,
      baselineWillpower: 1,
      virtues: pool,
      disciplines: pool,
      backgrounds: pool,
      attributePriorities: [],
      abilityPriorities: [],
      issues: [],
      freebies: {
        started: true,
        traitCosts: { humanity: 2 },
        baseBudget: 15,
        flawBonus: 0,
        flawBonusRaw: 0,
        meritCost: 0,
        spentOnTraits: 2,
        totalSpent: 2,
        totalBudget: 15,
        remaining: 13
      }
    };
    const character = {
      attributes: {},
      abilities: {},
      customAbilities: [],
      disciplines: [],
      humanity: 4,
      willpowerPermanent: 1,
      experienceTotal: 0,
      virtues: { conscience: 1, self_control: 1, courage: 1 }
    };
    const markup = renderToStaticMarkup(React.createElement(
        I18nContext.Provider,
        { value: { localeCode: "en", t } },
        React.createElement(RightAssistant, {
          manifest: { sections: [], creationRules: { freebieCosts: { humanity: 1 } } },
          report,
          character,
          mode: "freebie",
          experienceText: "0",
          inert: false,
          pending: false,
          onPatch: () => {
          }
        })
    ));
    assert.match(markup, /Humanity \/ Path \(1 per dot\)/);
  } finally {
    await server.close();
  }
});
