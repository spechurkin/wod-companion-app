# Architecture

All domain rules, point math, validation, SQLite storage, portrait handling, and locale loading
live in Java 25 under `backend/`. The React 19 frontend under `frontend/` handles rendering,
optimistic updates, and retry/conflict prompts.

## Module boundaries

Each backend package owns one piece of volatile detail so changes stay local:

- `io.github.spechurkin.app` wires startup (`Main`), OS data directories (`AppPaths`), the
  loopback HTTP/SSE transport (`LocalHttpServer`), and Windows close deferral (`WindowsCloseGuard`).
- `io.github.spechurkin.bridge` holds `KremaBridge`, the single command dispatcher and event hub
  between the UI and Java modules.
- `io.github.spechurkin.workspace` holds `CharacterWorkspace`, `CharacterDocument`,
  `CharacterDetails`, `TraitPatch`, `FreebieBaseline`, conflict merging, and the 50-step
  in-memory undo/redo stack per editor session.
- `io.github.spechurkin.systems` loads bundled manifests (`SystemRegistry`, `SystemManifest`) and
  runs rule calculators (`VampireV20Rules`, `ClanDisciplines`).
- `io.github.spechurkin.interop` owns `vtmcl` JSON and legacy flat-format conversion (`InteropCodec`,
  `CostedTraitCatalog`).
- `io.github.spechurkin.storage` holds all SQL, WAL setup, and migrations (`StorageEngine`).
- `io.github.spechurkin.media` owns content-addressed portrait files (`MediaStore`, `MediaRef`).
- `io.github.spechurkin.i18n` discovers, merges, formats, and hot-reloads JSON locales (`LocaleManager`).

Missing translations fall back to `en` and then the raw key. Missing or corrupted portraits return
an inline SVG placeholder. Unknown fields in imported `vtmcl` JSON stay intact for re-export.

## Current runtime vs planned seams

Today `Main` opens a Krema 0.3.2 WebView with `.noBuiltinApis().noBuiltinPlugins()` and loads the
frontend from `LocalHttpServer`, bound strictly to `127.0.0.1`. On Windows, `WindowsCloseGuard`
subclasses `WM_CLOSE` via Java FFM so the window waits for pending saves before closing. Native
Krema `@KremaCommand` IPC is not wired yet.

```mermaid
flowchart TB
  subgraph UI["Frontend (React 19 + TypeScript + Bootstrap 5 / SCSS)"]
    Shell["AppShell (3px themed frame)"]
    Header["TopHeader (3 items)"]
    Left["LeftDrawer"]
    Sheet["VampireV20Sheet / BackPage"]
    Right["RightAssistant"]
    I18n["I18nProvider (intl-messageformat)"]
    Client["api/client.ts (HTTP POST + SSE)"]
    Shell --> Header
    Shell --> Left
    Shell --> Sheet
    Shell --> Right
    Left & Sheet & Right --> I18n
    Left & Sheet & Right --> Client
  end

  subgraph Transport["Current transport (127.0.0.1)"]
    HTTP["LocalHttpServer\nPOST /api/command | GET /api/events | GET /media/*"]
  end

  subgraph Backend["Backend (Java 25)"]
    Bridge["KremaBridge.dispatch()"]
    WS["CharacterWorkspace"]
    Sys["SystemRegistry + VampireV20Rules"]
    Codec["InteropCodec"]
    Loc["LocaleManager"]
    Media["MediaStore"]
    DBEng["StorageEngine"]
    Bridge --> WS
    Bridge --> Sys
    Bridge --> Codec
    Bridge --> Loc
    Bridge --> Media
    WS --> Sys
    WS --> DBEng
    Codec --> Sys
    Codec --> Media
    Media --> DBEng
  end

  subgraph Disk["Local data (appData)"]
    SQLite[("wod.sqlite (WAL)")]
    Blobs[("media/blobs/{sha256}.{ext}")]
    LocFiles[("locales/*.json")]
    CustomDir[("custom-sheets/ (created, not loaded yet)")]
  end

  Client <--> HTTP
  Sheet -. " portrait by assetId " .-> HTTP
  HTTP --> Bridge
  HTTP --> Media
  DBEng <--> SQLite
  Media <--> Blobs
  Loc <--> LocFiles
```

Stage 3 (cloud sync via Turso/libSQL Embedded Replicas or REST, plus fetching `remoteUrl`
portraits through the local cache) is deferred. No network sync code exists in the repo.

## Edit and autosave flow

