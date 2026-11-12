# CLAUDE.md: Tekkit SMP Path Tracer (and its Beta/Alpha siblings)

Handoff from a long Cowork session (Nov 2026). Read this first, then `docs/TESTING.md` and `docs/NEXT-RUN.md`.

## Who / how to work

- Owner: MrMcClean. Pushes to GitHub himself: give him the push commands, don't push.
- Style: no em dashes anywhere (code comments, commits, replies). Concise, honest, correct him when he's wrong.
- He launches the game himself unless he says otherwise. Arm a test, tell him which instance to start, read the report after.
- Commit trailer used so far: `Co-Authored-By: Claude <noreply@anthropic.com>`.

## Repos (all in `C:\MinecraftBetaRaytracing`)

| Repo | What | Build | Version |
|---|---|---|---|
| `tekkitsmp-pt` (this) | Tekkit SMP 1.12.2 path tracer mod `tekkitpt` in `pathtracer/`, plus bots, betasurvival, music, docs, tools | `cd pathtracer; .\gradlew build -x test -x downloadFernflower` (RetroFuturaGradle, toolchains Java 8 + 16, runs on JDK 25) | 2.0.33 |
| `betapt` | Beta 1.7.3 path tracer (Babric/Fabric, Kotlin DSL) | `.\gradlew build -x test` (Java 17) | 1.3.6 |
| `alphapt` | Alpha 1.1.2_01 path tracer (OSL) | `.\gradlew build -x test` (Java 17) | 1.3.6 |

