# Contributing to NeoOrigins

## Build Requirements

- Java 21 for the `1.21.1` branch, Java 25 for `master` (MC 26.1), `26.2`, `26.3` and `26.4`
- Gradle (wrapper included, so use `./gradlew`)
- NeoForge, resolved automatically at the version each branch pins as `deps.neoforge` in `gradle.properties`

```bash
./gradlew build          # Compile, run the check gate → build/libs/neoorigins-<version>+<mc>.jar
./gradlew runClient      # Launch Minecraft client with the mod
./gradlew runServer      # Launch dedicated server (headless)
```

Deploy for in-game testing:
```
build/libs/neoorigins-<version>+<mc>.jar  →  <curseforge-instance>/mods/
```

---

## Porting compatibility changes

Run the [cross-branch checks](DEVELOPMENT.md#cross-branch-compatibility) before shipping a shared change. Compare the same five candidate revisions and keep the 2.2.48 baselines frozen.

## Updating the documentation

The published guides come from `docs/` on `master`. The web editor comes from `website/` on `1.21.1`. For a change shared by all five [Minecraft versions](docs/guides/upgrade.md#choose-the-right-build), check the branch copies for differences in pack metadata, Java types and loader versions.

- Link a new guide from [Start here](docs/START_HERE.md) and the relevant reference page. Keep existing anchors when renaming sections so older links still work.
- Put filenames outside JSON blocks. Use `json` for valid examples and `text` for sketches with comments or placeholders. State where to insert a partial object.
- Load the example in a test world, use [the testing guide](docs/guides/testing.md) to check its behavior, then repeat after `/reload`. For a compatibility change, also run the [2.2.48 regression checks](DEVELOPMENT.md#regression-checks-against-2248) on the unchanged legacy input.

---

## Adding a New Passive Power Type

1. **Implement the power class** in `power/builtin/`:
   ```java
   public class MyPower extends PowerType<MyPower.Config> {
       public record Config(int someParam, String type) implements PowerConfiguration {
           public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
               Codec.INT.optionalFieldOf("some_param", 5).forGetter(Config::someParam),
               Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type)
           ).apply(inst, Config::new));
       }

       @Override public Codec<Config> codec() { return Config.CODEC; }

       // Override onGranted / onRevoked / onTick as needed
   }
   ```
   For status effects that must reapply continuously, extend `PersistentEffectPower<C>` instead.

2. **Register it** in `power/registry/PowerTypes.java`:
   ```java
   public static final DeferredHolder<PowerType<?>, MyPower> MY_POWER =
       reg("my_power", new MyPower());
   ```
   Place it under the appropriate section comment (`// --- Passive: combat ---`, etc.).

3. **Handle the event** in the appropriate event class under `event/`:
   - Use `ActiveOriginService.forEachOfType(player, MyPower.class, config -> { ... })`
   - Register with `@SubscribeEvent` in the matching `@EventBusSubscriber` class.

4. **Add a power JSON** at `data/neoorigins/origins/powers/<name>.json`:
   ```json
   { "type": "neoorigins:my_power", "some_param": 10 }
   ```

5. **Reference the power** in an origin JSON at `data/neoorigins/origins/origins/<origin>.json`:
   ```json
   { "powers": ["neoorigins:my_power"] }
   ```

6. **Add translations** to `assets/neoorigins/lang/en_us.json`:
   ```json
   {
     "power.neoorigins.my_power.name": "My Power",
     "power.neoorigins.my_power.description": "Does something cool."
   }
   ```

---

## Adding a New Active Power Type

Active powers extend `AbstractActivePower<C>` (located in `power/builtin/base/`).

1. **Implement the power class**:
   ```java
   public class MyActivePower extends AbstractActivePower<MyActivePower.Config> {
       public record Config(int cooldownTicks, String type)
               implements AbstractActivePower.Config {
           public static final Codec<Config> CODEC = RecordCodecBuilder.create(inst -> inst.group(
               Codec.INT.optionalFieldOf("cooldown_ticks", 60).forGetter(Config::cooldownTicks),
               Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type)
           ).apply(inst, Config::new));
       }

       @Override public Codec<Config> codec() { return Config.CODEC; }

       @Override
       protected boolean execute(ServerPlayer player, Config config) {
           // Return true  → cooldown is consumed
           // Return false → cooldown is NOT consumed (nothing happened)
           return true;
       }
   }
   ```

2. **Register, add JSON, and add translations** as described in steps 2–6 above.

`AbstractActivePower` automatically:
- Gates `execute()` behind the cooldown check
- Sets `isActivePower() = true` so the slot system picks it up
- No `@SubscribeEvent` needed for the activation itself — only for passive side-effects (e.g. `onTick`)

---

## Adding a Route A Translation

Route A handles Origins power types by rewriting the JSON before codec parsing.

Edit `compat/OriginsPowerTranslator.java`:

1. Add a `case "origins:my_type":` branch in the `doTranslate()` switch (`translate()` is the wrapper).
2. Build and return a new `JsonObject` with the NeoOrigins `type` and mapped fields.
3. If the translation is lossy, add a `// [LOSSY] reason` comment.
4. Add the type to `SKIP_TYPES` in `OriginsCompatPowerLoader` if Route B should not also attempt it.

```java
case "origins:my_type" -> {
    out.addProperty("type", "neoorigins:equivalent_type");
    out.addProperty("some_field", obj.get("origins_field").getAsInt());
    // [LOSSY] some information from origins_field_2 is not representable
    yield out;
}
```

---

## Adding an Origin

This example gives Reef Diver two powers that ship with NeoOrigins. Save
the following file as `data/mypack/origins/origins/reef_diver.json`.

```json
{
  "name": "Reef Diver",
  "description": "Breathe underwater and move faster through water.",
  "icon": "minecraft:nautilus_shell",
  "impact": "low",
  "powers": [
    "neoorigins:merling_water_breathing",
    "neoorigins:merling_aquatic_speed"
  ]
}
```

For `impact`, choose `none`, `low`, `medium` or `high`.

Add Reef Diver to the shared origin picker in
`data/mypack/origins/origin_layers/origin.json`. If that file already
exists, append `mypack:reef_diver` to its `origins` array.

```json
{ "replace": false, "origins": ["mypack:reef_diver"] }
```

---

## Code Style

- No wildcard imports
- Prefer `var` for local variables where the type is obvious from the right-hand side
- Active power configs must have `cooldown_ticks` as a field and implement `AbstractActivePower.Config`
- Log messages in the compat layer use `[CompatA]` or `[CompatB]` prefix (WARN for unknown types)
- Lossy translations use `// [LOSSY] reason` annotations (grep-able)