```mermaid
sequenceDiagram
  actor User
  participant UI as React UI
  participant HTTP as LocalHttpServer
  participant Bridge as KremaBridge
  participant WS as CharacterWorkspace
  participant Rules as VampireV20Rules
  participant DB as StorageEngine
  User ->> UI: Change trait, pool, or text field
  UI ->> HTTP: POST /api/command (ApplyCharacterPatch)
  HTTP ->> Bridge: dispatch("ApplyCharacterPatch", payload)
  Bridge ->> WS: applyPatches(id, patches, editorSessionId)
  WS ->> Rules: evaluate(character, manifest)
  Rules -->> WS: AssistantReport (pools, freebies, XP, issues)
  WS ->> DB: updateCharacterIfCurrent(...)
  DB -->> WS: updated revision
  WS -->> Bridge: CharacterState
  Bridge -->> HTTP: SSE CharacterUpdated + JSON response
  HTTP -->> UI: Reconcile optimistic state
```

The frontend tracks `pendingEdits` and applies them optimistically while saves run in sequence on
`patchQueue`. On `TRAIT_CONFLICT`, the user chooses whether to overwrite with local edits or accept
the saved version. `UndoCharacterEdit` and `RedoCharacterEdit` operate on a per-session in-memory
history capped at 50 entries in `CharacterWorkspace`.

## App data paths

`AppPaths.defaultPaths()` picks a per-OS folder named `wod-companion-app` unless `-Dwod.appDataDir`
overrides it:

- Windows: `%LOCALAPPDATA%\wod-companion-app` (fallback `~/AppData/Local`)
- macOS: `~/Library/Application Support/wod-companion-app`
- Linux: `$XDG_DATA_HOME/wod-companion-app` (fallback `~/.local/share`)

Inside that directory, `ensureDirectories()` creates `media/blobs/`, `locales/`, and
`custom-sheets/`, and `StorageEngine` opens `wod.sqlite`.

## Media lifecycle (`MediaStore` / `MediaRef`)

Characters store a structured reference rather than a filesystem path:

```java
public record MediaRef(
    String assetId,
    String sha256,
    String mimeType,
    String remoteUrl // null in Stage 1-2; reserved for Stage 3
) {

}
```

`MediaStore` accepts `image/png`, `image/jpeg` (`image/jpg` normalizes to `image/jpeg`),
`image/webp`, `image/gif`, and `image/svg+xml` up to 10 MiB. It deduplicates blobs by SHA-256 under
`media/blobs/<sha256>.<ext>`, writes atomically via a temp file (retrying briefly on Windows
`AccessDeniedException`), and re-checks the hash on every read. Missing files, path escapes, or
hash mismatches return the built-in SVG placeholder. `LocalHttpServer` answers `/media/<assetId>`
with `Cache-Control: no-store`, returns 404 for unknown IDs (except `placeholder`), and attaches a
sandboxed `Content-Security-Policy` header to SVG responses.

## Persistence (`StorageEngine`)

`StorageEngine` enables `PRAGMA journal_mode=WAL;`, `PRAGMA foreign_keys=ON;`, and
`PRAGMA busy_timeout=5000;`, creates `schema_migrations`, and applies
[V1__init.sql](../backend/src/main/resources/db/migrations/V1__init.sql) once inside a
`BEGIN IMMEDIATE` transaction. All operations open short-lived connections guarded by a local
`writeLock` for writes, using parameterized `PreparedStatement` queries.

```sql
CREATE TABLE IF NOT EXISTS characters
(
  id             TEXT PRIMARY KEY,
  system_id      TEXT    NOT NULL,
  name           TEXT    NOT NULL DEFAULT '',
  player         TEXT    NOT NULL DEFAULT '',
  chronicle      TEXT    NOT NULL DEFAULT '',
  portrait_id    TEXT,
  payload_json   TEXT    NOT NULL,
  schema_version INTEGER NOT NULL DEFAULT 1,
  revision       INTEGER NOT NULL DEFAULT 1,
  created_at     TEXT    NOT NULL,
  updated_at     TEXT    NOT NULL,
  deleted_at     TEXT,
  sync_state     TEXT    NOT NULL DEFAULT 'LOCAL',
  FOREIGN KEY (portrait_id) REFERENCES media_assets (id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_characters_active
  ON characters (deleted_at, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_characters_system
  ON characters (system_id) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS custom_sheets
(
  id            TEXT PRIMARY KEY,
  title         TEXT    NOT NULL,
  base_skin_id  TEXT    NOT NULL DEFAULT 'custom',
  manifest_json TEXT    NOT NULL,
  revision      INTEGER NOT NULL DEFAULT 1,
  created_at    TEXT    NOT NULL,
  updated_at    TEXT    NOT NULL,
  deleted_at    TEXT,
  sync_state    TEXT    NOT NULL DEFAULT 'LOCAL'
);

CREATE TABLE IF NOT EXISTS media_assets
(
  id             TEXT PRIMARY KEY,
  sha256         TEXT    NOT NULL,
  mime_type      TEXT    NOT NULL,
  byte_size      INTEGER NOT NULL,
  local_rel_path TEXT,
  remote_url     TEXT,
  cache_state    TEXT    NOT NULL DEFAULT 'LOCAL',
  created_at     TEXT    NOT NULL,
  updated_at     TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_media_sha256 ON media_assets (sha256);

CREATE TABLE IF NOT EXISTS app_settings
(
  key        TEXT PRIMARY KEY,
  value_json TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
```

