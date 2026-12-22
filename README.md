# World of Darkness Companion App

[![Test](https://github.com/spechurkin/wod-companion-app/actions/workflows/test.yml/badge.svg?branch=master)](https://github.com/spechurkin/wod-companion-app/actions/workflows/test.yml)
[![Package and Release](https://github.com/spechurkin/wod-companion-app/actions/workflows/release.yml/badge.svg?branch=master)](https://github.com/spechurkin/wod-companion-app/actions/workflows/release.yml)
[![Version](https://img.shields.io/github/v/tag/spechurkin/wod-companion-app?sort=semver&label=version)](https://github.com/spechurkin/wod-companion-app/tags)

Offline desktop editor for World of Darkness character sheets. Version `0.1.0` supports Vampire: The
Masquerade V20 and Revised, with full JSON import and export compatible with `NtsDK/vtmcl`.
Everything stays on your computer, with no accounts, servers, or telemetry.

## Download

Grab the installer for your system from
[GitHub Releases (`v0.1.0`)](https://github.com/spechurkin/wod-companion-app/releases).

| System  | Architecture | Files                                                           | Target requirements                   |
|---------|--------------|-----------------------------------------------------------------|---------------------------------------|
| Windows | x64 / ARM64  | `wod-companion-app-0.1.0-windows-x64.exe`, `.msi` (or `-arm64`) | Microsoft Edge WebView2 Runtime       |
| macOS   | ARM64 / x64  | `wod-companion-app-0.1.0-macos-arm64.dmg`, `.pkg` (or `-x64`)   | Built-in WebKit (included with macOS) |
| Linux   | x64 / ARM64  | `wod-companion-app-0.1.0-linux-x64.deb`, `.rpm` (or `-arm64`)   | `libwebkit2gtk-4.1` and GTK 3         |

Each release includes `SHA256SUMS.txt` if you want to verify your download before installing.

## What you can do in 0.1.0

- Create, search, edit, and print two-page character sheets for Vampire: The Masquerade V20 and
  Revised.
- Open the creation assistant on the right to track starting priority dots, freebie points, XP
  costs, and rule warnings while you edit.
- Undo and redo edits with `Ctrl+Z` and `Ctrl+Shift+Z` (or `Ctrl+Y`; `Cmd` on macOS) when focus is
  outside a text input, and press `Escape` to close a side panel.
- Save local portraits in PNG, JPEG, WebP, GIF, or SVG format up to 10 MiB. Images stay offline and
  duplicate files are stored only once.
- Switch between light and dark themes, and between Russian and English. You can also drop a custom
  `<lang>.json` override file into the `locales` folder below to edit translations live without
  restarting.
- Print or save a PDF straight from the drawer; printing hides the app panels and switches the
  sheet to white paper, black ink, and the system accent color regardless of theme.

### Importing from [vtmcl](https://trechkalov.com/)

Open the left drawer to import or export `.json` character files, with or without an embedded
portrait. Exports use the `vtmcl` envelope and keep unknown third-party fields untouched.

Imported Dark Ages: Vampire, Hunters Hunted 2, Changeling V20, and Mage V20 files keep their
original preset names when you export them back out, even though they currently open in the V20
editor. See [docs/vtmcl-interop.md](docs/vtmcl-interop.md) for field-level details.

## Where your data lives

Back up this folder to keep your characters, portraits, and custom translations:

- Windows: `%LOCALAPPDATA%\wod-companion-app`
- macOS: `~/Library/Application Support/wod-companion-app`
- Linux: `~/.local/share/wod-companion-app` (or `$XDG_DATA_HOME/wod-companion-app`)

Inside you will find `wod.sqlite` (characters and settings), `media/blobs/` (portraits), and
`locales/` (your language overrides).

## Current limitations

- Dedicated sheet layouts and rules for Dark Ages: Vampire, Hunters Hunted 2, Changeling V20, and
  Mage V20 are not done yet. Those files open with the V20 sheet for now.
- Custom user-defined sheets and cloud sync are not part of `0.1.0`.

## Links and contributing

- Release history: [CHANGELOG.md](CHANGELOG.md)
- Building from source and contributing: [CONTRIBUTING.md](CONTRIBUTING.md)
- Security and reporting bugs: [SECURITY.md](SECURITY.md)
- Code of conduct: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)
- Technical docs: [architecture](docs/architecture.md), [design system](docs/design-system.md),
  [system manifest spec](docs/system-manifest-spec.md), and
  [vtmcl interop](docs/vtmcl-interop.md)

## License

MIT License. See [LICENSE](LICENSE). Copyright (c) 2026 Svyatoslav Pechurkin.
