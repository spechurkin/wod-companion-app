# Design System: Palettes, Skins, and Accessibility

Two orthogonal attributes control appearance:

- `data-app-theme="light" | "dark"` on the root element and `.app-shell` sets neutral stone/slate
  chrome surfaces, inks, borders, shadows, and status tokens (`--app-danger`, `--app-warning`,
  `--app-info`). Source: `frontend/src/styles/themes/_light.scss` and `_dark.scss`.
- `data-sheet-skin="<skinId>"` on `.app-shell` and `.sheet-canvas` (plus optional
  `data-sheet-variant="autumn"` for Changeling) sets the 3px outer frame, accents, focus ring, sheet
  paper gradient, dot geometry, typography, and `--sheet-print-accent`. Source:
  `frontend/src/styles/skins/_palettes.scss`.

Destructive actions, validation errors, and point overages stay on `--app-danger` (`#9e1929` light,
`#f495a1` dark) across every game line so warnings never blend into green, purple, blue, or orange
system palettes.

## Game-line and era palettes

Only `vtm-v20` and `vtm-revised` have bundled manifests today; the other palettes are already
defined in `_palettes.scss` for upcoming lines and custom sheets.

| Skin ID                                          | System / Era                                | Motif                                               | Light accent | Dark accent | Sheet paper (light) | Dot shape             |
|--------------------------------------------------|---------------------------------------------|-----------------------------------------------------|--------------|-------------|---------------------|-----------------------|
| `vtm-v20`                                        | Vampire: The Masquerade V20                 | Jade-green marble                                   | `#0f5c4d`    | `#72d4be`   | `#f4f8f6`           | Circle                |
| `vtm-revised`                                    | Vampire: The Masquerade Revised             | 90s emerald-slate jade                              | `#1b5852`    | `#76cfc6`   | `#f3f7f6`           | Circle                |
| `mta-v20`                                        | Mage: The Ascension V20                     | Amethyst violet and gold (`#8c6a1f` / `#e6c675`)    | `#5b2d86`    | `#cba6f7`   | `#f8f5fc`           | Diamond               |
| `dtf`                                            | Demon: The Fallen                           | Abyssal sapphire blue                               | `#1d467a`    | `#8fbbf5`   | `#f4f6fb`           | Diamond               |
| `htr`                                            | Hunter: The Reckoning                       | Burnt orange                                        | `#a13e08`    | `#ffb278`   | `#fcf7f2`           | Rounded square        |
| `hh2`                                            | Hunters Hunted 2                            | Dossier kraft and muted rust-orange                 | `#8e4016`    | `#f0ae7f`   | `#f7f2ea`           | Rounded square        |
| `wta-v20`                                        | Werewolf: The Apocalypse                    | Russet umber                                        | `#742c1a`    | `#e89c84`   | `#f8f4f0`           | Circle                |
| `ctd-v20`                                        | Changeling: The Dreaming V20 (default)      | Royal blue and antique gold (`#b08524` / `#e8c468`) | `#1d4c8f`    | `#91b9f7`   | `#f5f7fc`           | Circle                |
| `ctd-v20-autumn` / `data-sheet-variant="autumn"` | Changeling: The Dreaming V20 (Autumn/Unseelie) | Autumn orange and antique gold (`#b08524` / `#e8c468`) | `#9a450e` | `#f7b377` | `#fcf6ee`           | Circle                |
| `mtr`                                            | Mummy: The Resurrection                     | Sandstone yellow and limestone grey                 | `#4f5357`    | `#e3d28f`   | `#f8f5e6`           | Sharp square          |
| `wto-revised` / `wr20`                           | Wraith: The Oblivion                        | Spectral teal                                       | `#005a65`    | `#70cbd6`   | `#f3f8f9`           | Diamond               |
| `da-vampire`                                     | Dark Ages: Vampire                          | Medieval parchment, patinated iron-jade, and bronze | `#265242`    | `#86c9ae`   | `#f4ecda`           | Diamond               |
| `dark-ages`                                      | Dark Ages (general era)                     | Illuminated parchment, sepia iron, and bronze       | `#5c3f26`    | `#dfb080`   | `#f3ecdd`           | Diamond               |
| `victorian`                                      | Victorian Age                               | Gaslight ivory, antique brass, bottle-green velvet  | `#1e4b40`    | `#89cfb8`   | `#f6efe1`           | Circle (double frame) |
| `wild-west`                                      | Wild West                                   | Frontier kraft, terracotta, and weathered leather   | `#7b391a`    | `#e8a076`   | `#f3e8d4`           | Sharp square          |
| `custom`                                         | User custom sheets                          | Neutral slate                                       | `#3c4b5c`    | `#9fb6d1`   | `#f6f7f8`           | Circle                |