`characters` uses soft deletes (`deleted_at`), monotonic `revision`, and `sync_state` (`LOCAL` /
`DIRTY`) so a later Stage 3 adapter can swap or wrap `StorageEngine` without rewriting domain code.
`custom_sheets` exists in the schema, though `StorageEngine` has no read/write methods for it yet.

## Localization (`LocaleManager`)

- Bundled locales: `en` (canonical fallback) and `ru`, loaded from
  `backend/src/main/resources/locales/`.
- User overrides and new languages: place `<lang>.json` in `<appData>/locales/`. A file with the
  same `_meta.code` overlays the bundled keys instead of forcing you to copy the whole catalog.
- No locale-code branching in application logic. Both backend (`icu4j`) and frontend (`intl-messageformat`) format
  ICU/CLDR plural forms and named placeholders.
- Resolution chain: exact tag, then base language (`ru-RU` -> `ru`), then `en`, then the raw key.
- Hot-reload: a Virtual Thread (`locale-hot-reload`) watches `<appData>/locales/` with
  `WatchService` and a 200 ms sleep debounce, then broadcasts `LocalesReloaded`. (Bundled resource
  files in the repo are not watched.)

Excerpt from `backend/src/main/resources/locales/ru.json`:

```json
{
  "_meta": {
    "code": "en",
    "nativeName": "English",
    "englishName": "English",
    "direction": "ltr"
  },
  "app": {
    "header": {
      "toggleLeft": "Open control panel",
      "closeLeft": "Close control panel",
      "toggleRight": "Open creation assistant",
      "closeRight": "Close creation assistant"
    }
  },
  "assistant": {
    "freebieRemaining": "{count, plural, one {# freebie point remaining} other {# freebie points remaining}}"
  }
}
```

## Bridge command contract (`KremaBridge`)

`frontend/src/api/client.ts` posts `{ command, payload }` envelopes to `POST /api/command`, adding
a per-tab `editorSessionId`. `KremaBridge.dispatch()` accepts these commands today:

- Bootstrap and settings: `BootstrapApp`, `GetAppSettings`, `UpdateAppSettings`
- Systems: `GetSystemManifest`
- Characters and history: `ListCharacters`, `CreateCharacter`, `LoadCharacter`,
  `ApplyCharacterPatch`, `UndoCharacterEdit`, `RedoCharacterEdit`, `DeleteCharacter`
- Interop: `ImportCharacterJson`, `ExportCharacterJson`
- Portraits: `SetCharacterPortrait`, `ClearCharacterPortrait`
- Windows close guard: `ActivateNativeCloseGuard`, `CancelNativeClose`, `ConfirmNativeClose`

`GET /api/events` streams server-sent events with two event types today: `CharacterUpdated` and
`LocalesReloaded`. `SaveCustomSheet` and `SystemsCatalogUpdated` are not implemented yet.

## Layout and styling layers

The shell keeps a fixed 3px outer frame (`--app-frame-border`), a `TopHeader` with exactly three
controls (left drawer toggle, active system title with no switcher, right assistant toggle), a
full-height collapsible `LeftDrawer`, a scrollable center `.sheet-canvas` using CSS Container
Queries (`container-type: inline-size`), and a top-right collapsible `RightAssistant`.

CSS layer order lives in `frontend/src/styles/layers.css`:

```css
@layer reset, bootstrap, app-theme, sheet-skins, components, utilities;
```

`frontend/src/styles/main.scss` loads `themes/light`, `themes/dark`, `skins/base-sheet`,
`skins/palettes`, `skins/vtm-v20`, and `components/shell`, plus Bootstrap 5 inside
`@layer bootstrap`. Per-system layout SCSS files for unfinished game lines do not exist yet; see
[docs/design-system.md](design-system.md) for palettes and accessibility checks.
