# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Initial repository directory layout for `backend/` (Java 25 + Krema), `frontend/` (React 19 + TypeScript + Vite), and `docs/`.
- Git and editor configuration files (`.gitignore`, `.gitattributes`, `.editorconfig`).
- Gradle Kotlin DSL build skeleton (`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `backend/build.gradle.kts`) targeting Java 25, with Krema dependencies gated behind `kremaEnabled=false`.
- Initial documentation: `README.md`, `docs/architecture.md`, `docs/vtmcl-interop.md`, and `docs/system-manifest-spec.md`.
- Repository metadata files: `LICENSE` (MIT), `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`, `.github/PULL_REQUEST_TEMPLATE.md`, and `.github/ISSUE_TEMPLATE/{bug_report,feature_request,config}.yml`.
