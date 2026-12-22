# System Manifest Specification (`manifestVersion: 1`)

A versioned JSON `SystemManifest` describes each game system and maps to
`io.github.spechurkin.systems.SystemManifest`. Built-in manifests live under
`backend/src/main/resources/systems/<edition>/<id>.json` (`v20/`, `revised/`), and shared Vampire
catalogs (`vtm-choice-groups.json`, `vtm-choices.json`, `vtm-clan-disciplines.json`,
`vtm-compendium.json`, `vtm-costed-traits.json`) sit directly in
`backend/src/main/resources/systems/`.

`SystemRegistry.BUNDLED_SYSTEMS` currently loads only `v20/vtm-v20` and `revised/vtm-revised`.
`AppPaths` creates `<appData>/custom-sheets/`, but user manifests are not loaded yet.

## System status

| `id`            | Title                           | `skinId`                  | `interopProfile.vtmclSystemKey` | Status in repo                                                                                                                    |
|-----------------|---------------------------------|---------------------------|---------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| `vtm-v20`       | Vampire: The Masquerade V20     | `vtm-v20`                 | `vampire_v20`                   | Implemented (`v20/vtm-v20.json`, `VampireV20Rules`, `VampireV20Sheet`)                                                            |
| `vtm-revised`   | Vampire: The Masquerade Revised | `vtm-revised`             | `vampire_v3_revised`            | Implemented (`revised/vtm-revised.json`, `VampireV20Rules`, `humanity` freebie cost `1`, no `technology` in early specialty list) |
| `da-vampire`    | Dark Ages: Vampire              | `da-vampire`              | `vampire_da_v20`                | Planned; preset ID preserved on `vtmcl` round-trip while editing in V20                                                           |
| `hh2`           | Hunters Hunted 2                | `hh2`                     | `hunter_v20`                    | Planned; preset ID preserved on `vtmcl` round-trip while editing in V20                                                           |
| `ctd-v20`       | Changeling: The Dreaming V20    | `ctd-v20`                 | `changeling_v20`                | Planned; preset ID preserved on `vtmcl` round-trip while editing in V20                                                           |
| `mta-v20`       | Mage: The Ascension V20         | `mta-v20`                 | `mage_v20`                      | Planned; preset ID preserved on `vtmcl` round-trip while editing in V20                                                           |
| `custom:<uuid>` | User custom sheet               | `custom` (or chosen skin) | n/a                             | Planned (`custom_sheets` table exists, no loader or editor yet)                                                                   |

## Schema fields (`SystemManifest.java`)

Jackson deserializes manifests with `@JsonIgnoreProperties(ignoreUnknown = true)`.
`SystemRegistry.validateManifest()` checks that `id`, `edition`, `titleKey`, `skinId`, and at least
one section are present, and that the resource path starts with `<edition>/`.

- Top level: `manifestVersion`, `id`, `edition`, `gameLine`, `titleKey`, `skinId`,
  `rulesCalculatorId`, `interopProfile` (`vtmclSystemKey`, `preserveUnknownFields`), `limits`
  (`defaultTraitMax`, `generationScaledMax`), `dictionaries` (`Map<String, List<String>>`),
  `creationRules`, and `sections`.
- `creationRules`: `attributePriorities`, `abilityPriorities`, `baseAttributeValue`,
  `initialAbilityCap`, `earlySpecialtyAbilities`, `requiredSpecialtyAbilities`,
  `generationBackgroundAliases`, `freebiePoints`, `maxFlawBonus`, `pools`, `freebieCosts`, and
  `xpCosts` (each entry holds `formula` and optional JSON field `"new"`, mapped to `XpCost.newCost`).
- `sections[]`: `id`, `layout`, `titleKey`, `fields[]`, and `groups[]`.
- `fields[]`: `id`, `type`, `labelKey`, `dictionaryRef`, `min`, `max`, `defaultValue`,
  `bearingSupport`, `permanentMax`, `temporaryMax`, `maxFromRule`, `perTurnFromRule`, `states`, and
  `vtmclPath`.
- `groups[]`: `id`, `titleKey`, `itemType`, `min`, `max`, `supportsSpecialty`,
  `allowCustomEntries`, `allowAlternateNames`, `dictionaryRef`, and `items[]`.

Field and group `type`/`itemType` values used by the Vampire manifests (plus reserved types for
planned game lines):

- Active in Vampire manifests: `text`, `combobox`, `select_number`, `number`, `dot_trait`,
  `dynamic_dot_list`, `named_dot_track`, `dual_track`, `box_pool`, `health_track`, `costed_list`
- Reserved in the spec for later lines: `text_area`, `wheel_track` (Mage Quintessence/Paradox),
  `portrait`

