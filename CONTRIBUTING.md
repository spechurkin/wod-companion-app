# Contributing

Thank you for contributing to `wod-v20-desktop`.

## Scope and Roadmap

Keep changes aligned with the current stage in [docs/architecture.md](docs/architecture.md):

- **Stage 1:** Krema desktop shell, Java 25 domain logic, 6 built-in systems (`vtm-v20`, `da-vampire`, `vtm-revised`, `hh2`, `ctd-v20`, `mta-v20`), custom `SystemManifest` sheets, round-trip `vtmcl` JSON import/export, `light`/`dark` themes + system skins, SQLite WAL storage, SHA-256 `MediaRef` store, auto-discovered `en`/`ru` localization.
- **Stage 2 (extension seams only for now):** Additional WoD game lines and custom theme builder.
- **Stage 3 (deferred):** Do not add networking, cloud sync, or remote storage code during Stage 1.

## Stack & Architectural Rules

- **Backend (`backend/`):** Java 25 (`record`, `sealed interface`, pattern matching, Virtual Threads) via Gradle Kotlin DSL. All domain logic, calculations, validation, persistence, media, and localization belong here.
- **Frontend (`frontend/`):** React 19 + TypeScript + Vite + Bootstrap 5 + SCSS + Modern CSS (`@layer`, CSS Custom Properties, nesting, Container Queries). **Do not introduce Tailwind CSS.**
- **Deep modules:** Respect module boundaries described in [docs/architecture.md](docs/architecture.md). Keep SQL inside `io.github.spechurkin.storage`, `vtmcl` format details inside `io.github.spechurkin.interop`, filesystem paths inside `io.github.spechurkin.media`/`io.github.spechurkin.app`, and locale loading inside `io.github.spechurkin.i18n`.
- **UI constraints:** Keep the `2–3px` outer frame, the exact 3-item top header (no system switcher in the header), orthogonal `data-app-theme` and `data-sheet-skin` attributes, and least-privilege Krema permissions.
- **Localization:** Support `en` (canonical fallback) and `ru` with matching keys and named placeholders. Never add language-specific `if`/`switch` branches in business logic. Use ICU/CLDR pluralization.
- **Data compatibility:** Never silently drop unknown JSON fields on `vtmcl` import; preserve them in `extraFields`.

## Development Setup

- **JDK:** Java 25 (configured via Gradle toolchain in `gradle.properties`).
- **Build tool:** Gradle (generate the wrapper with `gradle wrapper` once Gradle is installed).
- **Krema:** Disabled by default (`kremaEnabled=false`) until the exact `build.krema` artifact coordinates and repository are configured.
- **Formatting:** Follow [.editorconfig](.editorconfig) (UTF-8, LF, 4 spaces for Java/Gradle/SQL, 2 spaces for TS/SCSS/JSON/YAML/MD).

## Pull Request Workflow

1. Create a focused branch from the default branch; keep each PR atomic.
2. Add or update focused tests for behavior changes (especially `InteropCodec` round-trips, `RulesEngine` math, `StorageEngine` migrations, and `LocaleManager` fallback/reload).
3. Keep `en` and `ru` locale files synchronized when touching user-facing strings.
4. Run the smallest relevant checks for your change:
   - Backend: `./gradlew :backend:test` (once the wrapper is generated and sources exist).
   - Frontend: `npx tsc --noEmit` and `npm run build` (once `frontend/package.json` exists).
5. Update `CHANGELOG.md` under `[Unreleased]` for user-visible changes and fill out [.github/PULL_REQUEST_TEMPLATE.md](.github/PULL_REQUEST_TEMPLATE.md).

## Commit Messages

Use concise English imperative subjects (~50 characters), describing intent only. Include a body for breaking changes, security fixes, schema migrations, reverts, or non-obvious rationale.

## License

By contributing, you agree that your contributions will be licensed under the [MIT License](LICENSE).
