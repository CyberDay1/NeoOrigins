# NeoOrigins datapack editor

The [web editor](https://cyberday1.github.io/NeoOrigins/editor/) lives on the `1.21.1` branch. The [shared documentation](../docs/START_HERE.md) and the editor have separate build steps. GitHub Pages combines both in the workflow on `master`.

See [Edit powers](../docs/guides/editors.md) for Form, Blocks, editable JSON and ZIP import behavior. Vite copies Blockly's media from the installed dependency into the ignored `static/blockly-media/` directory for local development and deployment.

## Local dev

Use Node.js 20 to match the editor workflow. From this directory, install the locked dependencies and start Vite.

```sh
npm ci
npm run dev
```

Open the address printed by Vite. The development server serves the editor at `/`. Production builds use `/NeoOrigins/editor/`.

## Local build

```sh
npm run check:editor
npm run build
npm run preview
```

The checks cover Svelte diagnostics, catalog drift, schema parsing, field defaults, datapack import and export, mob origins, templates, block states and bar styles. Run `npm run check:recovery` separately to exercise import confirmation, storage failure, recovery and navigation for both editors. Their existing storage keys now hold the current draft and one previous snapshot in a single write. Older entries containing only a current draft still load.

The static build goes into `build/`. Use the production path above when previewing.

Before publishing, try the [round-trip checklist](../docs/guides/testing.md#editor-round-trip)
in the production preview. Check a class with a tier-only power file, then switch
a mob draft between 1.21.1 and 26.x. Confirm the downloaded ZIP contains the
expected files and uses the selected version's spawn reasons.

## Schemas

The shared editor uses the `1.21.1` schemas for every Minecraft version. Check the parser in the target branch before relying on a field from the editor.

Run `./gradlew generatePowerSchema generateActionConditionSchema` at the repository root after a parser change. Copy the generated JSON from [docs/schema](../docs/schema) into [static/schemas](static/schemas) and commit both sets together. Run `./gradlew schemaDriftVerify` to compare them with the registries. Refresh generated catalogs in `website/` with `npm run gen:powers` and `npm run gen:templates` when their inputs change.

For import or export changes, open a copy of an existing pack, make one edit, export it and inspect the files. Check namespaces, power IDs, layer entries and the [metadata for the target Minecraft version](../docs/guides/upgrade.md#world-datapack-metadata). Load the exported pack using the [in-game checklist](../docs/guides/testing.md).

## Deploy

The [editor workflow](../.github/workflows/editor-pages.yml) checks the editor and sends a rebuild request to `master` when `PAGES_DISPATCH_TOKEN` is configured. Without it, a maintainer can run the combined Pages workflow on `master` manually. That workflow builds the Jekyll site and adds the editor under `/editor/`.
