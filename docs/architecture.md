# Architecture Specification

## Design Principles

1. **Deep modules over thin pass-throughs.** Each backend module owns a narrow semantic interface and hides meaningful complexity. Avoid chains such as `Controller -> Facade -> Service -> Manager -> Helper -> DAO`.
2. **Information hiding for volatile decisions.** SQL/migrations, `vtmcl` JSON layout, physical media paths, locale discovery/fallback, point formulas, and validation stay inside their owning modules.
3. **Pull complexity downward.** Lower modules normalize legacy keys, resolve fallbacks, and enforce invariants so callers stay simple.
4. **Special-general decomposition.** The declarative `SystemManifest` + `SheetRenderer` handles standard traits, dots, pools, tracks, text fields, and dynamic lists. System-specific mechanics (Mage Arete/Paradox, Changeling Glamour/Banality/Arts+Realms, Vampire Generation/Blood Pool) live in small `RulesCalculator` plugins under `io.github.spechurkin.systems.calculators`.
5. **Make invalid states unrepresentable/safe.** Missing translations fall back to `en` (then the raw key); missing portraits render a safe placeholder; unknown `vtmcl` fields are preserved in `extraFields`.

All domain logic, creation assistant math, validation, persistence, media handling, and localization live in **Java 25**. React 19 remains a thin presentation and input layer.

## Component Architecture

```mermaid
flowchart TB
    subgraph UI["Frontend: React 19 + TypeScript + Bootstrap 5 / SCSS / Modern CSS"]
        Shell["AppShell\n(2-3px themed outer frame)"]
        Header["TopHeader\n(Left Toggle | Active System Title | Right Toggle)"]
        LeftPanel["LeftDrawer (Collapsible, Full Height)\nCharacters, System Picker, Custom Sheets,\nImport/Export, Print, Settings, Themes, i18n"]
        SheetCanvas["SheetRenderer (Central Area)\nDeclarative Renderer + data-sheet-skin"]
        RightPanel["RightAssistant (Collapsible, Top-Right)\nCreation Wizard, Points/Freebie/XP Tracker, Warnings"]
        I18nClient["i18n Store\n(ICU/CLDR Pluralization + Hot-Reload Listener)"]
        BridgeClient["Typed Krema IPC Client"]

        Shell --> Header
        Shell --> LeftPanel
        Shell --> SheetCanvas
        Shell --> RightPanel
        LeftPanel & SheetCanvas & RightPanel --> I18nClient
        LeftPanel & SheetCanvas & RightPanel --> BridgeClient
    end

    subgraph Krema["Krema Desktop Runtime (Native WebView + IPC)"]
        IPC["Command / Event Bridge (JSON-RPC)"]
        MediaProto["Local Media Endpoint / Asset Resolver"]
    end

    subgraph Backend["Backend: Java 25 (Records, Sealed Types, Virtual Threads)"]
        BridgeAPI["KremaBridge\n(Single Typed Entrypoint, No Domain Logic)"]

        subgraph Core["Deep Domain Modules"]
            Workspace["CharacterWorkspace\n(CRUD, Patch Commands, Autosave, Undo/Redo)"]
            SysEngine["SystemRegistry & RulesEngine\n(Built-in + Custom Manifests, Calculations, Validation)"]
            Codec["InteropCodec\n(vtmcl JSON Import/Export + extraFields)"]
            LocaleMgr["LocaleManager\n(Auto-Discovery, WatchService Hot-Reload, en Fallback)"]
            MediaStore["MediaStore\n(SHA-256 Local Blobs + Cache-First URL Contract)"]
            Storage["StorageEngine\n(Deep Persistence Boundary + SQL Migrations)"]
        end

        BridgeAPI --> Workspace
        BridgeAPI --> SysEngine
        BridgeAPI --> Codec
        BridgeAPI --> LocaleMgr
        BridgeAPI --> MediaStore
        Workspace --> SysEngine
        Workspace --> Storage
        Codec --> SysEngine
    end

    subgraph LocalFS["Local Persistence (Stage 1-2)"]
        DB[("SQLite WAL / libSQL-compatible\ncharacters, custom_sheets, media_assets, app_settings")]
        Blobs[("Local Media & Cache\n<appData>/media/blobs/{sha256}.{ext}")]
        LocaleFiles[("Locale JSON Files\nbundled + <appData>/locales/*.json")]
        ManifestFiles[("System & Custom Manifests\nbundled systems/*.json + <appData>/custom-sheets/*.json")]
    end

    subgraph FutureCloud["Stage 3 Seam (Deferred, Not Implemented Now)"]
        SyncAdapter["SyncEngine\n(Turso / libSQL Replicas or REST Sync)"]
        RemoteDB[("Remote Turso / Cloud DB")]
        RemoteCDN[("Remote Media Storage / URLs")]
    end

    BridgeClient <--> IPC
    SheetCanvas -. "Portrait by assetId" .-> MediaProto
    MediaProto --> MediaStore
    IPC <--> BridgeAPI

    Storage <--> DB
    MediaStore <--> Blobs
    LocaleMgr <--> LocaleFiles
    SysEngine <--> ManifestFiles

    Storage -. "Stage 3 Seam" .-> SyncAdapter
    SyncAdapter -.-> RemoteDB
    MediaStore -. "Stage 3 Cache-Through" .-> RemoteCDN
```

