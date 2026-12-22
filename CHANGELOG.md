# Changelog

Notable changes live here, following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## 0.1.0

### Added

- Krema 0.3.2 desktop shell (`Main`) serving the built React 19 frontend over a loopback-only
  `LocalHttpServer` (`127.0.0.1`), plus `--server-only` mode and `WindowsCloseGuard` (Java FFM
  `WM_CLOSE` deferral on Windows so pending saves finish before exit).
- Gradle Kotlin DSL build (`settings.gradle.kts`, `build.gradle.kts`, `backend/build.gradle.kts`)
  pinned to Java 25, with Checkstyle, `-Xlint:all,-processing -Werror`, `installDist`, and native
  `jpackage` + `jlink` packaging with Vampire V20 icons and installer artwork.
- GitHub Actions workflows for lint, tests, and six-target native release builds (`windows-x64`, `windows-arm64`,
  `macos-arm64`, `macos-x64`, `linux-x64`, `linux-arm64`).
- SQLite WAL persistence in `StorageEngine` with `V1__init.sql` (`characters`, `custom_sheets`,
  `media_assets`, `app_settings`, plus `schema_migrations`), soft deletes, revision checks, and
  sync-ready columns.
- Content-addressed `MediaStore` (`media/blobs/<sha256>.<ext>`, 10 MiB limit, SHA-256 verification
  on read, SVG placeholder fallback, and CSP sandbox header on SVG responses).
- `LocaleManager` with bundled `en` and `ru` JSON catalogs, ICU4J pluralization, user overrides in
  `<appData>/locales/`, `<lang>-<REGION>` fallback to `en`, and `WatchService` hot-reload.
- `SystemRegistry`, `SystemManifest`, `VampireV20Rules`, and `ClanDisciplines` with bundled
  `v20/vtm-v20.json` and `revised/vtm-revised.json` manifests plus shared `vtm-*.json` catalogs.
- `InteropCodec` reading and writing `vtmcl` JSON (version `0.7.0` envelope) and the earlier flat
  desktop format, keeping unknown fields, desktop extensions, and original preset IDs on re-export.
- `CharacterWorkspace` with trait clamping, generation-scaled limits, creation/freebie/XP
  evaluation, conflict checks, and 50-step in-memory undo/redo per editor session.
- React 19 UI with a 3px themed outer frame, 3-item `TopHeader`, collapsible `LeftDrawer` and
  `RightAssistant`, two-page Vampire sheet (`VampireV20Sheet`, `VampireV20BackPage`), optimistic
  edits, save/delete recovery, and portrait validation.
- Two shell themes (`light`, `dark`) and 16 game-line/era palettes in
  `frontend/src/styles/skins/_palettes.scss` (plus the `wr20` alias and Changeling autumn variant),
  built on Bootstrap 5, SCSS, `@layer`, and Container Queries without Tailwind CSS.
- Backend JUnit 5 tests and frontend `node --test` unit tests covering rules, manifests, interop
  round-trips, storage, media, localization, layout rendering, and recovery flows.
- Documentation under `docs/` (`architecture.md`, `design-system.md`, `system-manifest-spec.md`,
  `vtmcl-interop.md`), plus `LICENSE`, `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`, and
  `.github/` templates.
