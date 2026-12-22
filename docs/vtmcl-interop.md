# vtmcl JSON interoperability

The reference format is
[spechurkin/vtmcl at 7e6ae29](https://github.com/spechurkin/vtmcl/tree/7e6ae298fea59a242c6b96a2bb41eb72dc254204).
Its
[serializer](https://github.com/spechurkin/vtmcl/blob/7e6ae298fea59a242c6b96a2bb41eb72dc254204/src/charSheets/root/infrastructure/dbLoader/utils.ts)
writes version `0.7.0`. All six presets share one schema, including fields belonging to inactive
game lines.

## Export contract

`ExportCharacterJson(characterId, embedPortrait)` returns a UTF-8 JSON string and a filename shaped
as `<type>_<edition or subsystem>_<name>.json`, for example `vampire_v20_Лис.json`. The prefix comes
from the sheet preset, including on re-export. At build time, Gradle substitutes `appVersion` from
[gradle.properties](../gradle.properties) into the template. Every export writes that desktop
version into `Version`, even if the sheet came from another version. Output uses two-space
indentation and LF line endings.

The writer orders the root keys as `Version`, `Charsheet`, `Settings` and pushes image fields to
the end of their objects without altering paths or array positions. `Charsheet.characterImage`
holds the portrait Data URI or an empty string when missing or excluded.
`Settings.charsheetBackImage_v2` holds the sheet background independently. Imported Base64
portraits go through `MediaStore`, and the workspace stores a `MediaRef`.

| Desktop system | `Charsheet.preset`   |
|----------------|----------------------|
| `vtm-v20`      | `vampire_v20`        |
| `da-vampire`   | `vampire_da_v20`     |
| `vtm-revised`  | `vampire_v3_revised` |
| `hh2`          | `hunter_v20`         |
| `ctd-v20`      | `changeling_v20`     |
| `mta-v20`      | `mage_v20`           |

Only `vtm-v20` and `vtm-revised` have desktop manifests today. Importing one of the other four
presets preserves its original identifier and inactive sections on re-export while editing through
the V20 sheet and rules.

## Field mapping

- `profile` holds identity fields. `profile.generation` and `state.experience` are strings.
  Imported text and manual `state.bloodPerTurn` values survive unrelated edits.
- `abilities.animalken` maps to `animal_ken`. Six `abilitiesExtension` slots hold two talents,
  two skills, and two knowledges; sparse slots keep their positions.
  `abilitiesExtension._wodV20SlotSpecialties` stores their specialties by slot ID. Custom
  abilities use `_wodV20AbilityGroup` to retain their creation priority category (earlier flat
  desktop files may store the same value under `abilityGroup`).
- `disciplines` and `backgrounds` store name/value objects. `merits` and `flaws` store strings.
  Unchanged imported labels keep their original spelling, while new costs use `(Npt)`. Per-entry
  descriptions sit in `_wodV20MeritDetails` and `_wodV20FlawDetails`. Another editor that ignores
  these extensions may reorder identical entries, making their descriptions ambiguous.
  `_wodV20ClanDiscipline` (boolean) records a manual clan-discipline override; when absent, clan
  rules decide.
- `state` holds `willpowerRating`, `willpowerPool`, `humanity`, `pathName`, `bearingName`, and
  `bloodpool`. Seven named `health` levels encode none, bashing, lethal, and aggravated as `0`,
  `1`, `2`, and `3`. `health._wodV20ExtraBruised` stores damage for the extra level from Huge Size.
- `Charsheet._wodV20VirtueKinds` tracks whether the first two Virtues use Conviction or Instinct.
  Their ratings stay in the standard `virtues` fields, so editors ignoring the extension keep the
  numbers and show the default Virtue names.
- `Charsheet._wodV20InitialVirtues` holds the optional starting Virtue allocation used to derive
  Humanity/Path and Willpower before freebie purchases.
- `Charsheet._wodV20Details` stores extended back-page metadata (`dateOfBirth`, `dateOfDeath`,
  `race`, `hair`, `eyes`, `heightWeight`, `build`, `nationality`).
- Root `_wodV20Mode` remembers the assistant's creation, freebie, or experience mode.

`InteropCodec` also reads the earlier flat desktop format. It preserves third-party fields and
nonempty desktop specialty maps on export. Recognized flat Virtue settings move to the matching
sheet extensions, while unrecognized fields stay at the root. Flat `portrait` references resolve
against the local media library only when both asset ID and SHA-256 match; unresolved references
survive exports without an embedded portrait, and embedding fails until you restore or replace the
image.

Known profile and state fields must pass type and range checks. Malformed files throw explicit
codes (`JSON_EMPTY`, `JSON_INVALID`, `JSON_ROOT_INVALID`, `JSON_SHEET_INVALID`,
`JSON_PORTRAIT_INVALID`) instead of silently substituting defaults. Upstream `vtmcl` 0.7.0 strictly
checks that `Version` equals `0.7.0` and rejects desktop versions and `_wodV20*` extensions.

## Reference data and checks

Gradle builds from the checked-in [template](../backend/src/main/resources/interop/vtmcl.json),
generated via `charSheetToJson(initialCharSheet)` and formatted for diffs. It carries the upstream
default WebP background under the
[Apache 2.0 license](../backend/src/main/resources/interop/vtmcl-LICENSE.txt). The
[filled fixture](../backend/src/test/resources/fixtures/vtmcl/vtm-v20.json) uses the same
serializer with sample data and a solid background. `InteropCodecTest` varies the preset and checks
JSON round-trips across a SQLite save, reload, and rename.

If you validate against upstream `validateCharSheetInJson`, run it on a test copy with `_wodV20*`
extensions stripped and `Version` set to `0.7.0`, and check the real exported `Version` separately
against `appVersion`.
