# System Manifest Specification (`manifestVersion: 1`)

Every built-in game system and every user-created custom sheet is defined by a versioned JSON `SystemManifest`. Built-in manifests live under `backend/src/main/resources/systems/`; user manifests live under `<appData>/custom-sheets/`.

## Stage 1 Systems

| `id` | Title | `skinId` | `rulesCalculatorId` | Notable Extensions |
|---|---|---|---|---|
| `vtm-v20` | Vampire: The Masquerade V20 | `vtm-v20` | `wod.v20.vampire` | Generation-scaled max & Blood Pool, Clan, Virtues, Humanity/Path |
| `da-vampire` | Dark Ages: Vampire | `da-vampire` | TBD (vampire family) | Medieval abilities (*Archery*, *Ride*, *Seneschal*, *Theology*), Roads |
| `vtm-revised` | Vampire: The Masquerade Revised | `vtm-revised` | TBD (vampire family) | Revised ability set, limits, and sheet styling |
| `hh2` | Hunters Hunted 2 | `hh2` | TBD (mortal/hunter) | *Numina*, dossier-style skin |
| `ctd-v20` | Changeling: The Dreaming V20 | `ctd-v20` | TBD (changeling) | `kith`, `seeming`, `court`, `house`, `legacies`, `arts`, `realms`, `glamour`, `banality`, `nightmare` |
| `mta-v20` | Mage: The Ascension V20 | `mta-v20` | TBD (mage) | `spheres` with `affinitySphere`, `arete` (`1..10`), `quintessence_paradox` (`wheel_track`, 20 cells) |
| `custom:<uuid>` | User custom sheet | `custom` (or chosen skin) | `wod.generic` | Editable/importable via left drawer |

## Supported Widget Types

- `text`, `text_area`, `number`, `select_number`, `combobox`
- `dot_trait` (clickable dots with optional specialty & alternate names)
- `dynamic_dot_list` (Disciplines, Backgrounds, Arts, Numina, etc.)
- `named_dot_track` (Humanity / Road / Path with optional bearing support)
- `dual_track` (permanent + temporary track, e.g., Willpower, Glamour, Banality)
- `box_pool` (Blood Pool, Nightmare, rule-driven max/per-turn)
- `wheel_track` (20-cell shared Quintessence / Paradox wheel)
- `health_track` (states: `none`, `bashing`, `lethal`, `aggravated`)
- `costed_list` (Merits & Flaws)
- `portrait` (backed by `MediaRef.assetId`)

