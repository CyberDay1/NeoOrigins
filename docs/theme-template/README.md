# NeoOrigins UI theme: pack template

Copy this whole folder, rename the placeholders, and you have an addon pack
that re-skins NeoOrigins's selection / info screens without writing any Java.

## Getting this folder

This template lives inside the NeoOrigins repo at `docs/theme-template/`.
GitHub has no "download one subfolder" button, so grab it one of these ways:

- **Whole-repo ZIP**: on the [repo page](https://github.com/CyberDay1/NeoOrigins),
  click **Code → Download ZIP**, unzip, and find this folder under
  `docs/theme-template/`.
- **Just this folder**: paste this README's URL into
  [download-directory.github.io](https://download-directory.github.io/)
  (third-party tool) to get a ZIP of only `docs/theme-template/`.
- **git clone**: `git clone https://github.com/CyberDay1/NeoOrigins.git`,
  then copy `docs/theme-template/` out.
- **Release asset**: from **2.2.0** onward, a ready-to-edit
  `neoorigins-theme-template.zip` is attached to each
  [release](https://github.com/CyberDay1/NeoOrigins/releases); that zip *is*
  this folder, so you can skip the repo entirely.

Once you have the folder, continue below.

## What you get

A combined **resource pack + data pack** that:

- registers a new theme (`<your_ns>:<your_id>`)
- declares it as the active theme via `data/<ns>/neoorigins/active_theme.json`
- ships an optional custom panel PNG and font

Enable the data on the server and the resources on each client.

## Steps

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

## Shipping the pack

Three options:

- **Zip + resourcepacks/ + datapacks/.** Zip this folder so `pack.mcmeta` is at
  the zip root. Copy the zip into both `.minecraft/resourcepacks/` (so the
  textures load) and the world's `datapacks/` (so `active_theme.json`
  applies). Enable in both menus.

- **NeoForge mod jar.** Add a `neoforge.mods.toml` and ship as a normal mod
  jar. Both sides load automatically; no manual enable.

- **NeoOrigins `originpacks/` folder.** Drop the zip in
  `config/originpacks/` and the mod's pack finder picks it up on both sides
  at once. The least friction for end users.

## How the active-theme selection works

The mod scans every loaded pack for `data/<ns>/neoorigins/active_theme.json`.
If exactly one pack declares it, that pack wins. If several namespaces do,
one of them wins and a warning is logged listing the conflict; the winner is
not tied to pack load order, so ship only one declaration. Players can
force a specific theme regardless via `config/neoorigins/client.toml`:

```toml
[ui]
theme_override = "<your_ns>:<your_id>"
```

The override is per-client, useful for solo players.

## Troubleshooting

- **The theme doesn't apply**: check the server log for
  `[theming] active UI theme set by ...`. If that line names your id but the
  screens still show parchment, the resource side didn't load it: your theme
  JSON likely isn't where the mod expects it. An unknown theme id falls back
  to parchment without any log line.
- **Panel still shows parchment**: `panel_background` in the theme JSON
  must be a valid resource location pointing to a PNG that exists in your
  pack. A path that doesn't resolve falls back to the parchment panel, and
  the client log says `[theming] theme <id>: panel_background <path> does
  not exist`.
- **Font didn't change**: Minecraft font reloads are picky. Hit `F3+T`
  after editing the JSON, or rejoin the world.
