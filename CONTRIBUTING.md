# Contributing

Thanks for helping with `World of Darkness Companion App`. Keep changes small, focused, and honest
about what works in `0.1.0` versus what belongs to later stages.

## Scope

Check [docs/architecture.md](docs/architecture.md) before adding a subsystem:

- Stage 1 (in progress): `vtm-v20` and `vtm-revised` ship in `0.1.0`. Remaining Stage 1 items are
  `da-vampire`, `hh2`, `ctd-v20`, `mta-v20`, user custom sheet import/editing, and replacing
  `LocalHttpServer` with native Krema IPC.
- Stage 2 (extension seams only): extra WoD game lines (Revised and newer) and Tailwind CSS.
- Stage 3 (deferred): keep networking, cloud sync, Turso/libSQL replication, and remote portrait
  downloads out of the repo for now.

## Stack and Rules

- Keep domain logic, rule math, validation, persistence, media handling, and localization in Java
  25 under `backend/`. Keep the React 19 frontend thin.
- Respect module ownership. SQL stays in `io.github.spechurkin.storage`, `vtmcl` format details
  stay in `io.github.spechurkin.interop`, filesystem path resolution stays in
  `io.github.spechurkin.app` and `io.github.spechurkin.media`, and locale loading stays in
  `io.github.spechurkin.i18n`.
- Do not add Tailwind CSS now, don't jump the jun. Use Bootstrap 5, SCSS, `@layer`, CSS custom properties, and Container
  Queries.
- Keep the 3px outer frame, the 3-item `TopHeader` (no system switcher in the header), and
  separate `data-app-theme` and `data-sheet-skin` attributes.
- Preserve unknown JSON fields during `vtmcl` import and export; do not silently drop third-party
  data.
- Keep `backend/src/main/resources/locales/en.json` and `ru.json` in sync whenever user-facing
  text changes (matching keys and placeholder names). Do not branch on locale codes in Java or
  TypeScript logic. Use ICU/CLDR plural rules.
- Set the app version in one place: `appVersion` in [gradle.properties](gradle.properties). Gradle
  stamps it into the backend and exported JSON; `frontend/package.json` stays unversioned.

## Repository layout

```text
wod-companion-app/
├── backend/
│   ├── packaging/                 # OS icons, WiX template, macOS DMG background
│   └── src/
│       ├── main/java/io/github/spechurkin/
│       │   ├── app/               # Main, LocalHttpServer, AppPaths, WindowsCloseGuard
│       │   ├── bridge/            # KremaBridge command dispatcher and event emitter
│       │   ├── i18n/              # LocaleManager (en/ru, overrides, WatchService reload)
│       │   ├── interop/           # InteropCodec (vtmcl JSON + flat format), CostedTraitCatalog
│       │   ├── media/             # MediaStore, MediaRef (SHA-256 blobs)
│       │   ├── storage/           # StorageEngine (SQLite WAL + migrations)
│       │   ├── systems/           # SystemRegistry, SystemManifest, AssistantReport, calculators/
│       │   └── workspace/         # CharacterWorkspace, CharacterDocument, history, patches
│       ├── main/resources/
│       │   ├── db/migrations/     # V1__init.sql
│       │   ├── interop/           # vtmcl.json template and Apache 2.0 notice
│       │   ├── locales/           # en.json, ru.json
│       │   └── systems/           # Shared vtm-*.json catalogs, v20/, revised/
│       └── test/                  # JUnit 5 tests and vtmcl fixture
├── frontend/
│   ├── src/
│   │   ├── api/                   # HTTP/SSE bridge client
│   │   ├── i18n/                  # I18nProvider and useI18n hook
│   │   ├── layout/                # TopHeader (3 items), LeftDrawer, RightAssistant
│   │   ├── sheet/                 # catalog/, vampire/, widgets/
│   │   ├── styles/                # layers.css, main.scss, themes/, skins/, components/
│   │   └── workspace/             # Pending edits, save/delete recovery, portrait validation
│   └── test/                      # node --test unit tests
├── config/                        # Checkstyle configuration
├── docs/                          # Architecture, design system, manifest spec, vtmcl interop
└── .github/                       # Workflows (lint, test, release) and issue/PR templates
```

## Building and running locally

