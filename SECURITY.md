# Security Policy

## Supported versions

The current release is `0.1.0` ([GitHub Releases](https://github.com/spechurkin/wod-companion-app/releases)),
matching `appVersion` in [gradle.properties](gradle.properties). Fixes target the `0.1.x` line and
the latest commit on `master`.

## Reporting a vulnerability

Do not open a public GitHub issue for security bugs.

- Use GitHub Private Vulnerability Reporting (Security Advisories) if it is enabled on this repo.
- Otherwise contact the maintainer privately.

Include steps to reproduce, the affected component and version, the likely impact, and a fix idea
if you have one.

## Guardrails in the codebase

- `Main` starts Krema with `.noBuiltinApis().noBuiltinPlugins()`, so the WebView gets no default
  native shell or filesystem APIs. Keep future native IPC permissions just as narrow if
  `krema.toml` or `@KremaCommand` bindings are added.
- `LocalHttpServer` binds strictly to `127.0.0.1` and checks the `Origin` header against the server
  port and Vite dev port `5173`. It serves SVG responses from `/media/` with a sandboxed
  `Content-Security-Policy` header (`default-src 'none'; img-src data:; font-src data:; style-src 'unsafe-inline'; sandbox`).
- `MediaStore` caps portraits at 10 MiB, restricts accepted MIME types (`png`, `jpeg`/`jpg`, `webp`,
  `gif`, `svg+xml`), rejects paths escaping `media/blobs/`, and re-verifies SHA-256 on read before
  returning file bytes.
- `StorageEngine` uses parameterized `PreparedStatement` queries for all user data. Never build SQL
  or HTML by string concatenation.
- `InteropCodec` validates types and numeric ranges on known fields instead of silently accepting
  malformed input.
- Keep Stage 1 and Stage 2 local-only: no telemetry, outbound network calls, or remote asset
  fetches.
- Never commit `.env` files, API keys, signing keystores, certificates, or local SQLite databases
  holding personal data.