Hex values follow book-inspired motifs instead of samples from scanned book covers. `wr20` is an
alias of `wto-revised` at the bottom of `_palettes.scss`.

## Computed contrast check

Running the WCAG 2.x relative luminance check against the token values in `_palettes.scss`,
`_light.scss`, and `_dark.scss` gives:

- Primary text and solid buttons: all 344 checked pairs (`accent`, `ink`, and `muted` against `bg`
  and `bg-end`, `#fff` on `solid`, `accent` on shell surfaces, and shell `--app-danger` /
  `--app-warning` / `--app-info` / `--app-ink-muted` on shell surfaces) pass `>= 4.5:1`. The lowest
  pair is `ctd-v20-autumn` light `accent` (`#9a450e`) on `bg-end` (`#f4e8d8`) at `5.38:1`.
- Shell control borders (`--app-border-control`) pass `>= 3.0:1` across all shell surfaces
  (`3.64:1` to `4.34:1` in light, `3.52:1` to `4.23:1` in dark). `dot-border` and `dot-fill` pass
  `>= 3.0:1` against both `bg` and `bg-end` in all 16 palettes.
- Known non-text border gaps (WCAG 1.4.11): `--sheet-border` drops slightly under `3.0:1` against
  `bg` in 5 entries (`mtr` light `2.89:1`, `da-vampire` dark `2.95:1`, `dark-ages` dark `2.97:1`,
  `custom` light `2.98:1`, `custom` dark `2.92:1`) and against `bg-end` in 11 light palettes
  (`2.59:1` for `mtr` up to `2.98:1` for `htr`).
- Known `secondary` token limitation: in light mode, 10 palettes put `secondary` below `4.5:1` on
  `bg-end` (lowest: `mtr` `2.25:1`, `ctd-v20-autumn` `2.79:1`, `ctd-v20` `2.92:1`). Keep
  `--sheet-accent-secondary` for decorative borders and textures, not readable body text.

These figures come from static token math, not an audited browser/screen-reader conformance test.

## Interaction and accessibility behavior

What the styles and shell components implement today:

- Native buttons, selects, `<summary>`, and form-check labels show `cursor: pointer`; disabled
  controls show `cursor: not-allowed` (`_shell.scss`).
- Interactive controls use `2px solid var(--app-focus-ring)` (shell) or `var(--sheet-accent)`
  (sheet) on `:focus-visible` with `outline-offset: 2px`.
- `TopHeader` renders icon-only drawer toggles with localized `aria-label`, `title`,
  `aria-expanded`, `aria-controls`, and `aria-hidden="true"` SVGs.
- Pressing `Escape` closes the focused drawer on desktop (or the open drawer below `900px`) and
  moves focus back to the header toggle button (`App.tsx`).
- At `<= 900px`, header buttons grow to `44px x 44px` and drawers overlay the canvas behind a
  backdrop. Inside the sheet, `.sheet-grid-3`, `.sheet-columns-3`, and `.vtm-page2-grid` reflow
  with CSS Container Queries (`@container sheet`) so opening side panels does not squash columns.
- Assistant overages (`.assistant-over`) add a dotted underline alongside `--app-danger`, and
  `.assistant-issue` rows render explicit severity tags rather than color alone.
- `@media (prefers-reduced-motion: reduce)` turns off control transitions and hover/active scale
  transforms in `_shell.scss` and `_base-sheet.scss`.
- `@media print` hides shell chrome and forces white paper, black ink, and `--sheet-print-accent`
  rules regardless of the active app theme.

## Adding a palette

1. Add a new entry to `$palettes` in `frontend/src/styles/skins/_palettes.scss`.
2. Run a WCAG luminance check on `ink`, `muted`, `accent`, `solid` (`#fff` foreground),
   `dot-border`, `dot-fill`, and `border` against both `bg` and `bg-end` in light and dark modes.
3. Point the system manifest's `skinId` to the new key. The outer frame and system picker swatch
   read it without component changes.
