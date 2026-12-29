# UI Theming

NeoOrigins lets addon packs reskin the origin selection / info screens
(panel texture, font, text colours, 9-slice insets) without code. As of the
addon-pack rewrite the system is **multi-theme aware**: pack authors register
themes by id, then declare which one is active from inside the pack itself.
A single ZIP or mod JAR can carry both halves. The server needs the data
and each client needs the resources.

## Quickstart: make your own theme

A copy-and-edit template lives in [`docs/theme-template/`](./theme-template).

Use different placeholders for the namespace and the theme name.
For `examplepack:dark_woods`, replace `_replace_` with `examplepack`
and `my_theme` with `dark_woods` in both the paths and the JSON.
Check all three locations together.

| File in your pack | What to set |
|---|---|
| `assets/examplepack/ui_themes/dark_woods.json` | Set `"panel_background": "examplepack:textures/gui/themes/dark_woods/panel.png"`. |
| `data/examplepack/neoorigins/active_theme.json` | Set `"theme": "examplepack:dark_woods"`. |
| `assets/examplepack/textures/gui/themes/dark_woods/panel.png` | Replace the text placeholder with a 256 × 256 PNG. To keep the built-in panel, omit `panel_background` instead. |

The filename determines the registered theme ID. If you rename it later,
update the active descriptor, the panel folder and the texture reference too.
Colours are optional. For a custom font, follow `font/your_font_goes_here.txt`.

Enable both the resource pack on the client and the datapack in the world.
For a clean test, set `theme_override = ""` and `classic_picker_style = false`
in `[ui]` in `config/neoorigins/client.toml`. Reload the resources and run
`/reload` on the server. Open the picker and check the colours and panel.

## Theme discovery

The mod scans every loaded resource pack for files matching:

```
assets/<any_ns>/ui_themes/<id>.json
```

Each file is registered as the theme `<ns>:<id>`. The built-in
`neoorigins:parchment` is always present even when no JSON ships for it, so
themes that omit fields fall through to its defaults.

## Theme selection (which theme is active)

Two layers, applied in order (the first that resolves to a *loaded* theme
wins):

1. **Player override**
   (`config/neoorigins/client.toml`):
   ```toml
   [ui]
   theme_override = "examplepack:dark_woods"
   ```
   Leave empty (the default) to defer to the server.

2. **Datapack-declared theme**. Any pack can ship
   `data/<ns>/neoorigins/active_theme.json`:
   ```json
   { "theme": "examplepack:dark_woods" }
   ```
   The server reads these on world load + each `/reload` and broadcasts the
   selection to every client at login and after each `/reload`. Conflict rule:
   if multiple namespaces each declare an `active_theme.json`, one of them
   wins and a warning is logged listing every contributor. The winner is the
   last entry in the loader's internal map, which is not tied to pack load
   order, so ship only one declaration.

3. Falls back to `neoorigins:parchment` when neither resolves.

An id that names a theme no loaded pack registered is skipped without a log
line (only a malformed `theme_override` id is warned about), so resolution
falls through to the next layer rather than failing.

### The classic-picker accessibility override

`classic_picker_style` under `[ui]` in `config/neoorigins/client.toml`
outranks every layer listed above. Selection itself still runs (a malformed
`theme_override` id is still warned about, and the resolved theme is still
stored), but while the option is `true` the screens read the built-in flat
high-contrast skin (dark navy panels, light text, vanilla font) instead, so
whatever resolved has no visible effect. If a pack's theme appears to do
nothing, check this setting first.

## Theme JSON schema

`assets/<ns>/ui_themes/<id>.json`. All fields optional: missing fields keep
the parchment default. Colours are ARGB hex strings (`"0xFF2A1810"`,
`"#FF2A1810"` or bare hex) or raw ints.

| Field                      | Type             | Default                                              |
|----------------------------|------------------|------------------------------------------------------|
| `panel_background`         | ResourceLocation | `neoorigins:textures/gui/themes/parchment/panel.png` |
| `overlay_color`            | ARGB             | `0xCC060610` (full-screen scrim)                     |
| `name_color`               | ARGB             | `0xFF2A1810` (origin display name)                   |
| `description_color`        | ARGB             | `0xFF3A2410` (body description)                      |
| `power_name_color`         | ARGB             | `0xFF6B3B10`                                         |
| `power_description_color`  | ARGB             | `0xFF4A2A10`                                         |
| `header_color`             | ARGB             | `0xFF2A1810` (section headers)                       |
| `border_color`             | ARGB             | `0xFF6B4A20`                                         |
| `muted_color`              | ARGB             | `0xFF4A2A10` (secondary text)                        |
| `accent_color`             | ARGB             | `0xFFB87328` (bullets, dots)                         |
| `font`                     | ResourceLocation | `neoorigins:parchment`                               |
| `inset_left` / `top` / `right` / `bottom` | int (px) | `12` each                                  |
| `texture_width` / `texture_height`        | int (px) | `256`                                      |
| `flat`                     | bool             | `false`: paint a plain fill + outline instead of the 9-slice panel art; `panel_background` and the `inset_*` / `texture_*` fields are then unused |
| `panel_color`              | ARGB             | `0x00000000`: panel fill, used only when `flat` is true |

A `panel_background` that names a file no loaded pack ships keeps the parchment
panel (and its `inset_*` / `texture_*` values) rather than drawing the
missing-texture checkerboard; the client log names the missing path in a
`[theming]` warning.

For `font`, give your font JSON its own `ttf` provider. On Minecraft 1.21.1 a
font whose providers `reference` another TTF font, such as
`neoorigins:parchment`, can crash the client while fonts load, because both
fonts then share one FreeType face. To keep Newsreader, leave `font` unset.

## Direct resource-pack overrides

You don't *have* to author a new theme; a resource pack can also swap the
parchment texture or font in place:

- **Panel PNG**: drop a file at
  `assets/neoorigins/textures/gui/themes/parchment/panel.png`. 256x256 with a
  12 px 9-slice border, or override the `inset_*` / `texture_*` fields.
- **Font provider**: `assets/neoorigins/font/parchment.json` is a standard
  Minecraft font-provider JSON; replace it to swap in your own TTF.
- **Theme JSON**: `assets/neoorigins/ui_themes/parchment.json`. Same schema
  as above; ships overrides for the built-in theme directly.

The new-theme workflow is preferred (cleaner, doesn't collide with other
packs touching the parchment assets), but the in-place overrides are kept for
small "I just want different colours" packs.

## Bundled font license

`newsreader_regular.ttf` (Newsreader 16pt Regular, static cut) is
redistributed under the SIL Open Font License 1.1.
The licence text ships at `assets/neoorigins/font/ofl.txt`. If you rebundle
the TTF in your own pack you must keep `ofl.txt` alongside it.

Both filenames are lowercase on disk because NeoForge's `PathPackResources`
validator rejects uppercase letters in path segments: the TTF is referenced
by resource id from `parchment.json`, so an uppercase name would not resolve.
