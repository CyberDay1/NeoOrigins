# NeoOrigins Java API

For mods that want to integrate with NeoOrigins: check if a player has a
particular power, listen for origin changes, register a custom power type,
or exempt summoned minions from their own logic.

> Pack authors: this doc isn't for you. See [API.md](API.md) for the
> datapack-facing reference.

---

## Stability contract

The public Java API follows semantic versioning. Patch releases preserve the API surface. Minor releases can add members while keeping existing signatures. Breaking changes belong in a major release, with deprecations honored for at least one minor cycle beforehand.

For **3.0.4**, the compatibility baseline is the public `com.cyberday1.neoorigins.api` surface from **2.2.48 on the same Minecraft line**. Keep an existing addon binary for the first test. Confirm that the loader accepts its dependency range, then check the behavior of its registrations in a copied world.

| Check | What it establishes |
|---|---|
| [Minecraft and NeoForge versions](guides/upgrade.md#choose-the-right-build) | The mod and addon target the same game and loader line. |
| [Dependency range](#moving-a-2x-addon-to-30) | NeoForge can consider the intended NeoOrigins version. |
| Public Java signatures | Existing compiled references to API classes, fields and methods can resolve. |
| [Integration example](#running-the-addon-integration-example) | A fixture compiled against an older build can register content, exercise grants and survive a reload. |

Types under `service/`, `event/`, `power/builtin/`, `compat/`, `mixin/`,
`network/` are **internal**. They can change between patch releases. Don't
import them from your mod. A few samples below still name internal classes
(`SummonMinionPower` and `TameMobPower` from `power/builtin/`, `GeckoLibCompat`
from `compat/`); treat those references as internal too.

If an integration you need isn't available through `api/`, open an issue.
We'll promote the internal method to API rather than ask you to import a
service class directly.

---

## Dependency setup

`build.gradle`:

```gradle
repositories {
    maven { url "https://api.modrinth.com/maven" }
}

dependencies {
    // Example for Minecraft 1.21.1. Use the oldest release your addon supports on this line.
    compileOnly "maven.modrinth:neo-origins:v2.2.48+1.21.1"
}
```

> **Version format:** Modrinth Maven uses the exact version string from the
> [releases page](https://modrinth.com/mod/neo-origins/versions).
> The format is `v{version}+{mc_version}`, where `{mc_version}` is `1.21.1`,
> `26.1`, `26.2`, `26.3` or `26.4` (e.g. `v2.2.48+1.21.1`).

This page uses the Minecraft 1.21.1 dependency in the example. Match the suffix to your game. In Java examples, use `net.minecraft.resources.ResourceLocation` on 1.21.1 and `net.minecraft.resources.Identifier` on 26.x.

In `META-INF/neoforge.mods.toml`, replace `your_mod` with your addon's mod ID.

```toml
[[dependencies.your_mod]]
    modId = "neoorigins"
    type = "required"   # use "optional" for an integration that can run without NeoOrigins
    versionRange = "[2.2.48,3.1.0)"  # Example for an addon tested on 2.2.48 and 3.0.x
    ordering = "AFTER"
    side = "BOTH"
```

Choose the minimum version that supplies every API your addon uses. Keep an
older lower bound if you still support those releases. Use `required` if the
addon depends on NeoOrigins. For an optional integration, check
`ModList.get().isLoaded("neoorigins")` before calling its API.

### Scan addon ranges

**Standalone scanner.** Extract the entire `NeoOrigins-Addon-Scanner.zip` into a separate folder, keeping `lib/` next to the scanner jar. Run from that folder with Java 21 or newer. The default target is the NeoOrigins version the scanner was built with. Set the optional final argument to check another version.

```sh
java -jar NeoOrigins-Addon-Scanner.jar "/path/to/instance/mods" 3.0.4
```

Build the archive with `./gradlew addonScannerZip` in a source checkout. The result is in `build/distributions/`. The scanner accepts a single jar or ZIP and checks top-level archives in a directory.

**Gradle check.** Run this read-only check from a NeoOrigins source checkout. Point `addonPath` at the full `mods` directory so the scanner can check whether another mod requires an addon's ID. It reads jars directly in that folder. A single jar also works, with no information about its neighbors. Quote the entire property when the path contains spaces.

```sh
./gradlew checkAddonRanges "-PaddonPath=/path/to/instance/mods" -PaddonTarget=3.0.4
```

On Windows use `.\gradlew.bat`. Without an override the Gradle check uses `mod_version`. Run with `-PaddonTarget=2.2.48` to compare. The scanner reads archive entries and top-level `META-INF/neoforge.mods.toml` metadata without loading, editing or moving the inspected jars.

**Range results** use Maven version ranges and apply when NeoForge loads the jar from `mods/`.

- `ALLOWS` means this NeoOrigins range accepts the proposed version. Check the printed Minecraft range, side, loader and remaining dependencies separately.
- `BLOCKS` means a required or present optional dependency rejects the version, or an incompatible range matches it. A restriction can apply only to a particular side.
- `WARNS` is a matching discouraged range. `REVIEW` means metadata needs inspection. Blockers and review items fail the task after all jars are scanned.

**Placement advice** applies to the whole jar. A jar with recognized Origins data can receive advice even without a NeoOrigins range. Unrelated jars are omitted. A placement review is advisory and does not change the range check's exit status. A `BLOCKS` result still fails the task when the same jar is a move candidate.

```text
BLOCKS old-pack.jar old_pack BOTH required [2.0.0,3.0.0) (Minecraft [1.21.1])
CAN MOVE to config/originpacks/ | old-pack.jar | recognized pack data, no loader code detected
KEEP in mods/ | flight.jar | requires loader support for example/Flight.class
```

The scanner looks for [supported data paths](PACK_FORMAT.md#directory-layout), compiled classes, embedded jars, native libraries and loader hooks. It also checks required dependencies across the scanned NeoForge descriptors. It reads top-level power definitions and checks for virtual Apoli loot references. It skips nested archives and cannot resolve the live registry or local dependency overrides.

| Output | What to check |
|---|---|
| `CHECK DATA` | The scanner calls out the [Classes Ex counter](COMPATIBILITY.md#classes-ex-gladiator-counter) that 3.0.1 can repair in memory. Otherwise a power file is malformed, exceeds the inspection limits of 1 MiB per file or 32 MiB per archive, or uses a [virtual loot reference](COMPATIBILITY.md#replacing-loot-tables) that needs a matching power. |
| `CHECK PROVIDERS` | Confirm which mod registers the listed custom power types. |
| `TAIL STYLE` | Keep compatible Mermod code in `mods/` and verify the [client renderer](COMPATIBILITY.md#mermod-tail-styles). |
| `REQUIRED MODS` | These are declared gates. The scanner cannot determine whether a mod is active. |
| `PATHS`, `OVERLAP` | The same ID may have multiple sources. Check [runtime priority](COMPATIBILITY.md#reading-the-reload-report). |
| `DUPLICATE` | A file with the same name exists in both `mods/` and `config/originpacks/`. Compare the two before changing anything. |

A successful range check can still show placement or content warnings. Test the pack in a copy of the world.

Follow the [placement checklist](guides/upgrade.md#can-i-move-an-addon-to-the-compatibility-folder) before moving anything. For a restrictive upper bound on a code addon, see the [temporary test procedure](guides/upgrade.md#try-a-single-blocked-addon-on-a-copy).

### Moving a 2.x addon to 3.0

The old example range `[2.0.0,3.0.0)` excludes **every 3.0 release**, including
3.0.1. NeoForge checks this before your integration runs. An unchanged Java
API cannot override that limit.

1. Check the NeoOrigins dependency in the **built addon's** `META-INF/neoforge.mods.toml`.
   If its range already includes the target version, leave it alone.
2. Test against the same Minecraft and NeoForge line you ship. If the range
   blocks testing, widen it in a test build while keeping the same compiled
   addon classes. Only publish a wider range after verifying both versions.
3. Load an existing world **from a copy**. Exercise your registrations, grant
   and revoke a power, run `/reload`, then reconnect and check the saved state.
   Include a dedicated server when your addon supports multiplayer.

In development builds, inspect the version that NeoForge actually reports. A checkout reporting `2.2.48` only tests the loader range for that version.

In local server tests with the mod reporting `3.0.1`, the same 2.2.48-compiled fixture failed to load with `[2.0.0,3.0.0)` and passed with `[2.2.48,3.1.0)` on all five Minecraft lines. This result covers the fixture’s API calls and dependency declaration. Repeat the check with your addon and the packaged release.

For a runtime grant, record both the power ID and its source. Grant the same power from a second source, revoke the first and verify that the power stays active. Revoke the last source and verify cleanup. See [runtime ownership](#granting-powers-at-runtime) for layer changes and persistent grants.

The project's `AddonApiCompatibilityTest` checks compiled classes, fields and
method descriptors in `com.cyberday1.neoorigins.api` against this lane's 2.2.48
baseline. It also flags new abstract methods on existing types. It cannot
check an addon's dependency declaration, mixin targets or runtime behavior.
For a worked integration see [the addon example](#running-the-addon-integration-example).

---

## Entry point: `NeoOriginsAPI`

The preferred way to call into NeoOrigins.

```java
import com.cyberday1.neoorigins.api.NeoOriginsAPI;

// Does any active power on this player emit the "enhanced_vision" capability tag?
if (NeoOriginsAPI.hasCapability(player, "enhanced_vision")) { ... }

// Exempt our own damage code from hitting tracked minions of their owner:
if (NeoOriginsAPI.isMinionOf(targetEntity, sourcePlayer)) return;

// Iterate all SummonMinionPower configs on the player:
NeoOriginsAPI.forEachOfType(player, SummonMinionPower.class, cfg -> {
    int maxCount = cfg.maxCount();
    // ...
});
```

Full method list:

| Method | Purpose |
|---|---|
| `powers(player)` | All active power holders. |
| `has(player, PowerClass, filter)` | True if player has at least one matching power. |
| `forEachOfType(player, PowerClass, visitor)` | Iterate configs of the given type. |
| `hasCapability(player, tag)` | True if the capability tag is emitted (shared vocabulary with client-side effect layers). Tags are emitted by specific power types, e.g. `enhanced_vision`, `wall_climb`, `walk_on_water`; there is no `water_breathing` tag. |
| `summonerOf(entity)` | Reverse-lookup a summoned minion's owner. |
| `isMinionOf(entity, summoner)` | Cheap check: is this entity summoner's minion? |
| `isAnyMinion(entity)` | Is this entity anyone's tracked minion? Falls back to a scan of tracked minions when the entity carries no minion marker. |
| `getOrigin(player, layer)` | The player's origin on a layer, as an `Optional`. Empty if the layer holds none. |
| `getOrigins(player)` | Every layer the player holds an origin on, mapped to that origin. Unmodifiable copy. |
| `setOrigin(player, layer, origin)` | Change the player's origin on a layer. Returns a `SetOriginResult`. See [Changing a player's origin](#changing-a-players-origin). |
| `clearOrigin(player, layer)` | Empty one layer, revoking only that layer's powers. Returns `false` if it held nothing. |
| `grantPower(player, power, source[, layer])` | Grant a power by id on behalf of your mod, optionally tied to a layer. Returns a `GrantPowerResult`. See [Granting powers at runtime](#granting-powers-at-runtime). |
| `revokePower(player, power, source)` | End your mod's grant of one power. |
| `revokePowers(player, source[, filter])` | End all of your mod's grants, or those whose power matches a `Predicate<PowerHolder<?>>`. |
| `grantedPowers(player, source)` | The power ids your mod currently grants the player. |
| `hasPower(player, power)` | True if the player holds the power from any origin, command, global set or API grant. |
| `registerPower(id, type, config, display[, options])` | Register a power built in code rather than JSON, optionally with a condition gate and toggle upkeep. See [Powers registered in code](#powers-registered-in-code). |
| `registerPowerFromJson(id, type, config, display[, options])` | Register a code power whose config is the JSON a datapack power file would hold. |
| `parseCondition(json, contextId)` | Parse a NeoOrigins entity condition into a `Predicate<ServerPlayer>`. See [Conditions in your own code](#conditions-in-your-own-code). |
| `conditionCodec()` | A `Codec` for a condition field in your own power config. |
| `registerEntityCondition(id, codec, predicate)` | Register a player-targeted entity condition in your own namespace. See [Registering your own entity conditions](#registering-your-own-entity-conditions). |
| `parseAction(json, contextId)` | Parse a NeoOrigins entity action into a `Consumer<ServerPlayer>`. See [Actions in your own code](#actions-in-your-own-code). |
| `actionCodec()` | A `Codec` for an action field in your own power config. |
| `getResource(player, resource)` | A resource's current value as an `OptionalInt`, empty if the player doesn't have it. See [Resource values](#resource-values). |
| `hasResource(player, resource)` | True if the player has the resource. |
| `changeResource(player, resource, delta)` | Add to a resource, or take away with a negative delta, within the bar's min and max. |
| `setResource(player, resource, value)` | Set a resource's value directly. |
| `spendResource(player, resource, amount)` | Returns `true` for a full debit or a zero cost. A negative cost, insufficient spendable balance or a refused write returns `false`. |
| `registerResourceBacking(id, backing)` | Register an external pool that resource bars can name with `"backing"`. See [Resource backings](#resource-backings). |
| `registerResourceBacking(id, factory)` | Register a backing built once per bar from that bar's declared `min`, `max` and `start_value`. |

Call these on the logical server: the player-facing methods take a
`ServerPlayer` and read server-side state.

---

## Changing a player's origin

```java
SetOriginResult result = NeoOriginsAPI.setOrigin(player,
    ResourceLocation.fromNamespaceAndPath("neoorigins", "origin"),
    ResourceLocation.fromNamespaceAndPath("mypack", "archmage"));
```

`setOrigin` changes an origin the same way the game does: it revokes the old
origin's powers on that layer only, grants the new one's, updates unique-origin
claims and syncs the client. It fires `OriginChangedEvent`, so a listener can
cancel the change or redirect it to another origin.

| Result | Meaning |
|---|---|
| `SUCCESS` | The layer now holds the origin (or the origin a listener redirected to). |
| `UNCHANGED` | The layer already held that origin. |
| `UNKNOWN_LAYER` / `UNKNOWN_ORIGIN` | The id isn't loaded. |
| `CLAIMED` | The layer is unique and another player holds that origin. |
| `CANCELLED` | An `OriginChangedEvent` listener cancelled it. |

- It doesn't check the layer's own origin list or conditions, so it can assign
  any loaded origin, the same as `/neoorigins set`.
- It doesn't ask the player to confirm, open the picker or change the evolution
  tier.
- `clearOrigin(player, layer)` empties one layer and revokes only its powers.
  Other layers, powers granted by `/power grant` or the `grant_power` action,
  and API grants not tied to that layer are kept. It fires no event.
- `OriginChangedEvent` fires when an origin is set by the picker,
  `/neoorigins set`, an advancement upgrade, random assignment, auto-human or this
  API. `/neoorigins set`, random assignment and auto-human ignore a listener's
  cancel or redirect. Emptying a layer fires nothing.
- An advancement upgrade into a unique origin another player holds doesn't
  happen.

---

## Granting powers at runtime

```java
ResourceLocation source = ResourceLocation.fromNamespaceAndPath("mymod", "quest_reward");
GrantPowerResult result = NeoOriginsAPI.grantPower(player,
    ResourceLocation.fromNamespaceAndPath("mypack", "fire_immunity"), source);
// later
NeoOriginsAPI.revokePower(player, ResourceLocation.fromNamespaceAndPath("mypack", "fire_immunity"), source);
```

A granted power behaves exactly like one from an origin: its effects, toggles,
upkeep, resource bar, keybind slot and client display all work. `source` is an
id in your mod's namespace. Each mod's grants are kept apart, so a power that
two sources grant stays until both revoke it, and no other mod, `/power revoke`
or `revoke_power` action can remove yours.

[Power commands](COMMANDS.md#power-commands-for-datapacks), actions and global
sets share a single dynamic grant per power. For example, if your addon grants
a power and a datapack then grants it too, the effect applies once. Revoking
your addon's grant leaves the effect in place. The datapack can then remove
its grant to end the effect, provided no origin or other addon still holds it.

| Result | Meaning |
|---|---|
| `GRANTED` | The source now grants the power. |
| `UPDATED` | The source already granted it; its layer moved to the one given. |
| `ALREADY_GRANTED` | The source already granted it on that layer. Nothing changed. |
| `UNKNOWN_POWER` | No power with that id is loaded. Nothing was stored. |

How long a grant lasts:

- It is saved with the player, so it survives relog, death and a server restart.
- `grantPower(player, power, source, layer)` ties it to a layer. It ends when
  that layer's origin changes, is cleared or is reset. If the layer holds no
  origin yet, it ends at the layer's next change.
- A grant with no layer lasts until revoked, including through a full
  `/neoorigins reset`.
- If a datapack reload removes the power, the grant is kept but does nothing,
  and it works again if the power comes back.
- Granting a power the player already has from an origin doesn't apply it
  twice. Changing away from that origin leaves it in place while the grant holds.
- A `multiple` power id grants all its sub-powers.
- The origin info screen lists it with the player's origin on the grant's
  layer, or with their main origin when the grant names no layer or a layer
  they have no origin on. Powers no origin gives that come from elsewhere
  (`/power grant`, the `grant_power` action, global powers) get an Other Powers
  tab. A power with `"hidden": true`, or a code power whose `PowerDisplay` is
  hidden, is not listed.

`revokePowers(player, source, filter)` only ever looks at the given source's
grants, so a filter like `holder -> holder.type() instanceof MyPowerType` can't
remove origin powers or another mod's grants.

---

## Powers registered in code

To grant a power that has no JSON, register it once with an id, then grant it
by that id:

```java
// In your mod's constructor or FMLCommonSetupEvent, on every launch:
NeoOriginsAPI.registerPower(
    ResourceLocation.fromNamespaceAndPath("mymod", "stone_skin"),
    MyPowerTypes.STONE_SKIN.get(),
    new StoneSkinConfig(4.0),
    PowerDisplay.of(Component.literal("Stone Skin"), Component.literal("Take less damage.")));

// Whenever needed:
NeoOriginsAPI.grantPower(player, ResourceLocation.fromNamespaceAndPath("mymod", "stone_skin"), source);
```

This is how to add a power from a `PowerType` and a configuration at runtime:
grants are saved by id, so the id has to resolve again after a relog or restart.

- The type must be registered in the `neoorigins:power_type` registry (see
  [Custom power types](#custom-power-types)), or be a built-in type.
- A registered power works like a datapack one: origins can list it, it syncs
  to clients with its `PowerDisplay` name, description and hidden flag, and a
  datapack reload doesn't drop it.
- Registering the same id twice throws `IllegalStateException`. A datapack
  power with the same id overrides the registered one, with a warning, so pack
  authors can still replace it. Players already holding it switch to the
  datapack version at that reload.
- A resource or variable power stores its value under the power's own id,
  whatever `powerId` the config you pass carries.

### Condition gate, upkeep and toggle messages

Pass a `CodePowerOptions` to set what a JSON power gets from `power_condition`,
`power_condition_mode`, the toggle upkeep fields and `toggle_messages`:

```java
NeoOriginsAPI.registerPower(id, type, config, display,
    CodePowerOptions.builder()
        .condition(player -> player.isUnderWater())   // only works underwater
        .hungerCost(1)                                // toggle upkeep while on
        .upkeepInterval(40)
        .toggleMessages(false)
        .build());
```

- `condition(predicate)` defaults to `ALLOW`: the power only works while the
  predicate is true. `condition(predicate, ConditionMode.DENY)` blocks it while
  true instead, which is what a JSON `power_condition` does by default. The gate
  covers the same hooks as `power_condition`: `onTick`, activation, `onHit`,
  `onKill`, and the power queries on `NeoOriginsAPI`.
- The predicate can be a lambda or a condition from `parseCondition`.
- `hungerCost`, `resourceCost(resource, amount)`, `upkeepInterval` (default 20)
  and `upkeepCondition` are the toggle upkeep fields. Types with no toggle ignore
  them, with a warning.
- These settings survive `/reload`. A datapack power with the same id uses its
  own settings while it overrides the registered one.

### Config from JSON

`registerPowerFromJson(id, type, config, display[, options])` takes the config
as the JSON a datapack power file would hold, without `name` and `description`,
and decodes it the same way: the power's id is injected (resource bars and the
other types keyed by their own id need it), the upkeep fields and
`toggle_messages` are read, and `power_condition` / `power_condition_mode` gate
the power with the datapack default of `DENY`. Anything set in `options`
replaces the matching JSON fields. JSON that doesn't decode throws
`IllegalArgumentException`.

```java
NeoOriginsAPI.registerPowerFromJson(
    ResourceLocation.fromNamespaceAndPath("mymod", "focus"),
    resourceType, // neoorigins:resource, looked up in the neoorigins:power_type registry
    JsonParser.parseString("{\"max\": 50, \"hud_render\": {\"label\": \"Focus\"}}").getAsJsonObject(),
    PowerDisplay.of(Component.literal("Focus"), Component.literal("A focus bar.")));
```

### Conditions in your own code

`parseCondition(json, contextId)` turns the JSON of any NeoOrigins entity
condition into a `Predicate<ServerPlayer>`:

```java
Predicate<ServerPlayer> submerged = NeoOriginsAPI.parseCondition(
    JsonParser.parseString("{\"type\": \"neoorigins:submerged_in\", \"fluid\": \"minecraft:water\"}").getAsJsonObject(),
    "mymod:stone_skin");
```

Use a string `type` and a boolean `inverted`. Unsupported types, invalid
addon configs and malformed groups fail closed. Inverting a malformed rule
or wrapping it in `not` still gives a predicate that returns `false`.

`conditionCodec()` lets pack authors set conditions inside your own power
type's config:

```java
public record StoneSkinConfig(double armor, Predicate<ServerPlayer> condition) implements PowerConfiguration {
    public static final Codec<StoneSkinConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.DOUBLE.fieldOf("armor").forGetter(StoneSkinConfig::armor),
        NeoOriginsAPI.conditionCodec().optionalFieldOf("condition", p -> true).forGetter(StoneSkinConfig::condition)
    ).apply(i, StoneSkinConfig::new));
}
```

- The field takes a condition object, or an array of them that must all pass.
- An unknown or malformed condition evaluates false and is logged with its
  context: the `contextId` you pass, or the power being loaded when the codec
  decodes a datapack power.
- Only conditions decoded from JSON can be encoded back; encoding a lambda is a
  codec error.

### Actions in your own code

`parseAction(json, contextId)` turns the JSON of any NeoOrigins entity action
into a `Consumer<ServerPlayer>`:

```java
Consumer<ServerPlayer> burst = NeoOriginsAPI.parseAction(
    JsonParser.parseString("{\"type\": \"neoorigins:heal\", \"amount\": 4}").getAsJsonObject(),
    "mymod:second_wind");
burst.accept(player);
```

`actionCodec()` lets pack authors set actions inside your own power type's
config:

```java
public record SecondWindConfig(int cooldown, Consumer<ServerPlayer> action) implements PowerConfiguration {
    public static final Codec<SecondWindConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.INT.fieldOf("cooldown").forGetter(SecondWindConfig::cooldown),
        NeoOriginsAPI.actionCodec().optionalFieldOf("action", p -> {}).forGetter(SecondWindConfig::action)
    ).apply(i, SecondWindConfig::new));
}
```

- The field takes an action object, or an array of them that run in order.
- An unknown or malformed action does nothing and is logged with its context:
  the `contextId` you pass, or the power being loaded when the codec decodes a
  datapack power.
- Only actions decoded from JSON can be encoded back; encoding a lambda is a
  codec error.
- Run actions on the server thread.

Some actions read the event that triggered them: the `*_attacker` actions,
`target_action`, `add_to_set` and the other target actions, `cancel_event`, and
the block actions such as `strip` and `grow`. Run from your own code, outside a
NeoOrigins event, these find no event and do nothing. Actions with a fallback
use it instead: `set_block`, `execute_command` and the spawn actions act at the
player, `offset` runs its inner action unshifted, and `tame_target` tames the
mob the player is looking at. A `raycast` still hands its hit to the actions
inside it. Actions name the power whose state they change (`"power": "..."`),
so they work the same from your code.

---

### Registering your own entity actions

Call `registerEntityAction` once from your mod constructor or common setup, before
datapacks load, on both physical sides. Use your own namespace. The codec reads
the entire action object; the handler receives the player and decoded config on
the server thread. For example:

```java
NeoOriginsAPI.registerEntityAction(
    ResourceLocation.fromNamespaceAndPath("mymod", "add_fall_distance"),
    Codec.FLOAT.fieldOf("amount").codec(),
    (player, amount) -> player.fallDistance += amount);
```

Pack authors can then use
`{"type":"mymod:add_fall_distance","amount":2}` in an `entity_action`,
including inside `and`, `if_else` and `delay`. `parseAction` and `actionCodec`
resolve it too, and codec encoding keeps its original JSON. Exact registered IDs
win over the legacy namespace fallback, so `mymod:heal` can have its own meaning.
Malformed configs are logged and do nothing; they never fall back to a different
action. Duplicate registrations and reserved Minecraft/NeoOrigins/Origins-family
namespaces are rejected. Registrations survive `/reload`.

This API targets players. It does not turn a player handler into a mob, block,
item or bientity handler. Register on the client too for the in-game action picker;
custom fields are authored in JSON and preserved when an existing form is edited.
The static web editor cannot discover an installed mod's action fields.

### Registering your own entity conditions

`registerEntityCondition` is the condition counterpart. Register once, at the
same point and on both sides. The codec reads the entire condition object; the
predicate receives the player and decoded config on the server thread:

```java
NeoOriginsAPI.registerEntityCondition(
    ResourceLocation.fromNamespaceAndPath("mymod", "falling_at_least"),
    Codec.FLOAT.fieldOf("distance").codec(),
    (player, distance) -> player.fallDistance >= distance);
```

Pack authors can then write
`{"type":"mymod:falling_at_least","distance":3}` anywhere an entity condition
goes, including inside `and`, `or` and `if_else`. `inverted` works as on every
other condition. `parseCondition` and `conditionCodec` resolve it too. Exact
registered IDs win over the legacy namespace fallback. A malformed config is
logged and evaluates to false even when inverted. It never falls back to a
built-in. Duplicate IDs and the reserved namespaces are rejected, and
registrations survive `/reload`. Register on the client too for the in-game
condition picker.

### Powers inside a custom power

`NeoOriginsAPI.powerCodec("child")` gives a custom config an embedded power field.
The field accepts either a full power object or a string naming a loaded power:

```java
public record Config(EmbeddedPower child) implements PowerConfiguration {
    public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
        NeoOriginsAPI.powerCodec("child").fieldOf("child").forGetter(Config::child)
    ).apply(i, Config::new));
}
```

```json
{
  "type": "mymod:wrapper",
  "child": {
    "type": "neoorigins:active_ability",
    "cooldown_ticks": 20,
    "entity_action": {"type": "neoorigins:heal", "amount": 2}
  }
}
```

Alternatively, `"child": "mypack:healing"` refers to that named definition.
Named references resolve after loading, so file order does not matter. Missing
references and cycles disable the dependent powers with a log message. An inline
child uses its parent's namespace and the path `parent/_embedded/child`. That path
segment is reserved for generated definitions. Use a distinct, stable slot key for
each field, containing only lowercase letters, digits, underscores, dots or hyphens.
Do not put a single slot codec in a list: duplicate slots are rejected. Nested
inline powers are supported up to 32 levels. Inline objects use registered power
codecs and the legacy translations that resolve to them. For a legacy Origins
type handled only by the compatibility loader, load it as a standalone power
and reference its ID. A `multiple` bundle is not a single power holder; reference
its individual loaded child powers.

The child is a definition, not an automatic grant. The custom power author decides
how it operates. For a wrapper that activates its child, explicitly forward:

```java
@Override
public void onActivated(ServerPlayer player, Config config) {
    config.child().holder().onActivated(player);
}
```

`holder()` also exposes grant, revoke, tick, login, respawn, hit and kill hooks.
Forward the hooks the child's type needs, including cleanup. The ordinary
`PowerHolder` condition and suppression gates still apply. Forwarding hooks alone
does not put the child in the player's active power indexes, hotkey slots or HUD;
types that depend on those services should receive a normal grant instead:

```java
NeoOriginsAPI.grantPower(player, config.child().id(),
    ResourceLocation.fromNamespaceAndPath("mymod", "reward"));
```

Choose lifecycle forwarding **or** a normal grant for a given child/player.
Do not manually tick or apply effects for a child already managed by a normal
grant. A normal grant receives all the usual lifecycle dispatch, display, resource,
cooldown and persistence behavior. It is source-owned, can be tied to a layer,
and persists independently of the parent being held. To tie it to the parent's
ownership, explicitly grant it under a parent-specific source in `onGranted` and
revoke that source in `onRevoked`. Sharing a named child means sharing its state;
separate inline slots produce separate IDs and state.

For code-defined parents with embedded fields, use `registerPowerFromJson` so the
loader has the parent's ID while decoding. Ordinary codec probes, including editor
validation, preserve inline JSON without registering anything; their inline handles
cannot be executed until loaded with a parent ID. Do not cache `holder()` across
reloads. Resolve it when forwarding a hook: the API uses the old definition during
reload revocation, then the new one. Changes to a referenced child also reconcile
its held parent. A removed child definition revokes its old effects; a saved grant
still naming that ID is dormant until a valid definition returns.

### Running the addon integration example

`src/apiSmoke` contains a complete addon using both APIs, including its mod
metadata and power JSON. It is excluded from release JARs. To run it, accept
Minecraft's server EULA in `runs/api-smoke/eula.txt`, then run:

```sh
./gradlew -PapiSmoke runApiSmoke
```

To exercise binary compatibility, compile the same addon against the old
release and run it with this checkout. Build 2.2.48 with `./gradlew classes`
in a separate checkout of the same Minecraft line. Point the optional argument
at that checkout's compiled classes. The server still uses this checkout's mod.

```sh
./gradlew -PapiSmoke "-PapiSmokeBaseline=/path/to/old/build/classes/java/main" runApiSmoke
```

Use `apiSmokeClasses` in place of `runApiSmoke` for a compile-only check.

The task starts a dedicated server on localhost with a temporary port and its
own world under `runs/api-smoke`. A NeoForge fake player exercises addon
registration, datapack decoding and action dispatch. A resource reload
changes the attribute modifier on a child power. Since the fake player has
no online connection, the test explicitly reconciles the old and new
definitions after the reload.

The addon and a legacy `origins:grant_power` action then grant the same parent
power. The test removes the grants in both orders and checks that the child
modifier stays applied exactly once until the last grant ends.

After reload, the addon also grants two old-format powers from the short
`powers/` folder. The nested kill handler checks an addon condition alongside
an inverted Origins condition. One kill runs two addon actions in order.
A second kill with a different fall distance selects the fallback. Revoking
the powers must stop both the jump and kill handlers.

The server writes `result.txt` and stops. A missing or failed result fails
the Gradle task. Test the client UI and network connection separately.

## Resource values

A power can read and change any resource the player has: a
`neoorigins:resource` bar, a `neoorigins:variable` or an Apoli resource. Name
it by its power's id, as `/resource get` does: `mypack:mana`, or
`mypack:parent_subkey` for a sub-power of a `multiple`.

```java
ResourceLocation mana = ResourceLocation.fromNamespaceAndPath("mypack", "mana");
int value = NeoOriginsAPI.getResource(player, mana).orElse(0);
if (NeoOriginsAPI.spendResource(player, mana, 5)) {
    // the player had at least 5 and paid it
}
NeoOriginsAPI.changeResource(player, mana, 2);
```

To let pack authors drive a value from a resource, give your config an
optional field holding the resource's id and read it when the power acts:

```java
public record FuryConfig(float amount, Optional<ResourceLocation> resource) implements PowerConfiguration {
    public static final Codec<FuryConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.FLOAT.optionalFieldOf("amount", 2f).forGetter(FuryConfig::amount),
        ResourceLocation.CODEC.optionalFieldOf("resource").forGetter(FuryConfig::resource)
    ).apply(i, FuryConfig::new));
}

// The resource's value when one is named, the fixed amount otherwise.
float amount = config.resource()
    .map(id -> (float) NeoOriginsAPI.getResource(player, id).orElse(0))
    .orElse(config.amount());
```

- `getResource` is empty when the player doesn't have the resource, so a
  missing one never reads as an empty bar.
- `changeResource` keeps the value within the bar's `min` and `max`, or a
  variable's declared bounds, as the `change_resource` action does.
- `setResource` sets the value without clamping, as `set_resource` does.
- For a purchase, check the result of `spendResource` before giving the reward.
  The spendable balance is the current value above the higher of zero and the
  configured minimum. With a minimum of 5 and a balance of 6, spending 1
  succeeds once. Spending 5 fails without reducing the balance.
- A resource with a `backing` reads and writes its pool. A pool that only
  takes additive changes ignores `setResource`; use `changeResource` there.
- Each change is sent to the player's HUD straight away. Call these on the
  server thread.

---

## Resource backings

Active powers reserve the resource before running their effect. A refused
debit aborts activation. If an effect reports no use or throws, NeoOrigins
returns the reserved amount and skips the hunger cost. External providers
must support positive refunds and negative debits. A partial or delayed
write fails verification. The provider controls any balance it has already
changed, so implement each individual write atomically.


A `neoorigins:resource` bar normally keeps its value in NeoOrigins' own
per-player store. A bar with `"backing": "<id>"` reads and writes another
mod's pool instead, and that pool stays authoritative. `irons_spellbooks:mana`
is built in. To add your own, implement
`com.cyberday1.neoorigins.api.resource.ResourceBacking` and register it once,
from your mod's constructor or `FMLCommonSetupEvent`:

```java
NeoOriginsAPI.registerResourceBacking(
    ResourceLocation.fromNamespaceAndPath("mymod", "stamina"),
    new ResourceBacking() {
        @Override public int read(ServerPlayer player) { return Stamina.get(player); }
        @Override public void add(ServerPlayer player, int delta) { Stamina.add(player, delta); }
        @Override public int max(ServerPlayer player) { return Stamina.max(player); }
    });
```

A pack then uses `"backing": "mymod:stamina"` on a resource power.

| Method | Required | Purpose |
|---|---|---|
| `read(player)` | yes | The player's current value. Read by the HUD, the `resource` condition and `resource_cost`. |
| `add(player, delta)` | yes | Apply a signed delta synchronously. A charge must be visible in the next `read`. Reject a debit in full if you cannot apply it exactly. |
| `max(player)` | no | The live maximum the bar scales to. Return 0 or less (the default) to use the bar's declared `max`. |
| `set(player, value)` | no | Absolute set, for `set_resource` and `change_resource` with `"operation": "set"`. Return `false` (the default) to refuse it; the set is then ignored with one warning. |
| `available()` | no | Return `false` while the pool can't be used, e.g. when an optional dependency is missing. The bar then reads empty and writes do nothing, with one warning. Default `true`. |
| `onGranted(player)` | no | Runs when a player is granted the bar's power, where an internal bar would seed `start_value`. Does nothing by default. |

- All methods are called on the server thread. NeoOrigins re-reads `read` and
  `max` every 10 ticks for the HUD, so keep them cheap.
- A backed bar runs from 0 to `max`, and `max_action` fires at that live
  `max`. NeoOrigins never stores a value for it and does not apply
  `start_value` itself.
- An exception thrown from a backing is caught and logged once. While it keeps
  throwing, the bar reads empty and writes do nothing.
- Registering an id twice, including `irons_spellbooks:mana`, throws
  `IllegalStateException`. The two overloads share one id space.
- A `backing` id that no mod registers leaves the bar in NeoOrigins' own store,
  with one warning.

When bars need their own state, register a factory instead. It is called once
per bar that names the id, with a `ResourceBar` (the bar's resource id and its
declared `min`, `max` and `start_value`), and again after a datapack reload:

```java
NeoOriginsAPI.registerResourceBacking(
    ResourceLocation.fromNamespaceAndPath("mymod", "charge"),
    bar -> new ChargePool(bar.resource(), bar.min(), bar.max(), bar.startValue()));
```

A factory that throws or returns null leaves its bar reading empty, with one
logged error.

---

## Events (`api/event/`)

Listen on the NeoForge event bus:

```java
@EventBusSubscriber(modid = YourMod.MOD_ID)
public class YourOriginListener {
    @SubscribeEvent
    public static void onOriginChanged(OriginChangedEvent event) {
        ServerPlayer player = event.getEntity();
        ResourceLocation newOrigin = event.getNewOrigin();
        // React to the player picking a new origin.
    }
}
```

All four are posted on `NeoForge.EVENT_BUS`.

| Event | When it fires | Data |
|---|---|---|
| `OriginChangedEvent` | A player picks an origin in the selection screen (the server's handler for the pick packet). Not posted for `/neoorigins set`, reset, advancement upgrades, or automatic/random assignment. Cancellable: cancelling prevents the set. | `getEntity()` (`ServerPlayer`), `getLayer()`, `getOldOrigin()` (nullable), `getNewOrigin()`, `setNewOrigin(id)` |
| `OriginsLoadedEvent` | After the origin JSONs are applied, on every datapack load, including the first one at server start. Layers are reloaded after it, so layer data is not yet current when it fires. | None: it extends `Event` and has no getters. |
| `PowerGrantedEvent` | A power was granted through an origin change, a global power, an API grant, `/power grant`, the `grant_power` action, or a datapack reload that added it to an origin. | `getEntity()` (`ServerPlayer`), `getPowerId()`, `getPower()` (`PowerHolder`), `getPowerType()`, `getPowerTypeId()`, `getConfig()` |
| `PowerRevokedEvent` | A power was revoked through an origin change, a global power, an API revoke, `/power revoke`, the `revoke_power` action, or a datapack reload that removed it from an origin. | `getEntity()` (`ServerPlayer`), `getPowerId()`, `getPower()` (`PowerHolder`), `getPowerType()`, `getPowerTypeId()`, `getConfig()` |

On datapack reload NeoOrigins compares all sources held by each online player.
Removing a power from one origin keeps it active if another layer or grant
still supplies it. Removing its last source revokes the old definition once.
Adding the first source grants the new definition once. Editing only the
definition rebinds the effect without posting an ownership change. An
unchanged power keeps its state.

`PowerGrantedEvent` / `PowerRevokedEvent` are not posted on every path that
runs a power's `onGranted` / `onRevoked`: an evolution-tier change and a
full tear-down (origin reset, profile re-apply, random-origin-on-death) call
the hooks without posting the events.

Only the grant or revoke that applies or removes the effect posts the event.
The Java grant API and origin changes also dispatch `GAINED` or `LOST`
and invoke the KubeJS power hooks.
Dynamic grants from commands, actions and global sets skip those extra callbacks.
A reload that changes only the definition of a held power calls the old
definition's revoke hook and the new definition's grant hook directly.

To read your own power's config from either event, check the type first,
then cast:

```java
@SubscribeEvent
public static void onPowerGranted(PowerGrantedEvent event) {
    if (event.getPowerType() == MY_BOOST.get()
            && event.getConfig() instanceof MyBoostPower.Config config) {
        // config.amount() is the value this power was written with.
    }
}
```

---

## Custom power types

Extend `com.cyberday1.neoorigins.api.power.PowerType<C>` and register it
in your mod's registration phase.

```java
public class MyBoostPower extends PowerType<MyBoostPower.Config> {
    public record Config(double amount, String type) implements PowerConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.DOUBLE.fieldOf("amount").forGetter(Config::amount),
            Codec.STRING.optionalFieldOf("type", "").forGetter(Config::type)
        ).apply(i, Config::new));
    }

    @Override public Codec<Config> codec() { return Config.CODEC; }

    @Override
    public void onTick(ServerPlayer player, Config config) {
        // Called every tick while the player has this power granted.
    }
}
```

Register it in the `neoorigins:power_type` registry from your mod's
constructor. NeoOriginsAPI exposes no constant for the registry, so build the key
yourself. A `DeferredRegister` is the simplest way, and it is how NeoOrigins
registers its own types:

```java
public static final ResourceKey<Registry<PowerType<?>>> POWER_TYPE_KEY =
    ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("neoorigins", "power_type"));
public static final DeferredRegister<PowerType<?>> POWER_TYPES =
    DeferredRegister.create(POWER_TYPE_KEY, "mymod");
public static final DeferredHolder<PowerType<?>, MyBoostPower> MY_BOOST =
    POWER_TYPES.register("my_boost", MyBoostPower::new);

// In your mod's constructor:
public MyMod(IEventBus modEventBus) {
    POWER_TYPES.register(modEventBus);
}
```

To use `RegisterEvent` instead, add the listener to the same mod event bus.
`RegisterEvent` fires only on the mod bus, not on `NeoForge.EVENT_BUS`:

```java
public MyMod(IEventBus modEventBus) {
    modEventBus.addListener(MyMod::onRegister);
}

private static void onRegister(RegisterEvent event) {
    event.register(POWER_TYPE_KEY,
        helper -> helper.register(
            ResourceLocation.fromNamespaceAndPath("mymod", "my_boost"),
            new MyBoostPower()));
}
```

`modEventBus.register(this)` only finds non-static `@SubscribeEvent` methods, so
a static handler registered that way fails at startup. Use `addListener`, or
`register(MyMod.class)` for a class of static handlers.

`MY_BOOST.get()` is the type to pass to [`registerPower`](#powers-registered-in-code).

Pack authors can now use `"type": "mymod:my_boost"` in their power JSONs.

### Lifecycle hooks

| Hook | When it fires |
|---|---|
| `onGranted(player, config)` | Power was just added to the player's active set. |
| `onRevoked(player, config)` | Power was just removed. |
| `onTick(player, config)` | Every server tick while granted and the power's condition passes. Keep this cheap. |
| `onLogin(player, config)` | Player logged in with this power. Defaults to calling `onGranted`. |
| `onRespawn(player, config)` | Player respawned with this power. Defaults to calling `onGranted`. |
| `onActivated(player, config)` | The power was activated: its skill hotkey was pressed, or an `activate_power` action targeted it. |
| `onHit(player, config, amount)` | Player took damage. Reaction hook. Skipped while the power's condition fails. |
| `onKill(player, config, killed)` | Player killed a `LivingEntity`. Skipped while the power's condition fails. |

`PowerType` also has overridable queries: `isActivePower()` /
`isActivePower(config)`, `occupiesHotkeySlot(config)`, `capabilities(config)` /
`capabilities(player, config)`, and the mob-origin hooks `appliesToMobs(config)`,
`applyToMob(...)` and `removeFromMob(...)`.

> Idempotency note: `onLogin` and `onRespawn` default to invoking
> `onGranted`. If your implementation registers a listener or adds an
> attribute modifier in `onGranted`, make sure it's safe to run multiple
> times. Give modifiers a fixed id and remove before adding to avoid stacking.

---

## Origin data model (`api/origin/`)

Read-only data types representing loaded origin JSON.

| Type | Purpose |
|---|---|
| `Origin` | One origin record (name, description, impact, icon, powers). |
| `OriginLayer` | One picker layer (a `List<ConditionedOrigin>`, name, order). `getAvailableOriginIds(...)` resolves the ids. |
| `Impact` | Enum: `NONE`, `LOW`, `MEDIUM`, `HIGH`. |
| `OriginUpgrade` | Upgrade condition (vanilla advancement) that migrates one origin to another. |
| `ConditionedOrigin` | Wraps an origin with a predicate determining availability. |

A player's chosen origin per layer is read with `NeoOriginsAPI.getOrigin` and
`getOrigins`, and changed with `setOrigin` and `clearOrigin`; see
[Changing a player's origin](#changing-a-players-origin).

---

## Common integration patterns

### "My mod adds a damage source; should I exempt minions of the victim?"

Yes. Before applying damage:
```java
if (victim instanceof ServerPlayer sp
        && sourceEntity instanceof LivingEntity le
        && NeoOriginsAPI.summonerOf(le).filter(s -> s == sp).isPresent()) {
    return; // friendly fire from a summoner's own minion
}
```

### "My mod has a tamed-pet concept; should I honour NeoOrigins' tamer?"

If you're iterating tamed mobs belonging to a player, include those
tracked by NeoOrigins:

```java
NeoOriginsAPI.forEachOfType(player, TameMobPower.class, cfg -> {
    // NeoOrigins tracks the mobs internally via MinionTracker —
    // use NeoOriginsAPI.isAnyMinion(entity) as the filter.
});
```

### "I want to block a player with a specific origin from entering a region."

Listen for `OriginChangedEvent` (it only covers picks made in the selection
screen, see [Events](#events-apievent)):
```java
@SubscribeEvent
public static void onOriginChanged(OriginChangedEvent event) {
    if (event.getNewOrigin().equals(ResourceLocation.parse("mypack:forbidden"))) {
        // kick / teleport / deny, or event.setCanceled(true) to refuse the pick
    }
}
```

---

## Custom projectiles

For projectiles with behavior that can't be expressed via
`spawn_projectile` + `on_hit_action` (homing, chaining, trail effects,
continuous in-flight ticks), subclass
`com.cyberday1.neoorigins.api.content.projectile.AbstractNeoProjectile`
and register an {@link net.minecraft.world.entity.EntityType}.

```java
public class MySeekerProjectile extends AbstractNeoProjectile {
    public MySeekerProjectile(EntityType<? extends MySeekerProjectile> type, Level level) {
        super(type, level);
    }

    @Override
    protected Item getVisualItem() { return Items.ARROW; }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide() || this.isRemoved()) return;
        // Your per-tick AI — seeking, trail particles, speed clamp, etc.
    }

    @Override
    protected void onImpact(ServerLevel level, HitResult result) {
        // Your impact behavior. The projectile is discarded automatically
        // after this method returns.
    }
}
```

Register the entity type during `RegisterEvent` / `DeferredRegister`,
register the renderer in `EntityRenderersEvent.RegisterRenderers`. See
`HomingProjectile` + `ModEntities#HOMING_PROJECTILE` in the NeoOrigins
source for the canonical pattern.

Pack authors reference your entity by its registered ID from any
`spawn_projectile` action:

```json
{
  "type": "neoorigins:spawn_projectile",
  "entity_type": "yourmod:seeker",
  "speed": 1.2,
  "on_hit_action": { "type": "neoorigins:heal", "amount": 2 }
}
```

The `on_hit_action` still fires independently of your subclass's
`onImpact`: the DSL callback and the entity-class callback complement
each other. The action runs with the **shooter** as its actor, so the
`heal` above heals the player who fired, not the entity that was hit.

### GeckoLib soft-dep

If you want custom-modeled / animated projectiles rather than
item-textured ones, GeckoLib is a runtime-optional integration. NeoOrigins
ships {@code com.cyberday1.neoorigins.compat.GeckoLibCompat#isLoaded()}
for the presence probe. Gate any renderer that touches GeckoLib classes
on that call and provide a {@link
net.minecraft.client.renderer.entity.ThrownItemRenderer}-based fallback
for the no-GeckoLib case. NeoOrigins itself ships no GeckoLib projectile
renderer; its only GeckoLib use is the `trigger_morph_animation` action.

---

## VFX entities (`api/content/vfx/`)

Non-moving visual-effect entities: lingering clouds, black holes,
tornados, ground markers. NeoOrigins ships five reference subclasses
(`LingeringAreaEntity`, `BlackHoleVfxEntity`, `TornadoVfxEntity`,
`ProjectileRainVfxEntity`, `TelegraphVfxEntity`) and a base class + renderer
stack for custom VFX.

> **1.21.1 vs 26.x:** on 26.x the VFX base saves lifetime, range, effect type and caster with the world and overrides `hurtServer()`; on 1.21.1 it saves none of them and overrides `hurt()`. Renderers need `getTextureLocation(T)` and `protected` state hooks on 1.21.1, and `public` state hooks with `submit()` on 26.x.

### Base class: `AbstractVfxEntity`

```java
public class MyAuraEntity extends AbstractVfxEntity {
    public MyAuraEntity(EntityType<? extends MyAuraEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void onVfxTick(ServerLevel level) {
        // Per-tick server-side behavior. Range, lifetime, caster, and
        // effect-type are already tracked by the base class.
        if (getLifetime() % 20 == 0) {
            // ...apply an effect to entities in getRange()
        }
        emitParticles(ParticleTypes.SOUL, 3, getRange() * 0.5, 0.1, getRange() * 0.5);
    }

    @Override
    protected void onExpire(ServerLevel level) {
        // Optional — fires once before discard when lifetime ends.
    }
}
```

Public API the base provides for free:
- `getRange()` / `setRange(float)`: synched to client
- `getEffectType()` / `setEffectType(String)`: synched color key
- `getLifetime()` / `getMaxLifetime()` / `setMaxLifetime(int)` / `getLifetimeProgress()`
- `getCasterUuid()` / `setCaster(UUID)` / `resolveCaster()`
- `emitParticles(ParticleOptions, count, xSpread, ySpread, zSpread)`

The base handles `tick()`, lifetime countdown, expiry, and overrides `hurt()`
so your VFX can't be killed by damage. On this 1.21.1 build the base does not
save its caster, lifetime or range with the world.

### Procedural quad renderer: `ProceduralQuadRenderer<T, S>`

For projectile-style VFX (orbs, crossed billboards, pulsing glows), extend
`ProceduralQuadRenderer` and implement the abstract hooks:

```java
public class MyOrbRenderer extends ProceduralQuadRenderer<MyOrbEntity, MyOrbRenderState> {
    public MyOrbRenderer(EntityRendererProvider.Context ctx) { super(ctx); }

    // 1.21.1 only: the base extends EntityRenderer<T>, whose abstract
    // getTextureLocation(T) the base does not implement.
    @Override public ResourceLocation getTextureLocation(MyOrbEntity entity) { return MY_TEXTURE; }

    @Override protected MyOrbRenderState createRenderState() { return new MyOrbRenderState(); }

    @Override
    protected void extractRenderState(MyOrbEntity entity, MyOrbRenderState state, float partialTick) {
        AbstractVfxRenderState.extract(entity, state);
    }

    @Override protected RenderType renderType() { return MY_RENDER_TYPE; }

    // Optional animation tuning:
    @Override protected float coreYawPerTick() { return 25f; }
    @Override protected float glowPulseAmplitude() { return 0.12f; }
}
```

`AbstractVfxRenderState.extract(entity, state)` takes an `AbstractVfxEntity`,
so `MyOrbEntity` must extend it; a projectile-based orb fills the state
fields itself. The subclass does **not** compile unchanged across lines: on
26.x the base extends `EntityRenderer<T, S>`, so drop `getTextureLocation`,
make `createRenderState` / `extractRenderState` `public` (and call
`super.extractRenderState(...)` first), and import `RenderType` from
`net.minecraft.client.renderer.rendertype`. See
[CUSTOM_PROJECTILES.md](CUSTOM_PROJECTILES.md) for the three-tier
extension guide.

### Effect-type registry: `VfxEffectTypes`

Colour keys used by the built-in VFX. Register your own for other mods to
reuse from JSON via the `effect_type` field on `spawn_projectile` /
`spawn_lingering_area`:

```java
VfxEffectTypes.register("yourmod:radiant", 255, 240, 200);
```

Then in a datapack:
```json
{ "type": "neoorigins:spawn_projectile",
  "entity_type": "neoorigins:magic_orb",
  "effect_type": "yourmod:radiant" }
```

### Bedrock-model loader: `GeoJsonModel`

Loads a Bedrock `.geo.json` model from the classpath, bakes vertex data
once, and renders via a `PoseStack` + `VertexConsumer`. Face culling is
occupancy-based (adjacent cubes hide touching faces). No bone animation:
spin/transform models from the renderer directly.

```java
private static final GeoJsonModel MODEL =
    GeoJsonModel.load("/assets/yourmod/geo/runestone.geo.json");

// In the renderer:
MODEL.render(poseStack, buffer.getBuffer(RENDER_TYPE), packedLight, OverlayTexture.NO_OVERLAY);
```

Graceful fallback to a unit cube if the model fails to load. The
exception is logged but the renderer continues so a broken asset doesn't
crash the game.

---

## What's NOT in the API

The following commonly-requested things are intentionally internal. Open
an issue if you need them elevated:

- **Picker UI payloads**: the network protocol between client and server
  for origin selection. Bound to break as the UI evolves.
- **PowerHolder internals**: the wrapper around power type + config +
  origin. You see it through `powers()` but shouldn't mutate it.
- **Mixin targets**: the internal mixin classes. Depending on them
  couples your mod to our injection points.
- **Capability cache internals**: `ActiveOriginService` version numbers
  and dimension-scoped caches.

If you find yourself wanting to reach into these, we've probably missed a
proper API surface. Please file an issue.