## Edit, Assistant Evaluation, and Autosave Flow

```mermaid
sequenceDiagram
    actor User
    participant UI as React 19 Sheet / RightAssistant
    participant IPC as Krema IPC Bridge
    participant WS as Java CharacterWorkspace
    participant Rules as Java RulesEngine
    participant DB as SQLite/libSQL StorageEngine

    User->>UI: Changes field (dot / pool / text / discipline)
    UI->>IPC: send(ApplyCharacterPatch)
    IPC->>WS: applyPatch(characterId, patches)
    WS->>Rules: applyAndEvaluate(character, manifest, patches)
    Rules-->>WS: UpdatedCharacter + AssistantReport (remaining, freebies, xp, issues)
    WS->>DB: upsertCharacter(character, revision + 1, updatedAt, syncState='DIRTY')
    DB-->>WS: OK
    WS-->>IPC: CharacterUpdated(character, report)
    IPC-->>UI: Updates sheet and assistant panel
```

## Media Lifecycle (`MediaStore` / `MediaRef`)

```mermaid
flowchart LR
    Req["UI requests portrait\nby MediaRef.assetId"] --> CheckLocal{"File exists in\nmedia/blobs/{sha256}?"}
    CheckLocal -- "Yes (offline)" --> ServeLocal["Serve local file\nvia MediaProto / Data URL"]
    CheckLocal -- "No" --> CheckRemote{"Stage 3: remoteUrl set\nand online?"}
    CheckRemote -- "Yes (Stage 3)" --> Fetch["Download, verify SHA-256,\nsave to media/blobs/"] --> ServeLocal
    CheckRemote -- "No (Stage 1-2 / offline)" --> Fallback["Serve system\nSVG placeholder"]
```

Characters store only a structured `MediaRef`:

```java
public record MediaRef(
    String assetId,
    String sha256,
    String mimeType,
    String remoteUrl // null in Stage 1-2; optional URL in Stage 3
) {}
```

Blobs are content-addressed under `<appData>/media/blobs/<sha256>.<ext>`. The frontend never receives raw filesystem paths.

## Window Layout and Styling Rules

- **Outer frame:** continuous `2px–3px solid var(--app-frame-border)` around the whole viewport, unaffected by sheet scrolling.
- **Top header (fixed):** contains **exactly 3 items**:
  1. Left: toggle button for the collapsible left control drawer.
  2. Center: active system title only (**no system switcher in the header**).
  3. Right: toggle button for the collapsible right assistant panel.