Note that the current UI still renders through `VampireV20Sheet` and `VampireV20BackPage` rather
than a generic manifest-driven renderer.

## Trimmed example (`v20/vtm-v20.json`)

Full files: [vtm-v20.json](../backend/src/main/resources/systems/v20/vtm-v20.json) and
[vtm-revised.json](../backend/src/main/resources/systems/revised/vtm-revised.json).

```json
{
  "manifestVersion": 1,
  "id": "vtm-v20",
  "edition": "v20",
  "gameLine": "vampire",
  "titleKey": "systems.vtm_v20.title",
  "skinId": "vtm-v20",
  "rulesCalculatorId": "wod.v20.vampire",
  "interopProfile": {
    "vtmclSystemKey": "vampire_v20",
    "preserveUnknownFields": true
  },
  "limits": {
    "defaultTraitMax": 5,
    "generationScaledMax": true
  },
  "dictionaries": {
    "archetypes": [
      "architect",
      "..."
    ],
    "vtm_v20_clans": [
      "assamite",
      "..."
    ],
    "vtm_v20_disciplines": [
      "animalism",
      "..."
    ],
    "vtm_v20_backgrounds": [
      "allies",
      "..."
    ]
  },
  "creationRules": {
    "attributePriorities": [
      7,
      5,
      3
    ],
    "abilityPriorities": [
      13,
      9,
      5
    ],
    "baseAttributeValue": 1,
    "initialAbilityCap": 3,
    "earlySpecialtyAbilities": [
      "expression",
      "crafts",
      "performance",
      "academics",
      "law",
      "science",
      "technology"
    ],
    "requiredSpecialtyAbilities": [
      "crafts",
      "performance"
    ],
    "generationBackgroundAliases": [
      "Generation",
      "Поколение"
    ],
    "freebiePoints": 15,
    "maxFlawBonus": 7,
    "pools": {
      "disciplines": 3,
      "backgrounds": 5,
      "virtues": 7
    },
    "freebieCosts": {
      "attribute": 5,
      "ability": 2,
      "discipline": 7,
      "background": 1,
      "virtue": 2,
      "humanity": 2,
      "willpower": 1
    },
    "xpCosts": {
      "attribute": {
        "formula": "current * 4"
      },
      "ability": {
        "new": 3,
        "formula": "current * 2"
      },
      "clanDiscipline": {
        "new": 10,
        "formula": "current * 5"
      },
      "otherDiscipline": {
        "new": 10,
        "formula": "current * 7"
      },
      "caitiffDiscipline": {
        "new": 10,
        "formula": "current * 6"
      },
      "secondaryPath": {
        "new": 7,
        "formula": "current * 4"
      },
      "virtue": {
        "formula": "current * 2"
      },
      "humanity": {
        "formula": "current * 2"
      },
      "willpower": {
        "formula": "current * 1"
      }
    }
  },
  "sections": [
    {
      "id": "header_meta",
      "layout": "grid-3",
      "titleKey": "sheet.sections.meta",
      "fields": [
        {
          "id": "name",
          "type": "text",
          "labelKey": "sheet.fields.name",
          "vtmclPath": "name"
        }
      ]
    }
  ]
}
```

## Differences between `vtm-v20` and `vtm-revised`

From the checked-in manifests:

- `edition`: `v20` vs `revised`
- `interopProfile.vtmclSystemKey`: `vampire_v20` vs `vampire_v3_revised`
- `freebieCosts.humanity`: `2` in V20 vs `1` in Revised
- `earlySpecialtyAbilities`: Revised omits `technology`

## Adding a bundled system

1. Add `backend/src/main/resources/systems/<edition>/<id>.json` with `id`, `edition`, `gameLine`,
   `titleKey`, `skinId`, `interopProfile`, and at least one section.
2. Add `"<edition>/<id>"` to `BUNDLED_SYSTEMS` in `SystemRegistry.java`. `LeftDrawer` groups
   systems by `edition` automatically (users pick the edition first, then the system; search turns
   on when an edition has more than five systems, and a single edition skips straight to the list).
3. Add `systems.<id>.title`, `app.drawer.gameLines.<gameLine>`, `app.drawer.editions.<edition>`,
   and any new trait labels to both `en.json` and `ru.json`.
4. Confirm `<skinId>` exists in `frontend/src/styles/skins/_palettes.scss` so the frame and swatch
   resolve automatically. Add a layout SCSS file only if the sheet structure differs from Vampire.
5. For non-Vampire math, add a calculator under
   `io.github.spechurkin.systems.calculators` and dispatch to it by `rulesCalculatorId` inside
   `CharacterWorkspace` / rule evaluation.