Remotes: `MrMcClean1/Minecraft-Tekkit-SMP-Pathtraced-With-Bots`, `...-Beta-1.7.3-Pathtracing-Mod`, `...-Alpha-1.1.2-Pathtracing-Mod`.
As of 2026-11-10 `tekkitsmp-pt` `main` matches `origin/main` (2.0.29 to 2.0.33 are pushed); betapt and alphapt are pushed.
Gradle must run on JDK 25: this PC's `JAVA_HOME` is JDK 17, so set `$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot'` in the shell first (otherwise: `UnsupportedClassVersionError ... class file version 69.0`).

Version bump = `mod_version` in `pathtracer/gradle.properties` AND `@Mod(version = ...)` in `pathtracer/src/main/java/com/mrmcclean/betapt/BetaPT.java`.
Jar: `pathtracer/build/libs/tekkitpt-<ver>.jar`. Copy also to `C:\MinecraftBetaRaytracing\release\`.

Shader check: GL shaders in `pathtracer/src/main/resources/assets/betapt/shaders`; Vulkan GLSL in `pathtracer/src/vk/glsl` (compile with `glslangValidator -V --target-env vulkan1.2 -I<shaders> ...`). The Vulkan side (`src/vk`) is its own source set packed as `assets/betapt/vk/betapt-vk.bin`, loaded in its own class loader (LWJGL 3) by `render/VkBridge.java`.

## Game instances (MultiMC: `%USERPROFILE%\Desktop\MultiMC\instances`)

| Instance | Loader | Use |
|---|---|---|
| `TekkitSMP-J25` | Cleanroom 0.7.14 (Java 25, LWJGL 3) | Main. Vulkan hardware RT on. World: `saves\World` |
| `TekkitSMP` | Forge 14.23.5.2860 (Java 8, LWJGL 2) | Same content, OpenGL tracer only |
| `BetaPT`, `BetaPT-Modpack`, `BetaPTModpack`, `BetaPT-Vulkan-Check` | Babric | `mods\betapt.jar` |
| `AlphaPT` | OSL | `mods\alphapt.jar` |

Keep the two Tekkit packs in step: same content mods and versions (tekkitpt, ae2-uel, tekkitbots, DistantHorizons) and the same DH / EntityCulling settings. Known deliberate differences are only the Java-version swaps (mixinbooter/configanytime vs Cleanroom built-ins, phosphor vs Alfheim, Forgelin vs Forgelin-Continuous, Charset modules vs Charset full, AppleSkin vs LemonSkin, etc).

Deploy a tracer build: in each Tekkit instance's `mods`, rename the old `tekkitpt-*.jar` to `.disabled`, copy the new jar in. Exactly one tekkitpt jar may be enabled or Forge refuses to start. A running game locks the jar (Windows): close the game first.

Hardware: Ryzen 9 7900X, NVIDIA GeForce RTX 5070 Ti since about 2026-11-10 (before that a Radeon RX 7900 XT: test reports up to 2.0.33 are AMD runs). 2560x1417 window in play; tests run at 1280x720.

NVIDIA's OpenGL compiler inlines every function call and has an instruction limit: `pathtrace.comp` failed with "too many instructions" until 2.0.34 cut the tracer's call sites (bounces in one loop, the three reflection rays through one call). Keep new ray calls in `pt_light.glsl` inside the existing loops. Check before shipping, off screen, no game needed:
`java -Djava.library.path=<lwjgl 2 natives> -cp <lwjgl-2.9.4 jar> tools\glcheck\GlCheck.java pathtracer\src\main\resources\assets\betapt\shaders pathtrace.comp primary.comp` (JDK 25; the LWJGL 2 jars are in the Gradle cache).

## The test system (`pathtracer/src/main/java/com/mrmcclean/betapt/test/PackTest.java`)

Arm by writing a word into `<instance>\.minecraft\tekkitpt-test\run`, then start the game. Since 2.0.34 an armed test runs in the background (small window behind the others, no mouse grab, input ignored; `test/Backdrop.java`, `PackTest.background()`) and stops after start-up if the tracer didn't start. It starts at the title screen, builds its own creative flat world `TekkitPTTest`, runs, writes `tekkitpt-test\<date_time>\report.txt` + `report.html` + PNGs, and closes the game. The run file is used up, so the next launch is a normal game (testing is off by default every launch).

Words: `quick`, `full`, `vulkan`, `rtx`, `everything` (full + Vulkan forced on + RTX extras + perf). Any other comma list picks parts: `gallery, lights, mobs, items, menus, keys, presets, vulkan, rtx, perf, scenes, sky, power, cables, dims`.
A full `everything` run is about 16 minutes; `scenes,cables,power,vulkan,dims` about 3 to 6.

Parts worth knowing:
- `scenes`: eye-level rows against a cobble wall, Minecraft's picture vs traced, aligned (within 66 px) then compared overall + 3x3 part by part. Rows: torches/levers, plants, machines (BC/IC2/Forestry), tile-entity blocks (bed, chests, sign...), BuildCraft pipes (placed as a player would, `use:` items), AE2 blocks (2 rows), AE2 cables and parts (placed through AE2's API). Output `scene-*-compare.png` (Minecraft top, traced bottom).
- `sky`: clouds from below, cloud overlap and dark-speck count.
- `power`: IC2 geothermal -> insulated copper -> Forestry electrical engine -> BC quarry (long layout) and generator-touching-engine (short).
- `cables`: 7 IC2 Classic cable types x lengths 1..32, table of yes/no/lost/burnt.
- `dims`: every dimension (Mystcraft's profiler dummy skipped).
- Fails when Minecraft's own reference picture never draws (retries first).

Live probe (`test/LiveProbe.java`): only on for a launch when `tekkitpt-live\arm` exists at start-up (used up) or a test is armed. Lets you queue commands (`tekkitpt-live\commands.txt`, see the class javadoc) and grab shots.

Hitch log: `.minecraft\tekkitpt-hitches.log` gets the thread stack whenever the integrated server stops ticking for >1 s or the picture freezes >0.5 s (`client/HitchWatch.java`, `-Dtekkitpt.hitchWatch=false` to turn off).

`docs/TESTING.md` covers the older whole-pack quick test (bots + tracer).

## State at handoff

Last results (J25, 2.0.32/2.0.33):
- Pipes, beds, chests, signs, AE2 blocks and cables trace correctly side by side.
- Cable table: glass fibre carries geothermal EU 32+ blocks; insulated copper 4; gold/HV/bare copper 1; tin burns.

Recent changes, not yet confirmed in game:
- 2.0.32: layered/tinted faces flattened into composite tiles (`Atlas.composite`, spare grid rows, sent to Vulkan via `Atlas.drainComposites` in `VkBridge`): meant to fix AE2 terminal/monitor screens drawing dark.
- 2.0.33: traced-model capture sorted nearest first (`EntityCapture.dryEntities`), lists raised to 1024 models / 16384 boxes (`VkLive.MAX_MOB_BOXES` must match `EntityCapture.MAX_BOXES`), log line "Traced models full ..." when they fill. Meant to fix iron chests under the pipes at (-49..-46, 63, 294) vanishing in MrMcClean's base. Check the log for that line if chests still vanish.
- EntityCulling disabled in both packs' `config\entityculling.cfg` (backup `.before-tracer`); the tracer also switches it off during its own tile-entity pass.

Open items:
1. Java 8 `TekkitSMP` full run (2026-11-10, 2.0.33) traced nothing: the NVIDIA shader limit above. Re-run on 2.0.34. AE2 did load on Forge. The Vulkan SPIR-V (`src/vk/resources/*.spv`) was not recompiled for 2.0.34's `pt_light.glsl` changes (no glslangValidator on this PC); same lighting, recompile when the Vulkan SDK is installed.
2. Confirm 2.0.32 AE2 screens and 2.0.33 chest fix (run `scenes`, and have MrMcClean look at his base).
3. AE2 Creative Energy Cell traces as the missing texture (creative only).
4. Test: Minecraft's reference picture sits well off the traced one (vanilla camera differs); alignment is a workaround, the cause isn't found.
5. Remaining test noise: redstone wall torch (red glow on wall is real tracer lighting), crops slightly darker traced.

## World and pack facts (MrMcClean's TekkitSMP-J25 `World`)

- Quarry at (-42, 63, 298), 3 Stirling engines + Forestry Electrical Engine at (-42, 63, 299). Geothermal generator moved next to it at (-42, 63, 300), ender tank (freq 7/7/7) at (-42, 63, 301) feeding lava. Backup before that move: `saves\World_backup_power_20261108_0141`.
- AE2 Unofficial Extended Life v0.56.7 (`ae2-uel-v0.56.7.jar`, CurseForge 570458) added to both packs; worlds backed up first as `saves\World_backup_preAE2_20261108` (J25 copy skips the DH sqlite cache). AE2 ore and meteorites only in new chunks.
- Server lag cause (found by the hitch log): Distant Horizons generating far chunks on the server thread, running ProjectRed volcano worldgen. Fixed by DH `chunkGeneratorMode = "PRE_EXISTING_ONLY"` and `numberOfThreads = 6` in both packs (backups `DistantHorizons.toml.before-pregen` / `.before-threads`).
- While tracing, the tracer overrides (not saved) DH's `vanillaFadeMode=NONE`, `ditherDhFade=false`, `enableCloudRendering=false` (`compat/DistantHorizonsBridge.overrides`); they fixed dithered sky patches and doubled clouds.

## Tools

- `tools/test-summary.py`: summarise a whole-pack test log.
- `tools/worldscan/`: small Python NBT/region readers used to read the world without the game (block and tile-entity dumps, the generator move). `nbt.py` (reader, `chunks(region)`), `nbt2.py` (typed read/write), examples `q3.py` (find tile entities), `q6.py` (TEs in an area), `movegen.py` (move TEs between chunks, rewrites a region file). They were written for a Linux shell with paths under `~/mnt/...`: change the paths. Always back up the region file and close the game before writing.

## Code map (pathtracer)

- `render/PathTracer.java`: frame driver, presets, settings, OpenGL tracer, `present()` (DH compositing).
- `render/BlockTable.java`: per block-state shape rows (CUBE/BOX/CROSS/LIQUID/SKIP), `resolve()` for tile-entity models read per place, `modelRow` (layers composite, pipe UV flag `FLAG_PIPE_UV`), `tintOf`.
- `render/BlockCapture.java`: turns baked quads into boxes, skip masks, tilted frames (wall torches, pivot = c - R^T c), layered faces.
- `render/EntityCapture.java`: mobs and tile-entity renderers captured as boxes (dry pass).
- `render/Atlas.java` / `BlockPalette.java`: texture grid (+1024 composite tiles), CPU copy for Vulkan.
- `vk/` (source set `src/vk`): `VkLive` (Vulkan tracer), `ChunkMesher` (meshes BOX rows, pipe UV, tilt).
- `compat/DistantHorizonsBridge.java`, `client/PtHooks.java`, `client/HitchWatch.java`, `mixin/`.
- Shaders: `pathtrace.comp`, `primary.comp`, `pt_light.glsl` etc.

## Push commands (give these to MrMcClean)

```
cd C:\MinecraftBetaRaytracing\tekkitsmp-pt; git push origin main
cd C:\MinecraftBetaRaytracing\betapt; git push origin main
cd C:\MinecraftBetaRaytracing\alphapt; git push origin main
```
