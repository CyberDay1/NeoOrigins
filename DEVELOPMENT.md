# Development Guide

Technical reference for working with the NeoOrigins codebase.

## Build Commands

```bash
./gradlew build          # Compile, run the check gate, package → build/libs/neoorigins-<version>+<mc>.jar
./gradlew runClient      # Launch Minecraft client with the mod
./gradlew runServer      # Launch a dedicated server (headless)
```

Use Java 21 for `1.21.1` and Java 25 for the four 26.x branches. See the [build matrix](docs/guides/upgrade.md#choose-the-right-build) for each branch's NeoForge target. On Windows use `.\gradlew.bat` in place of `./gradlew`. To try the packaged mod, copy the matching jar from `build/libs/` into a test instance's `mods/` folder and remove any older copy from that instance.

## Incremental builds

Each checkout uses a Gradle daemon with a 3 GiB heap limit and a 30-minute idle timeout. Gradle can reuse compiled classes and test results from its build cache. A repeat `./gradlew check` also reuses successful local checks when their inputs and outputs match. Source scanners, example data, the Fox fixture and the command examples in the docs are tracked explicitly. The schema and parser comparisons and branch contract run on every check.

Run a check directly, for example `./gradlew compatTest --args="/path/to/pack"`, to see its full output. Local success markers under `build/verification` never stand in for an external pack scan or a CI run. To reproduce a complete run without reuse, use `./gradlew check --rerun-tasks --no-build-cache --no-daemon`. The live Git tag check at release time is unchanged.

## Cross-branch compatibility

`./gradlew check` runs `branchCompatibilityVerify` on one checkout. It reads that lane's compiled classes and current parser and schema outputs, and checks them against [the shared contract](compat-golden/branch-contract.properties). No sibling checkout or network access is needed for the comparison. The existing API compatibility test still rejects removed 2.2.48 symbols and new abstract requirements.

For a change that spans versions, collect fresh reports from the five revisions you intend to ship. Use one new, empty, absolute directory for each comparison. In each checkout, run the following with the lane's JDK. Replace the example path throughout.

```sh
./gradlew branchCompatibilityReport -PcompatReports=/absolute/path/to/reports
```

The report task still runs the existing schema and parser verification. It writes a readable JSON report and prints the section hashes for review. It leaves the tracked contract unchanged. After collecting `1.21.1.json`, `26.1.json` (master), `26.2.json`, `26.3.json` and `26.4.json`, run this in one checkout using the contract you want to verify.

```sh
./gradlew crossBranchCheck -PcompatReports=/absolute/path/to/reports
```

Minecraft 26.4.1 shares the 26.4 compatibility contract. On the `26.4` branch, run `./gradlew -Pminecraft_version=26.4.1 -Pdeps.neoforge=26.4.1.5-beta check` separately. Keep release builds on the pins in `gradle.properties`. Compiling against the newer player event getters would require method signatures that older 26.4 loaders lack.

A missing or mislabeled report fails the comparison. The task compares the files you supply. Use a fresh directory to avoid stale reports. For branches on GitHub, the manual [Cross-branch compatibility workflow](.github/workflows/branch-compatibility.yml) collects all five from the same run. Leave the prefix empty for release branches. For a set of branches such as `codex/3.0.1-master` and `codex/3.0.1-26.2`, enter `codex/3.0.1-`. The dispatch branch supplies the contract for the comparison.

### Rebuild a tagged release

A tag push pins the primary JAR to the tagged commit on `1.21.1`. Before
building, the workflow records that commit and the revisions of `master`,
`26.2`, `26.3` and `26.4` in `release-sources.json`. Every build checks out
its recorded commit and verifies its identity and mod version. The release
includes this manifest alongside the JARs.

Rerun the original workflow to reuse its source artifact. Each build
reports its own attempt-specific JAR name so a partial rerun can reuse
successful builds. A separate manual run for an existing tag needs the
manifest from that release.
A missing or mismatched manifest stops the rebuild, including for older
releases that predate the manifest. For a new manual release without a
tag, the workflow records the current `1.21.1` commit and uses it when
creating the tag. Publish subsequent source changes under a new version.

### Check release versions locally

The `master` artifact keeps its `+26.1` suffix for tooling. Its minimum
NeoForge build requires Minecraft **26.1.2**, so only list that patch.
The release workflow checks all five expanded `neoforge.mods.toml` files
before publishing. To repeat the check locally, put one release JAR per
folder under `jars/` using `1.21.1`, `26.1`, `26.2`, `26.3` and `26.4` as
the folder names. Run these commands with Python 3.11 or later.

```sh
python3 -B .github/scripts/test_release_sources.py
python3 -B .github/scripts/test_release_versions.py
python3 -B .github/scripts/validate_release_versions.py jars
```

### What differs by Minecraft version

- The original 2.2.48 API is pinned separately for 1.21.1 and 26.x. Every local descriptor is checked before mapping `ResourceLocation` to `Identifier` for new cross-version symbols.
- The 1.21.1 network API takes an explicit power type ID in `clientPowerEntry`. The claim helpers `ownerName` and `bypassesUniqueLock` are public on 26.x. Other network symbols share the comparison. Packet tests check the bytes of the three map-bearing sync packets separately.
- KubeJS is available on 1.21.1 and 26.1.2. Only `kubejs_callback`, `js_custom`, `js_active` and their selector entries have a separate contract.
- `morph_entity_event` reflects Minecraft's entity event names. 26.3 and 26.4 share a list. Each earlier version has its own. Other fields on that action are still compared.

### Reviewing drift

The comparison names the lane, section and affected key. Read that entry in the two JSON reports. A changed alias target, parser category, field definition, schema rule or API entry needs review. Differences in prose, object key order, branch ordering and sample counts are ignored across lanes. The local golden and schema checks still verify their own generated files.

If the difference is accidental, port the missing fix. For an intentional shared change, review the reports together, copy only the approved section hashes into the same contract on all five branches, then rerun `check` and `crossBranchCheck`. Keep the 2.2.48 references frozen. Model a new version-specific difference narrowly and add a test for it. The contract can detect drift in definitions, but it cannot prove runtime behavior. Keep running the addon and datapack checks below.

## Regression checks against 2.2.48

Run these on the same setup as the gameplay benchmarks below. Each command starts a fresh dedicated test world. The checks use the lane's frozen 2.2.48 API for the addon and verify the loaded mod classes.

```sh
./gradlew -Pgameplay=baseline -PissueChecks runApiSmoke
./gradlew -Pgameplay=candidate -PissueChecks runApiSmoke
```

Both runs check collision before selection, the nine Sword Immortal gates, riding and sheathing, and Flickering Slash. The test-only datapack adds a stick to `minecraft:swords` to exercise tag extensions. On 2.2.48 the test expects revoking Darkness Mage to clear Umbral's orb and a marked entity ray to fail. The candidate must keep the orb and match only a visible marked target. `DisconnectCapabilitiesTest` separately exercises the client logout callback before the next world sends a sync.

For [Mythic Origins](docs/COMPATIBILITY.md#optional-mythic-origins-valkyrie-fix), run `python gradle/valkyrie.py path/to/addon.jar --fixtures` first and append `-PmythicChecks` to both commands. This compares the original slam and the guarded version using the addon's JSON data. It never starts third-party Java code.

### Check an addon compiled against 2.2.48

Start with the [read-only range and placement scan](docs/JAVA_API.md#scan-addon-ranges) on the full test instance's `mods/` directory. It can detect when one mod requires another jar's mod ID. `AddonRangeCheckTest` covers data-only layouts, loader hooks, conflicts and multiple mod IDs. The scanner lives in the test source set and runs without starting Minecraft.

For a move candidate, compare its original installation with a second copy that loads it from `config/originpacks/`. Keep pack priority consistent and verify the same effects after reload and restart. Run the server checks below to exercise compiled API calls.

Run `./gradlew check` for the automated checks. After the baseline run above, keep its compiled classes and run the regular addon fixture against the current mod on the same Minecraft line.

```sh
./gradlew -PapiSmoke -PapiSmokeBaseline=build/classes/java/gameplayBase runApiSmoke
```

The fixture also checks imported `origins:modify_type_tag` grants and revocations against vanilla powder snow behavior, plus named and missing datapack predicates. The old classes are used to compile the addon. Only the current mod runs on the test server. Look for `[API SMOKE] PASS` as well as a successful build. This checks the API calls exercised by the fixture. Check [declared dependency ranges](docs/JAVA_API.md#moving-a-2x-addon-to-30) separately with the packaged release.

To test a prospective version locally while `gradle.properties` still says 2.2.48, add `-Pmod_version=3.0.1` to the regular addon smoke command. Check the version printed by NeoForge. The bundled fixture declares `[2.2.38,)`. To test a specific third-party range, use the addon's own metadata in a test copy. An upper bound of `[2.0.0,3.0.0)` stops startup before the addon can register anything.

## Compatibility checks with optional mods

Use a disposable world and copies of the original addons. Run the normal API smoke test separately with the optional mods absent.

- **Mermod 3.3.2 on 1.21.1** — Start without a necklace or another source of the power. Use `/power grant @s mermod:fabulous_fins`. Check the model in third person on land and with the camera underwater. Verify that the fins themselves are visible. Use `/power revoke @s mermod:fabulous_fins` in water and check that the legs return. Regrant, equip a necklace with a different style and remove it. Check a second player's view when testing multiplayer.
- **Classes Ex 1.0.1** — Test the [Gladiator counter](docs/COMPATIBILITY.md#classes-ex-gladiator-counter) without a repair pack. Confirm the counter advances before and after `/reload`. Repeat with a higher-priority definition that has a different maximum. That value should survive and the repair line should disappear.
- **Jade** — Assign a [mob origin](docs/MOB_ORIGINS.md) before entering tracking range, check the tooltip, then apply and clear it while watching the same mob. For shears detection on 26.x, give a normally non-shearable block a shears-only drop in a test datapack. Use the shears condition from that lane's vanilla short grass loot table. Verify Jade lists the test block on startup and after `/reload`. Older Jade collectors skip blocks that their built-in tool rules already handle.

## Gameplay benchmarks against 2.2.48

Run `python gradle/benchmark.py --offline` from a checkout with cached dependencies.
Omit `--offline` for the first build. The driver uses Python 3.10+ and the lane's
usual JDK. Keep the pinned commit from `gradle/gameplay.gradle` available locally
(a shallow clone may lack it). The dedicated server uses the existing
`runs/api-smoke/eula.txt` and a new, fixed-seed flat world for each process.
The benchmark leaves its worlds under `runs/api-smoke/benchmark-*`. Do not run
the smoke test or another benchmark concurrently in the same checkout.

By default these are addon grants. Use `--ownership origin` for a separate
comparison where players select generated datapack origins with the same power
sets. The single-arm Gradle equivalent is `-PbenchOwnership=origin`. Keep
ownership modes in different result folders.

The driver runs the old build, the checkout, the checkout again and the old build
again. Each server writes a raw JSON file. The driver saves the logs, checkout ID,
working tree status and `comparison.csv` under `build/gameplay/<timestamp>/`.
For longer comparisons use `--pairs 4 --ticks 600` on an otherwise idle host.
Compare one Minecraft lane at a time. Rebuild the CSV with
`python gradle/benchmark.py --summarize build/gameplay/<timestamp>`.

To debug a single arm, run `./gradlew -Pgameplay=baseline runApiSmoke` or
`./gradlew -Pgameplay=candidate runApiSmoke`. These overwrite the corresponding
`build/gameplay/<arm>.json`. Use `-PbenchTicks=20` for a quick wiring check.
Run the normal `-PapiSmoke runApiSmoke` separately for compatibility assertions
including powers that 2.2.48 skipped.

### What the numbers mean

- Both servers load the same test addon compiled against the lane's 2.2.48 sources.
  Gradle extracts the pinned tree into a separate build directory. A byte check
  on the loaded player lifecycle class guards against testing the same build twice.
  The mod's production sources, entry points and packaged dependencies stay unchanged.
- The server loads generated ZIP packs of 100, 1,000 and 5,000 legacy power files.
  Each pack contains 32 Apugli landing powers and Origins and Apoli resources.
  The first load at each size warms up. Three further reloads include Minecraft,
  NeoForge and all registered listeners. Heap samples follow a GC request outside
  the timer. They include the server, so a difference alone cannot establish a leak.
- The lifecycle samples time a managed parent and child grant and revoke, selecting
  Human, the respawn hook on the same player and clearing that origin. There are
  10 warmups and 50 measured iterations. This excludes death, reconnect and vanilla
  player replacement. For each operation, `allocatedBytesPerOperation` reports
  the median server-thread allocation over those same iterations. The harness
  reads the counters outside the timer and records the results afterwards.
  Older captures omit these counters and still work with `--summarize`.
  To investigate sustained costs after more JVM warmup use `--long-lifecycle`
  (Gradle `-PbenchLongLifecycle=true`). It runs 2,000 warmups and then times
  1,000 iterations of each operation. It measures repeated changes on the same player.
  The extra calls also warm up code shared with the following tick workloads.
  Keep it separate from the default runs. The driver rejects mixed schedules.
- One cohort is idle. Others use 1, 10, 25 or 50 NeoForge fake players with eight
  active powers each. Two more use 50 players with one or 32 powers each. The
  benchmark advances the player tick counter, changes ground state, and calls
  NeoOrigins' real pre/post player tick hooks on the server thread. Every player
  lands once per ten ticks. Every landing must run five nested checks and one
  addon action per power. Wrong counts, missing powers and failed reloads fail the run.
- Each cohort discards 40 ticks and samples 200 by default. `hook` measures the
  whole cohort inside the benchmark loop. `serverWindow` measures elapsed time
  from the benchmark's server pre-tick callback to its post-tick callback, including
  the workload. This is a tick window, not a complete MSPT or TPS measurement.
  The fake players have no live connections, chunk streaming, movement physics or
  client rendering. `modelPayloadBytes` encodes one representative tracking update
  with the real codec. It excludes framing, recipients and actual traffic.
- Allocation counts cover only the calling thread during the hook loop. CPU counters
  may be too coarse for short samples, especially on Windows. The CSV omits
  CPU comparisons when any run has a zero median CPU sample. Wall time per
  player divides the loop time by the cohort size and includes scheduling delays.
  Percentiles use nearest rank within each run. The CSV compares the median of
  each arm's per-run statistics. Negative percentages mean a lower measured value.
  Check raw samples and both run orders before claiming a speedup. P99 at 200 ticks
  depends on only a few slow ticks.

### Investigating small gameplay workloads

Use `tick-pairs.csv` to compare each server launch with its paired run. Keep
`hookP95Ms` as the overall measure. For one player with eight powers, the
`landing` and `noLanding` rows separate ticks that ran the nested actions from
those that only ran the regular hooks. Both groups report their sample count,
hook P50 and P95, and mean bytes allocated per tick. At 100 ticks only ten
landings contribute, so the landing P95 is the maximum. Use more ticks and
check both launch orders before treating a difference as repeatable.

`outsideHookP95Ms` takes the P95 of the time left in each server window after
subtracting that same tick's hook time. It includes benchmark bookkeeping,
other server work and scheduling delays. The two P95s can come from different
ticks and should not be added together. The zero-player hook times only the
empty loop and timer overhead. Re-summarizing older captures also produces
these rows without changing the workload.

### Checking small-pack reloads

Use `python gradle/benchmark.py --offline --repeat-small` to load the same
100-file ZIP again after the 5,000-file pack. The Gradle equivalent is
`-PbenchRepeatSmall=true` on both arms. The second visit has its own warmup
and three measured reloads under `100-after-5000`. Compare it with `100`
within each build to see how much the position in the run matters. Both
include all listeners. The repeat also changes which pack is active during
the later gameplay scenarios, so keep the two schedules in separate result
folders. Old captures still work. Test the summarizer with
`python -B gradle/test_benchmark.py`.

The origin loader asks the resource manager for a recursive `origins` listing.
It filters out unrelated power, layer and mob-origin folders during selection.
Native definitions take precedence over flat ones, with a fallback if a native
file cannot be read. Third-party nested IDs receive independent JSON trees.
Classic variants retain their reserved keys. All reads use fresh resources
on each reload. Run `./gradlew test --tests '*OriginFileReaderTest'` for these
cases.

### Reading small-pack results

Use `--repeat-small --pairs 4` to check whether a slowdown follows a build
or a particular launch. Keep other builds and servers idle during the run.
The driver alternates run order. In `reload-pairs.csv`, match each baseline
with its candidate before reading the aggregate in `comparison.csv`. The
summary flags mixed directions. A single slow launch can dominate two pairs.

- `reloadFirstMs` measures iteration zero when the server switches to that
  ZIP. The first `100` visit starts after the server has started and the
  packs have been generated. It excludes server startup and world creation.
- `reloadMedianMs` keeps the original median of iterations one through three.
  Each pair compares two such medians. The aggregate reports the median
  across launches for each build.
- `reloadAllocatedMiB` counts Java allocations across JVM threads during
  the reload. `reloadGcMs` sums collector time reported by the JVM. The
  explicit GC after validation is outside both measurements.
- `reloadProcessCpuMs` covers the whole process, including worker and compiler
  threads. `reloadServerCpuMs` covers the server thread alone. CPU time can
  exceed elapsed time across cores. These are whole-reload figures covering
  vanilla, NeoForge and other mods. Profile the specific listener before
  attributing a change to it.

The counter rows use the same three iterations as `reloadMedianMs`. The
raw JSON retains each observation, including the first. Missing or unsupported
counters are omitted from comparisons. Older captures remain readable.

### Investigating power reloads

Use `reloadMedianMs` for the wait a server experiences. For a change to the
loader, also profile `PowerDataManager` and `OriginsCompatPowerLoader` separately.
Their `prepare` methods can overlap. Count allocations on both worker threads,
but do not add the two durations. Their `apply` methods run in sequence. Include
both to capture translation, alias fallback and registration. A reduction in
worker allocations does not imply the same reduction in heap size or reload time.

- A native and a compatibility reader can share a scan only while both are
  preparing the same resource manager. The two workers can read separate halves
  of `origins/powers`. The first worker completes any unclaimed work inline,
  including on a single-thread executor. Both halves finish before `powers`
  fallback. Each listener receives a separate mutable JSON tree.
  Serial calls, retries and later reloads read the files again.
- For an ordinary vanilla ZIP, the legacy folder wrapper records top-level
  data folders and their immediate children under `tags/` and `origins/` on
  the open ZIP handle. This avoids scanning an entire archive for each missing
  tag registry. Each spelling is checked separately, so a missing `tags/item`
  folder still allows `tags/items`. Entries need no explicit
  directory records. The wrapper delegates all matching listings and file reads.
  Directory packs, composite packs and custom pack implementations keep their
  normal listing behavior. Test with `./gradlew test --tests '*ZipPackDirectoriesTest'`.
- A readable `origins/powers` file takes precedence over `powers` at the same ID.
  The short path in the `neoorigins` namespace is native only. Test both paths
  and malformed files with `./gradlew test --tests '*PowerFileReaderTest'`.
- Keep the authored type until translation and compatibility routing have had
  first claim. The fallback may need the original Apugli ID. Run the addon smoke
  test to check that these powers still execute after a reload.
- Check `logs/neoorigins-compat.log` after reload completes. Routine entries
  flush every 256 attempts and at close. Failures flush immediately.

## Key Technical Facts

- **Stack:** five branches built side by side: `1.21.1` (MC 1.21.1, Java 21), `master` (MC 26.1.2, Java 25), `26.2` (MC 26.2, Java 25), `26.3` (MC 26.3, Java 25) and `26.4` (MC 26.4, Java 25). Each pins its own NeoForge build as `deps.neoforge` in `gradle.properties`. The API notes below are for the 26.x branches.
- **NeoForge API quirks:** Use `MobEffectEvent.Applicable.getEffectInstance()` (not `getEffect()`); use `MobEffectEvent.Applicable.Result.DO_NOT_APPLY` (not `DENY`); `Event.Result` does not exist in this version.
- **MC 26.1 GUI changes:** `GuiGraphics` → `GuiGraphicsExtractor`; `render()` → `extractRenderState()`; `renderWidget()` → `extractWidgetRenderState()`; `drawString` → `text`; `drawCenteredString` → `centeredText`; `renderOutline` → `outline`; `renderItem` → `item`.
- **MC 26.1 Level changes:** `level.random` is now protected, so use `level.getRandom()`; `getDayTime()` replaced by `getDefaultClockTime()` (World Clock system).
- **Data reload order is load-order-sensitive** (declared in `NeoOrigins.java`): `power_data` → `origins_compat_b` → `origin_data` → `layer_data` → `mob_origin_data`. This order is required because `OriginDataManager` reads `OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP` which is populated during `power_data`. `MobOriginDataManager` (2.1) loads last; it only needs power data, so its position is just convention.

## Architecture

### Data Pipeline (server-side, hot-reloadable via `/reload`)

The four data managers below extend `SimplePreparableReloadListener`. Each scans two path formats:

| Manager | NeoOrigins path | Origins-compat path |
|---|---|---|
| `PowerDataManager` | `data/<ns>/origins/powers/` | `data/<ns>/powers/` |
| `OriginDataManager` | `data/<ns>/origins/origins/` | `data/<ns>/origins/` |
| `LayerDataManager` | `data/<ns>/origins/origin_layers/` | `data/<ns>/origin_layers/` |
| `MobOriginDataManager` (2.1) | `data/<ns>/origins/mob_origins/` | _(none, NeoOrigins-native)_ |

Native-format files win on ID collision. After `power_data` loads, `OriginsCompatPowerLoader` (Route B) injects additional `PowerHolder` entries via `PowerDataManager.injectExternalPowers()`.

### Compat Translation Layer (`com.cyberday1.neoorigins.compat`)

The [translation pipeline](docs/ARCHITECTURE.md#compat-translation-layer) covers both loaders, their precedence and the lifetime of the shared scan. When debugging an import, start with the original ID.

1. Check [imported power IDs](docs/COMPATIBILITY.md#imported-power-ids). A native, Origins, Apace, Apoli or Apugli `multiple` container named `ns:path` gives its child `charge` the ID `ns:path_charge`. Older resource and cooldown lookups also recognize `ns:path/charge`.
2. Preserve namespaces when following nested actions and conditions. Player lookups try an exact registered ID before falling back to a built-in path. Actor and target roles can depend on the prefix.
3. Read all entries for that ID in `logs/neoorigins-compat.log`. An early `[SKIP]` can be followed by a `[PASS]` from another route. [Test the effect in game](docs/guides/testing.md#checking-an-imported-pack) before changing the pack.

### Power Type System

- `PowerType<C extends PowerConfiguration>`: registered via `PowerTypes` (DeferredRegister)
- `PowerHolder<C>`: pairs a type with its parsed config
- `PowerDataManager.getPower(id)`: checks native powers first, then Route B injected powers
- Adding a new built-in power type: implement in `power/builtin/`, register in `PowerTypes`, handle in the matching handler under `event/`

### Player State

- `PlayerOriginData` stored as a NeoForge attachment (`OriginAttachments`): survives respawn
- `ClientOriginState` caches the synced origin on the client side
- Network: `SyncOriginsPayload` (server→client), `ChooseOriginPayload` (client→server), `OpenOriginScreenPayload`, `ActivatePowerPayload`

### Mob State (2.1)

- `MobOriginData` stored as a NeoForge attachment (`EntityAttachments`): present on every non-player `LivingEntity`; no `copyOnDeath` (mob death re-rolls). Exposes `MAP_CODEC` (primary, for the 26.1 attachment-builder signature) and `CODEC = MAP_CODEC.codec()` for the 1.21.1 form.
- `MobOriginDataManager` loads `data/<ns>/origins/mob_origins/<id>.json` and falls back to `MobOrigin.CODEC` parse with the id injected from the file path.
- `event/MobOriginEventHandler` listens on `@FinalizeSpawnEvent` (spawn-rule evaluation + spawn-egg-marker check) and `@PlayerInteractEvent.RightClickBlock` (survival spawn-egg path).
- `service/MobOriginService.applyMobOriginPowers(LivingEntity, oldId, newId)` is the mob-side analogue of `ActiveOriginService` power application; uses `PowerType.appliesToMobs(C)` to filter player-only powers.
- Drops: `event/MobOriginDropsLootModifier` (registered via `MobOriginLootModifiers` on `GLOBAL_LOOT_MODIFIER_SERIALIZERS`) reads the attachment off the killed entity at loot-table generation, looks up `DropRules` from the manager, and rolls per strategy. Carrier files are generated by `service/MobLootModifierGenerator` into the world datapack at Save time + on `ServerStartingEvent`.

### Content Packs (`config/originpacks/`)

`OriginsPackFinder` mounts `config/originpacks/` as both a server-data and client-resources pack source. If that folder is empty or absent, the old game-directory `originpacks/` folder is read instead, with a deprecation warning; once the config folder holds a pack of its own, the game-root one is ignored, with a warning that names it. The choice lives in `NeoOrigins.chooseOriginpacksDir`, covered by `OriginpacksFolderChoiceTest`. Packs can be JARs, ZIPs, or folders. No `pack.mcmeta` required.

## JSON Data Formats

Use the [Stone Walker tutorial](docs/guides/getting-started.md#zero-to-origin-in-five-minutes) as a three-file test pack. It includes a layer entry, the origin and the power it references. The [pack format reference](docs/PACK_FORMAT.md) explains how to add world metadata, merge layers and override built-in content. For an import test, keep the [legacy layout](docs/COMPATIBILITY.md#legacy-origins-packs) and compare the same pack on 2.2.48 and the candidate.