- **Left drawer (full height from header to bottom frame):** saved characters and search/filter, new character creation (built-in or custom sheet), custom manifest editor/import, `vtmcl` JSON import/export, print/PDF export, app settings (theme, dynamic language list from `LocaleManager`, assistant mode).
- **Center canvas:** scrollable, centered sheet styled via `data-sheet-skin`. Uses CSS Container Queries (`container-type: inline-size`) so the sheet adapts when drawers open or close.
- **Right assistant (top-right, does not need full viewport height):** creation priorities, starting points, freebie points, XP tracker, and validation warnings from Java `RulesEngine`.

Orthogonal styling attributes:
- App theme on `<html>` / `.app-shell`: `data-app-theme="light | dark"`
- Sheet skin on `.sheet-canvas`: `data-sheet-skin="vtm-v20 | da-vampire | vtm-revised | hh2 | ctd-v20 | mta-v20 | victorian | wild-west | v5 | custom"`

Required CSS layer order (`frontend/src/styles/main.scss`):

```scss
@layer reset, bootstrap, app-theme, sheet-skins, components, utilities;

@use "bootstrap/scss/bootstrap" as * with (
  $enable-dark-mode: true
);
@use "themes/light";
@use "themes/dark";
@use "skins/base-sheet";
@use "skins/vtm-v20";
@use "skins/da-vampire";
@use "skins/vtm-revised";
@use "skins/hh2";
@use "skins/ctd-v20";
@use "skins/mta-v20";
@use "skins/custom";
```

## Persistence (`StorageEngine`)

All SQL lives inside `io.github.spechurkin.storage`. On startup, enable `PRAGMA journal_mode=WAL;`, `PRAGMA foreign_keys=ON;`, and `PRAGMA busy_timeout=5000;`, then apply versioned migrations from `backend/src/main/resources/db/migrations/V1__init.sql`.

Planned `V1__init.sql` schema (SQLite / libSQL / Turso compatible):

```sql
CREATE TABLE IF NOT EXISTS characters (
    id              TEXT PRIMARY KEY,               -- UUIDv7
    system_id       TEXT NOT NULL,                  -- 'vtm-v20', 'custom:my-sheet', ...
    name            TEXT NOT NULL DEFAULT '',
    player          TEXT NOT NULL DEFAULT '',
    chronicle       TEXT NOT NULL DEFAULT '',
    portrait_id     TEXT,                           -- FK -> media_assets.id
    payload_json    TEXT NOT NULL,                  -- Full document + extraFields
    schema_version  INTEGER NOT NULL DEFAULT 1,
    revision        INTEGER NOT NULL DEFAULT 1,     -- Monotonic counter for Stage 3 sync
    created_at      TEXT NOT NULL,                  -- ISO-8601 UTC
    updated_at      TEXT NOT NULL,                  -- ISO-8601 UTC
    deleted_at      TEXT,                           -- Soft-delete tombstone for Stage 3 sync
    sync_state      TEXT NOT NULL DEFAULT 'LOCAL',  -- 'LOCAL' | 'DIRTY' | 'SYNCED' | 'CONFLICT'
    FOREIGN KEY (portrait_id) REFERENCES media_assets(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_characters_active
    ON characters(deleted_at, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_characters_system
    ON characters(system_id) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS custom_sheets (
    id              TEXT PRIMARY KEY,               -- 'custom:<uuid>'
    title           TEXT NOT NULL,
    base_skin_id    TEXT NOT NULL DEFAULT 'custom',
    manifest_json   TEXT NOT NULL,
    revision        INTEGER NOT NULL DEFAULT 1,
    created_at      TEXT NOT NULL,
    updated_at      TEXT NOT NULL,
    deleted_at      TEXT,
    sync_state      TEXT NOT NULL DEFAULT 'LOCAL'
);

CREATE TABLE IF NOT EXISTS media_assets (
    id              TEXT PRIMARY KEY,               -- UUIDv7 (assetId)
    sha256          TEXT NOT NULL,
    mime_type       TEXT NOT NULL,
    byte_size       INTEGER NOT NULL,
    local_rel_path  TEXT,                           -- 'blobs/<sha256>.webp'
    remote_url      TEXT,                           -- NULL in Stage 1-2; URL in Stage 3
    cache_state     TEXT NOT NULL DEFAULT 'LOCAL',  -- 'LOCAL' | 'CACHED' | 'EVICTED' | 'MISSING'
    created_at      TEXT NOT NULL,
    updated_at      TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_media_sha256 ON media_assets(sha256);

CREATE TABLE IF NOT EXISTS app_settings (
    key             TEXT PRIMARY KEY,
    value_json      TEXT NOT NULL,
    updated_at      TEXT NOT NULL
);
```

