# vtmcl Interoperability Contract

> [!WARNING]
> **Upstream source verification pending.** The project brief references `https://github.com/spechurkin/vtmcl`, which was not found in public search. The open-source *Vampire: The Masquerade* character sheet `vtmcl` is publicly hosted at `https://github.com/NtsDK/vtmcl`. Confirm the exact reference repository before finalizing field mappings and test fixtures.

## Status

Specification scaffold only. Exact field paths, system identifiers, and real JSON fixtures have **not** been extracted yet.

## Round-Trip Guarantees (`io.github.spechurkin.interop.InteropCodec`)

1. **Lossless import:** JSON exported by `vtmcl` (and compatible tools) must deserialize cleanly across all 6 Stage 1 systems without failing on unknown or third-party fields.
2. **Unknown field preservation:** Any unrecognized keys at root or nested object levels are stored in `extraFields` inside `payload_json` and re-emitted unchanged on export.
3. **Compatible export:** JSON produced by `wod-v20-desktop` must open back in the target `vtmcl` version with mapped system identifiers and trait paths intact.
4. **Legacy key normalization:** Key aliases and legacy formatting differences are normalized inside `InteropCodec` so domain modules consume canonical manifest IDs.
5. **Portrait handling:**
   - **Import:** If a `vtmcl` JSON embeds a portrait as a Base64 Data URI, `InteropCodec` delegates to `MediaStore` to store the decoded bytes under `<appData>/media/blobs/<sha256>.<ext>` and records only a `MediaRef` in the character document.
   - **Export:** `ExportCharacterJson(characterId, embedPortrait)` supports embedding the portrait as a Data URI (defaulting to `vtmcl`-compatible behavior) or omitting heavy Base64 payloads when requested.

## Stage 1 System Mapping Matrix (to be filled from reference)

| Internal `systemId` | Game Line | `interopProfile.vtmclSystemKey` | Fixture File | Status |
|---|---|---|---|---|
| `vtm-v20` | Vampire: The Masquerade V20 | `vtm_v20` (confirm) | `backend/src/test/resources/fixtures/vtmcl/vtm-v20.json` | Pending |
| `da-vampire` | Dark Ages: Vampire | TBD | `backend/src/test/resources/fixtures/vtmcl/da-vampire.json` | Pending |
| `vtm-revised` | Vampire: The Masquerade Revised | TBD | `backend/src/test/resources/fixtures/vtmcl/vtm-revised.json` | Pending |
| `hh2` | Hunters Hunted 2 | TBD | `backend/src/test/resources/fixtures/vtmcl/hh2.json` | Pending |
| `ctd-v20` | Changeling: The Dreaming V20 | TBD | `backend/src/test/resources/fixtures/vtmcl/ctd-v20.json` | Pending |
| `mta-v20` | Mage: The Ascension V20 | TBD | `backend/src/test/resources/fixtures/vtmcl/mta-v20.json` | Pending |

## Capture Checklist (Next Step When Implementing Stage 1)

1. Confirm target repository URL (`spechurkin/vtmcl` if private/moved, or `NtsDK/vtmcl`).
2. Extract real export JSON samples for all 6 systems into `backend/src/test/resources/fixtures/vtmcl/`.
3. Document exact JSON schema, system discriminator key, portrait encoding, specialties, merits/flaws, custom abilities, and health/pool formats.
4. Capture creation assistant rules and freebie/XP formulas per system for `io.github.spechurkin.systems.calculators`.
5. Add JUnit 5 round-trip tests verifying:
   - import -> export matches original fixture semantics,
   - unknown keys in `extraFields` survive round-trip,
   - Base64 Data URI portraits extract cleanly into `MediaStore` and re-embed when `embedPortrait=true`.
