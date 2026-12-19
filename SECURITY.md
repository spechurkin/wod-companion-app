# Security Policy

## Supported Versions

This project is currently in pre-release scaffolding (`0.1.0-SNAPSHOT`). Only the latest commit on the default branch is maintained.

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead:
- Use GitHub Private Vulnerability Reporting (Security Advisories) if enabled on the repository, **or**
- Contact the maintainer privately (add a contact email before public release).

Include reproduction steps, affected component/version, potential impact, and a suggested fix if known.

## Security Expectations for Contributors

- **Least-privilege Krema permissions:** Do not grant `shell:execute` or blanket `fs:*` permissions in `krema.toml` without a narrow, explicit requirement.
- **Input and path validation:** Validate all IPC arguments, imported JSON sizes/structures, custom manifest files, portrait MIME types, and resolved paths before filesystem or native operations (prevent path traversal).
- **Safe deserialization & SQL:** Use parameterized queries everywhere in `io.github.spechurkin.storage`; do not concatenate untrusted input into SQL or HTML.
- **Local-only Stage 1–2:** No outbound network calls, telemetry, or hidden remote asset fetches in Stage 1–2.
- **Secrets:** Never commit `.env` files, API keys, signing keystores, certificates, or local databases containing personal data.