Stage 3 swaps or wraps the `StorageEngine` adapter for Turso / libSQL Embedded Replicas without touching domain or UI code.

## Localization (`LocaleManager`)

- **Default locales:** `en` (canonical fallback) and `ru`.
- **Zero-code expansion:** drop `<lang>.json` into `backend/src/main/resources/locales/` or `<appData>/locales/`. User files override bundled files with the same `_meta.code`.
- **No language branching in code** (no `if (lang.equals("ru"))`).
- **Pluralization & formatting:** ICU/CLDR via `icu4j` (supporting Russian `one / few / many / other`) and named placeholders.
- **Fallback chain:** `<lang>-<REGION>` -> `<lang>` -> `en` -> raw key.
- **Hot-reload:** Virtual Thread runs `java.nio.file.WatchService` on `<appData>/locales/` (and `src/main/resources/locales/` in dev mode) with ~200 ms debounce and emits `LocalesReloaded`.

Example locale file (`locales/ru.json`):

```json
{
  "_meta": {
    "code": "ru",
    "nativeName": "Русский",
    "englishName": "Russian",
    "direction": "ltr"
  },
  "app": {
    "header": {
      "toggleLeft": "Открыть панель управления",
      "toggleRight": "Открыть помощник создания"
    },
    "themes": {
      "light": "Светлая",
      "dark": "Тёмная"
    }
  },
  "assistant": {
    "freebieRemaining": "{count, plural, one {Осталось # свободное очко} few {Осталось # свободных очка} many {Осталось # свободных очков} other {Осталось # свободных очков}}"
  },
  "systems": {
    "vtm_v20": { "title": "Вампиры: Маскарад V20" },
    "da_vampire": { "title": "Тёмные Века: Вампиры" },
    "vtm_revised": { "title": "Вампиры: Маскарад Revised" },
    "hh2": { "title": "Охота на Охотников 2" },
    "ctd_v20": { "title": "Подменыши: Грёза V20" },
    "mta_v20": { "title": "Маги: Восхождение V20" }
  }
}
```

## Typed IPC Contract (`KremaBridge`)

```java
public sealed interface BridgeCommand {
    record BootstrapApp() implements BridgeCommand {}
    record CreateCharacter(String systemId, String initialName) implements BridgeCommand {}
    record LoadCharacter(String characterId) implements BridgeCommand {}
    record ApplyCharacterPatch(String characterId, List<TraitPatch> patches) implements BridgeCommand {}
    record DeleteCharacter(String characterId) implements BridgeCommand {}
    record ImportCharacterJson(String rawJson) implements BridgeCommand {}
    record ExportCharacterJson(String characterId, boolean embedPortrait) implements BridgeCommand {}
    record SetCharacterPortrait(String characterId, String mimeType, byte[] bytes) implements BridgeCommand {}
    record SaveCustomSheet(String manifestJson) implements BridgeCommand {}
    record UpdateAppSettings(String theme, String localeCode) implements BridgeCommand {}
}

public sealed interface BridgeEvent {
    record CharacterUpdated(CharacterDto character, AssistantReport report) implements BridgeEvent {}
    record LocalesReloaded(List<LocaleMeta> available, LocaleBundle activeBundle) implements BridgeEvent {}
    record SystemsCatalogUpdated(List<SystemSummary> systems) implements BridgeEvent {}
}
```

Krema permissions in future `krema.toml` must stay least-privilege (no blanket `fs:*` or `shell:execute`).