You need Java 25 and Node.js 26 (CI pins both). Use the checked-in Gradle wrapper and follow
[.editorconfig](.editorconfig) (UTF-8, LF, 4 spaces for Java/Gradle/SQL, 2 spaces for
TS/SCSS/JSON/YAML/MD).

Build the frontend and start the Krema 0.3.2 desktop window from the repo root:

```sh
cd frontend
npm ci
npm run build
cd ..
./gradlew :backend:run
```

On Windows PowerShell, run `.\gradlew.bat :backend:run`.

For headless backend work without opening a WebView window:

```sh
./gradlew :backend:run --args=--server-only
```

By default `--server-only` binds to `127.0.0.1:4175`. Override the port with `-Dwod.port=<port>` and
the app data directory with `-Dwod.appDataDir=<path>`.

To produce a standalone directory launcher under `backend/build/install/backend` (rebuilds the
frontend when needed):

```sh
./gradlew :backend:installDist
```

## Building native installers

`jpackage` builds installers only for the OS and architecture it runs on, bundling a trimmed Java
25 `jlink` runtime. Icons and artwork live under `backend/packaging/`.

```sh
./gradlew jpackage
```

Installers go to `backend/build/jpackage/installers/`, and `./gradlew jpackageImage` writes only
the unpacked app-image to `backend/build/jpackage/image/`. Pass `-PjpackageTypes=...` to override
defaults:

- Windows (`x64`, `arm64`): defaults to `exe,msi`. Requires WiX Toolset 5 with
  `WixToolset.Util.wixext` and `WixToolset.UI.wixext` installed globally.
- macOS (`arm64`, `x64`): defaults to `dmg` (supports `dmg,pkg`). Passes `-XstartOnFirstThread` for
  Cocoa/WebKit. Because JDK 25 `jpackage` rejects `0.x.y` on macOS (`JDK-8380634`), the build
  passes `1.0.0` to `jpackage` while `appVersion` stays `0.x.y`.
- Linux (`x64`, `arm64`): detects `deb` (`fakeroot` + `dpkg-deb`) and `rpm` (`rpmbuild`).

[.github/workflows/release.yml](.github/workflows/release.yml) builds all six targets on `master`,
`workflow_dispatch`, and `vMAJOR.MINOR.PATCH` tags, then publishes GitHub Releases with
`SHA256SUMS.txt` for tags reachable from `origin/master`. See
[Krema installation notes](https://krema.build/docs/getting-started/installation/) for OS WebView
prerequisites.

## Checks and linting

Run the full lint suite from the repo root:

```sh
sh ./gradlew lint --continue
```

On Windows PowerShell, use `.\gradlew.bat lint --continue`. CI runs the same command plus backend
and frontend tests on pushes and pull requests.

- Java compiles with `-Xlint:all,-processing -Werror` and Checkstyle (`maxWarnings = 0`). To run
  only Checkstyle: `sh ./gradlew :backend:checkstyleMain :backend:checkstyleTest`.
- Inside `frontend/`, `npm run lint` runs `tsc --noEmit`, ESLint (`--max-warnings 0`), and
  Stylelint (`--max-warnings 0`). Use `npm run lint:js:fix` or `npm run lint:styles:fix`, then
  review the diff.
- Run backend tests with `sh ./gradlew :backend:test` and frontend tests with `npm test` inside
  `frontend/`.

## Pull requests and commits

1. Work on a focused branch off `master` and keep each PR to one logical change.
2. Add or update targeted tests when behavior changes, especially for `InteropCodec` round-trips,
   `VampireV20Rules`, `StorageEngine` migrations, and `LocaleManager` fallback or hot-reload.
3. Update both `en.json` and `ru.json` for any added or changed UI copy.
4. Run the smallest checks covering your change (`:backend:check` for Java, `npm run lint`,
   `npm test`, and `npm run build` in `frontend/` for UI edits).
5. Record user-visible changes in [CHANGELOG.md](CHANGELOG.md) and fill out
   [.github/PULL_REQUEST_TEMPLATE.md](.github/PULL_REQUEST_TEMPLATE.md).

Write commit subjects in English, imperative mood, roughly 50 characters, stating intent only. Add
a body when the change breaks compatibility, fixes a security issue, migrates the schema, reverts a
commit, or relies on a non-obvious tradeoff.

Contributions are licensed under the [MIT License](LICENSE).
