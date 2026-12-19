# wod-v20-desktop

Desktop application for creating, editing, storing, and exporting World of Darkness character sheets.

## Status

Repository scaffold only (directory layout, git configuration, Gradle setup, and specifications). Application code for Stage 1 has not been implemented yet.

## Stack

- **Desktop shell:** Krema (Java host + native WebView + IPC)
- **Backend / domain:** Java 25 (`record`, `sealed interface`, pattern matching, Virtual Threads)
- **Frontend:** React 19 + TypeScript + Vite
- **Styling:** Bootstrap 5 + SCSS + Modern CSS (`@layer`, CSS Custom Properties, nesting, Container Queries, `:has()`, `color-mix()`); **no Tailwind CSS**
- **Local storage:** SQLite (`org.xerial:sqlite-jdbc`, WAL + JSON1) with libSQL/Turso-compatible schema and sync-ready metadata
- **Localization:** External JSON catalogs (`en`, `ru` defaults), ICU/CLDR pluralization (`icu4j`), `WatchService` hot-reload

## Roadmap Boundaries

- **Stage 1 (planned now):** Krema desktop shell, ported `vtmcl` domain logic and creation assistant for 6 systems (`vtm-v20`, `da-vampire`, `vtm-revised`, `hh2`, `ctd-v20`, `mta-v20`), custom sheets via `SystemManifest`, round-trip `vtmcl` JSON import/export with `extraFields`, 2 app themes (`light`, `dark`) + per-system sheet skins, SQLite WAL storage + SHA-256 `MediaRef` store, auto-discovered `en`/`ru` localization with hot-reload.
- **Stage 2 (extension seam only):** Additional WoD lines (Revised+, W20, Wr20, Demon, Hunter, Mummy, Orpheus, Dark Ages lines, Victorian, Wild West, V5, MET) and custom theme builder over CSS Custom Properties.
- **Stage 3 (deferred, no network code yet):** Server/Turso/libSQL Embedded Replicas or REST sync and `remoteUrl` cache-through portraits.

## Repository Structure

```text
wod-v20-desktop/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── .gitignore
├── .gitattributes
├── .editorconfig
├── backend/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/java/dev/wod/
│       │   ├── app/                      # Main, KremaAppBootstrap, AppPaths
│       │   ├── bridge/                   # KremaBridge, BridgeCommand, BridgeEvent
│       │   ├── workspace/                # CharacterWorkspace, CharacterDocument, TraitPatch
│       │   ├── systems/                  # SystemRegistry, SystemManifest, RulesEngine, calculators/
│       │   ├── interop/                  # InteropCodec (vtmcl JSON + extraFields)
│       │   ├── storage/                  # StorageEngine (SQLite WAL), MigrationRunner
│       │   ├── media/                    # MediaStore, MediaRef
│       │   └── i18n/                     # LocaleManager, WatchService hot-reload
│       ├── main/resources/
│       │   ├── db/migrations/
│       │   ├── systems/
│       │   └── locales/
│       └── test/
│           ├── java/dev/wod/
│           └── resources/fixtures/vtmcl/
├── frontend/
│   └── src/
│       ├── api/                          # Typed Krema IPC client & subscriptions
│       ├── layout/                       # AppShell, TopHeader (3 items), LeftDrawer, RightAssistant
│       ├── sheet/                        # Declarative SheetRenderer, widgets/, CustomSheetEditor
│       ├── i18n/                         # I18nProvider (ICU/CLDR + hot-reload)
│       └── styles/
│           ├── themes/                   # _light.scss, _dark.scss
│           ├── skins/                    # _base-sheet.scss, system skins, _custom.scss
│           └── components/               # _shell.scss, _header.scss, _drawers.scss
└── docs/
    ├── architecture.md
    ├── vtmcl-interop.md
    └── system-manifest-spec.md
```

## Build Notes

- Java toolchain is pinned to **Java 25** in `gradle.properties` (`javaVersion=25`).
- Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`) is not generated yet because `gradle` is not installed globally in this environment. Generate it once Gradle is available (`gradle wrapper`).
- Krema dependencies in `backend/build.gradle.kts` are gated behind `kremaEnabled=false` until the exact `build.krema` repository and `krema-core`/`krema-processor` artifact coordinates are confirmed (Krema official docs primarily show Maven `pom.xml` integration). See [krema.build/docs](https://krema.build/docs/).
- Source reference check: the specification cites `https://github.com/spechurkin/vtmcl`, which was not found in public search; `https://github.com/NtsDK/vtmcl` exists as an open-source Vampire: The Masquerade character sheet. Confirm the intended upstream repository before capturing fixtures in `docs/vtmcl-interop.md`.

## Documentation

- [Architecture Specification](docs/architecture.md)
- [vtmcl Interoperability Contract](docs/vtmcl-interop.md)
- [System Manifest Specification](docs/system-manifest-spec.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)

## License

Licensed under the [MIT License](LICENSE). Copyright (c) 2026 Svyatoslav Pechurkin.