## Reference Example (`vtm-v20.json`)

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
    "vtmclSystemKey": "vtm_v20",
    "preserveUnknownFields": true
  },
  "limits": {
    "defaultTraitMax": 5,
    "generationScaledMax": true
  },
  "creationRules": {
    "attributePriorities": [7, 5, 3],
    "abilityPriorities": [13, 9, 5],
    "baseAttributeValue": 1,
    "initialAbilityCap": 3,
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
      "humanity": 1,
      "willpower": 1
    },
    "xpCosts": {
      "attribute": { "formula": "current * 4" },
      "ability": { "new": 3, "formula": "current * 2" },
      "clanDiscipline": { "new": 10, "formula": "current * 5" },
      "otherDiscipline": { "new": 10, "formula": "current * 7" },
      "virtue": { "formula": "current * 2" },
      "humanity": { "formula": "current * 2" },
      "willpower": { "formula": "current * 1" }
    }
  },
  "sections": [
    {
      "id": "header_meta",
      "layout": "grid-3",
      "titleKey": "sheet.sections.meta",
      "fields": [
        { "id": "name", "type": "text", "labelKey": "sheet.fields.name", "vtmclPath": "name" },
        { "id": "player", "type": "text", "labelKey": "sheet.fields.player", "vtmclPath": "player" },
        { "id": "chronicle", "type": "text", "labelKey": "sheet.fields.chronicle", "vtmclPath": "chronicle" },
        { "id": "nature", "type": "combobox", "labelKey": "sheet.fields.nature", "dictionaryRef": "archetypes", "vtmclPath": "nature" },
        { "id": "demeanor", "type": "combobox", "labelKey": "sheet.fields.demeanor", "dictionaryRef": "archetypes", "vtmclPath": "demeanor" },
        { "id": "concept", "type": "text", "labelKey": "sheet.fields.concept", "vtmclPath": "concept" },
        { "id": "clan", "type": "combobox", "labelKey": "sheet.fields.clan", "dictionaryRef": "vtm_v20_clans", "vtmclPath": "clan" },
        { "id": "generation", "type": "select_number", "labelKey": "sheet.fields.generation", "min": 4, "max": 15, "default": 13, "vtmclPath": "generation" },
        { "id": "sire", "type": "text", "labelKey": "sheet.fields.sire", "vtmclPath": "sire" }
      ]
    },
    {
      "id": "attributes",
      "layout": "columns-3",
      "titleKey": "sheet.sections.attributes",
      "groups": [
        {
          "id": "physical",
          "titleKey": "sheet.groups.physical",
          "itemType": "dot_trait",
          "min": 1,
          "max": 5,
          "supportsSpecialty": true,
          "items": ["strength", "dexterity", "stamina"]
        },
        {
          "id": "social",
          "titleKey": "sheet.groups.social",
          "itemType": "dot_trait",
          "min": 1,
          "max": 5,
          "supportsSpecialty": true,
          "items": ["charisma", "manipulation", "appearance"]
        },
        {
          "id": "mental",
          "titleKey": "sheet.groups.mental",
          "itemType": "dot_trait",
          "min": 1,
          "max": 5,
          "supportsSpecialty": true,
          "items": ["perception", "intelligence", "wits"]
        }
      ]
    },
    {
      "id": "abilities",
      "layout": "columns-3",
      "titleKey": "sheet.sections.abilities",
      "groups": [
        {
          "id": "talents",
          "titleKey": "sheet.groups.talents",
          "itemType": "dot_trait",
          "min": 0,
          "max": 5,
          "supportsSpecialty": true,
          "allowCustomEntries": true,
          "items": ["alertness", "athletics", "awareness", "brawl", "empathy", "expression", "intimidation", "leadership", "streetwise", "subterfuge"]
        },
        {
          "id": "skills",
          "titleKey": "sheet.groups.skills",
          "itemType": "dot_trait",
          "min": 0,
          "max": 5,
          "supportsSpecialty": true,
          "allowCustomEntries": true,
          "items": ["animal_ken", "crafts", "drive", "etiquette", "firearms", "larceny", "melee", "performance", "stealth", "survival"]
        },
        {
          "id": "knowledges",
          "titleKey": "sheet.groups.knowledges",
          "itemType": "dot_trait",
          "min": 0,
          "max": 5,
          "supportsSpecialty": true,
          "allowCustomEntries": true,
          "items": ["academics", "computer", "finance", "investigation", "law", "medicine", "occult", "politics", "science", "technology"]
        }
      ]
    },
    {
      "id": "advantages",
      "layout": "columns-3",
      "titleKey": "sheet.sections.advantages",
      "groups": [
        { "id": "disciplines", "titleKey": "sheet.groups.disciplines", "itemType": "dynamic_dot_list", "min": 0, "max": 5, "dictionaryRef": "vtm_v20_disciplines" },
        { "id": "backgrounds", "titleKey": "sheet.groups.backgrounds", "itemType": "dynamic_dot_list", "min": 0, "max": 5, "dictionaryRef": "vtm_v20_backgrounds" },
        { "id": "virtues", "titleKey": "sheet.groups.virtues", "itemType": "dot_trait", "min": 1, "max": 5, "items": ["conscience", "self_control", "courage"], "allowAlternateNames": true }
      ]
    },
    {
      "id": "status_tracks",
      "layout": "columns-3",
      "titleKey": "sheet.sections.status",
      "fields": [
        { "id": "merits_flaws", "type": "costed_list", "labelKey": "sheet.fields.merits_flaws" },
        { "id": "humanity_path", "type": "named_dot_track", "labelKey": "sheet.fields.humanity", "max": 10, "bearingSupport": true },
        { "id": "willpower", "type": "dual_track", "labelKey": "sheet.fields.willpower", "permanentMax": 10, "temporaryMax": 10 },
        { "id": "blood_pool", "type": "box_pool", "labelKey": "sheet.fields.blood_pool", "maxFromRule": "bloodPoolByGeneration", "perTurnFromRule": "bloodPerTurnByGeneration" },
        { "id": "health", "type": "health_track", "labelKey": "sheet.fields.health", "states": ["none", "bashing", "lethal", "aggravated"] },
        { "id": "experience", "type": "number", "labelKey": "sheet.fields.experience", "min": 0 }
      ]
    }
  ]
}
```

## Adding a New System (Stage 2)

1. Add `backend/src/main/resources/systems/<id>.json` following `manifestVersion: 1`.
2. Add translation keys under `systems.<id>.title` (and any new field/group keys) in `en.json` and `ru.json`.
3. Add `frontend/src/styles/skins/_<skinId>.scss` and import it inside `@layer sheet-skins` in `main.scss`.
4. If the line has unique point or resource rules, add a compact `RulesCalculator` under `io.github.spechurkin.systems.calculators` and register it by `rulesCalculatorId`; otherwise reuse `wod.generic`.
5. No changes to `SheetRenderer`, `StorageEngine`, or `KremaBridge` are required.
