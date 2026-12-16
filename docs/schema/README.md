# NeoOrigins JSON Schemas

Machine-readable schemas for pack JSON. Point your IDE or datapack validator at these to get red squigglies on typos before the pack hits the game.

## Files

| Schema | Apply to |
|---|---|
| `origin_layer.schema.json` | `data/<namespace>/origins/origin_layers/*.json` |
| `origin.schema.json` | `data/<namespace>/origins/origins/*.json` |
| `mob_origin.schema.json` | `data/<namespace>/origins/mob_origins/*.json` |
| `power.schema.json` | `data/<namespace>/origins/powers/*.json` |
| `morph.schema.json` | `data/<namespace>/neoorigins/morphs/*.json` |
| `condition.schema.json` | Referenced internally by `power.schema.json`. No direct file mapping. |
| `action.schema.json` | Referenced internally by `power.schema.json`. No direct file mapping. |

## Wiring up VS Code

`.vscode/settings.json`:

```json
{
  "json.schemas": [
    {
      "fileMatch": ["data/*/origins/powers/*.json"],
      "url": "./docs/schema/power.schema.json"
    },
    {
      "fileMatch": ["data/*/origins/origins/*.json"],
      "url": "./docs/schema/origin.schema.json"
    },
    {
      "fileMatch": ["data/*/origins/mob_origins/*.json"],
      "url": "./docs/schema/mob_origin.schema.json"
    },
    {
      "fileMatch": ["data/*/origins/origin_layers/*.json"],
      "url": "./docs/schema/origin_layer.schema.json"
    },
    {
      "fileMatch": ["data/*/neoorigins/morphs/*.json"],
      "url": "./docs/schema/morph.schema.json"
    }
  ]
}
```

## Wiring up IntelliJ IDEA

1. Settings → Languages & Frameworks → Schemas and DTDs → JSON Schema Mappings
2. Add one mapping per schema file, matching the file patterns above.

## Coverage

The power, action and condition schemas come from the mod's field
descriptions. Some compatibility types have a permissive fallback.
A valid type name alone does not guarantee the loader will use every
field in your file. Keep the nested schemas beside the power schema.

The loader determines what works in game. For a native origin, include
`name` and `description` and list the power IDs in `powers` (use `[]` for
a power-free origin). See [pack format](../PACK_FORMAT.md) and
[test the pack](../guides/testing.md) on the target build.
