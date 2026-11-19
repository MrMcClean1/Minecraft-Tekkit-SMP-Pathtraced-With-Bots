# CLAUDE.md: Tekkit SMP Path Tracer (and its Beta/Alpha siblings)

Handoff from a long Cowork session (Nov 2026). Read this first, then `docs/TESTING.md` (and `docs/NEXT-RUN.md` for the bots' plans).

## Who / how to work

- Owner: MrMcClean. Pushes to GitHub himself: give him the push commands, don't push.
- Style: no em dashes anywhere (code comments, commits, replies). Concise, honest, correct him when he's wrong.
- He launches the game himself unless he says otherwise. Arm a test, tell him which instance to start, read the report after.
- Commit trailer used so far: `Co-Authored-By: Claude <noreply@anthropic.com>`.

## Repos (all in `C:\MinecraftBetaRaytracing`)

| Repo | What | Build | Version |
|---|---|---|---|
| `tekkitsmp-pt` (this) | Tekkit SMP 1.12.2 path tracer mod `tekkitpt` in `pathtracer/`, plus bots, betasurvival, music, docs, tools | `cd pathtracer; .\gradlew build -x test -x downloadFernflower` (RetroFuturaGradle, toolchains Java 8 + 16, runs on JDK 25) | 2.0.57 |
| `betapt` | Beta 1.7.3 path tracer (Babric/Fabric, Kotlin DSL) | `.\gradlew build -x test` (Gradle on JDK 21: Loom needs it) | 1.3.7 |
| `alphapt` | Alpha 1.1.2_01 path tracer (OSL) | `.\gradlew build -x test` (Gradle on JDK 25: Ploceus needs it) | 1.3.7 |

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
Other NVIDIA limits that AMD doesn't have: 8 image units per shader, numbered 0-7 (FSR 3.1's images are renumbered as they load, `render/Fsr3Bindings.java`; the SPD tile counter is a storage buffer); about 250 Vulkan device extensions, too many for LWJGL's 64 KB `MemoryStack` (enumerate onto the heap).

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

Last results (2026-11-12, RTX 5070 Ti, tests at 1280x720 in the background):
- 2.0.53 in both packs (2026-11-15). Full `everything`: Java 25 234 passed, Java 8 233 passed, 0 failed (10 min each; Ray Reconstruction with per-pixel roughness included; Dynamic Vibrance warns without NVIDIA's DLLs). A Java 25 run on 2.0.51 once crashed in Thaumic Augmentation's `RenderEventHandler.onRenderWorldLast` (ConcurrentModificationException during the block gallery): that mod's race, not ours, not seen again.
- Pipes, beds, chests, signs, AE2 blocks, screens and cables trace correctly side by side (2.0.32's AE2 screens confirmed by the scenes).
- Cable table: glass fibre carries geothermal EU 32+ blocks; insulated copper 4; gold/HV/bare copper 1; tin burns.

What 2.0.34 to 2.0.43 fixed, so it isn't looked for again:
- NVIDIA: `pathtrace.comp` instruction limit; FSR 3.1's image units (`Fsr3Bindings`); Vulkan extension lists too big for LWJGL's stack (our `hasExtensions` on the heap; on the Java 8 pack LWJGL 3.3.6's own `VkInstance` does the same, so `VkBridge.loader()` sets `org.lwjgl.system.stackSize=1024` before LWJGL 3 loads).
- DLSS: Streamline needs `PreferenceFlags::eUseFrameBasedResourceTagging` for `slSetTagForFrame` (else error 19), and works with ONE Vulkan device per process: `VkBase.kept` keeps the first device made after Streamline starts, later tracers adopt it (own command pool) and `cleanup()` leaves it alone. A second device made DLSS throw every frame until the game hung.
- Tests: `align()` searched 66 px and found false matches (this, not a camera difference, was "Minecraft's reference sits well off": the two pictures agree to the pixel); the sky reference had Distant Horizons' clouds as a second layer (`DistantHorizonsBridge.hold`); Cleanroom re-maximizes the window after start-up (`Backdrop.keepBack` restores the size); on Java 8 Distant Horizons' ~90 non-daemon threads keep the JVM alive after Minecraft's thread ends (the test exits through `FMLCommonHandler.exitJava` after 30 s); sounds are dropped while a background test runs (`PlaySoundEvent`), on top of the low master volume.
- "2.0.38 failed to load" was a window closed during loading (log: "The game window is being closed by the player"). The `Unable to construct ... Mod container` error in every Cleanroom log is BetterInvalidSession's mod id, not ours.
- Swapping jars: `.disabled` copies of the same version may already exist; never leave two `tekkitpt-*.jar` enabled.

2.0.33's iron chests under the pipes at (-49..-46, 63, 294): confirmed 2026-11-15 in a traced picture of a copy of MrMcClean's world (LiveProbe autostart `world:<save>`), no "Traced models full" line.
EntityCulling is disabled in both packs' `config\entityculling.cfg` (backup `.before-tracer`); the tracer also switches it off during its own tile-entity pass.

Open items:
1. NEXT, in this order (MrMcClean agreed 2026-11-11): (a) DLSS super resolution: DONE in 2.0.39; (b) DLSS Ray Reconstruction: DONE in 2.0.45 (see below); (c) DeepDVC: code DONE in 2.0.47 but BLOCKED (see below); (d) Frame Generation / MFG (`sl_dlss_g.h`): DONE in 2.0.54-2.0.57 (2026-11-16), and in Beta and Alpha 1.3.7. 2.0.55: `VkPresent` (disabled child window over the game window, swap chain through Streamline, Minecraft's framebuffer blitted in at `updateDisplay`), verified on J25 by capturing the child window alone. 2.0.56: DLSS-G (`NvFeatures.fgStart/fgFrameStart/pcl/fgBeforePresent`, Streamline Reflex + PCL markers replace NvLowLatencyVk when on, depth/motion tagged valid-until-present, `-Dbetapt.fg.generated=1..3`). J25 test: options accepted, status 0, but sl.log says "DLSS-G disabled: window not focused" (background test window), so generated frames are not yet confirmed (tests keep the window in the background on purpose): check in play with the window focused for the log line "Frame Generation on, 2x; ... frames presented 2". The rtx test has a `dlss-framegen` case (switched on and presenting). Both Tekkit packs have the FG DLLs (copied into J8's too). 2.0.57: Streamline frame numbers are counted for the whole game (`NvFeatures.frameCounter`): a new tracer starting again at 1 got "duplicated constants" (error 27) from Streamline and Ray Reconstruction failed.
   Beta and Alpha 1.3.7 (2026-11-16): their Vulkan side was Tekkit 2.0.33's; Tekkit's NVIDIA work since then was carried over by a three-way merge (base Tekkit 542c685, ours the pack, theirs Tekkit now): DLSS fixes, Ray Reconstruction, Dynamic Vibrance (blocked as here), Fsr3Bindings, the Vulkan window and Frame Generation, `pt_light`/`rr_guides`/`tonemap` shaders, SPIR-V recompiled per pack. Beta and Alpha have no framebuffer object, so `VkBridge.presentFrame` copies the back buffer into a texture, hooked before `Display.update()` in `Minecraft.run`. Their NVIDIA DLLs in each instance's `betapt-nvidia` now include RR and FG. Tests: Beta's AutoTest has an RTX stage (DLSS, + RR, + FG; report lines PASS/FAIL), Alpha's AlphaTest too (stage 6). Milestone 1 was (`NvFeatures.fgCheck`, J25 only: `sl.dlss_g.dll` + `nvngx_dlssg.dll` in J25's `betapt-nvidia`): the 5070 Ti says supported; needs vsync off, GPU scheduling (on), compute 2 / graphics 1 / optical flow 1 queues and extra device extensions (VK_NV_optical_flow and others, printed in the log). Looked into 2026-11-13: `docs/ProgrammingGuideDLSS_G.md` requires frames presented through a swap chain Streamline hooks (DXGI or Vulkan), Reflex through Streamline's `sl.reflex`/PCL (we use NvLowLatencyVk directly), Hardware-accelerated GPU Scheduling on, and back-buffer-sized Hudless and UI colour+alpha buffers. Minecraft presents with OpenGL through LWJGL 2 (Forge) or Cleanroom's window, so it means a Vulkan swap chain on the game's window replacing both packs' buffer swap, plus capturing the picture before and after the GUI: a redesign of the display path. Needs MrMcClean's decision before anyone starts it; (e) DLSS 5 once NVIDIA publishes the plugin (announced GTC 2026, not in SDK 2.14.16). NIS (`sl_nis.h`) only if wanted.
   The Streamline SDK 2.14.16 is in `C:\MinecraftBetaRaytracing\streamline-sdk-2.14.16` (zip, `include/`, `docs/`, `bin/x64/`; its DLLs are byte-identical to the ones in `betapt-nvidia`, the new ones NVIDIA-signed). DeepDVC (RTX Dynamic Vibrance, 2.0.47: Effects > NVIDIA RTX > Dynamic Vibrance Off/Low/Medium/High, `PathTracer.applyDvc` on the finished picture, `NvFeatures.dvcRecord` viewport 2) works, but the SDK's `nvngx_deepdvc.dll` draws "DeepDVC - DO NOT DISTRIBUTE - CONTACT NVIDIA TO OBTAIN DLLS FOR YOUR APPLICATION" across the picture (probably because our Streamline `applicationId` is 0; NVIDIA issues ids and DLLs per application). So its two DLLs are NOT in the packs; without them the tracer says "Dynamic Vibrance isn't supported here" and the test warns. Put `sl.deepdvc.dll` + `nvngx_deepdvc.dll` in `betapt-nvidia` only with a build from NVIDIA. 2026-11-15: the production model is not in the driver's NGX cache (`C:\ProgramData\NVIDIA\NGX\models` has no deepdvc folder); 2.0.54 can ask Streamline for NVIDIA's over-the-air models with `-Dbetapt.nvidia.ota=true` (off by default, MrMcClean's call to turn on). The banner text came out upside down: DeepDVC (and so DLSS and RR) get the OpenGL picture bottom-up; harmless for DLSS/RR (they matched), worth knowing.
   Ray Reconstruction (2.0.45; Effects > NVIDIA RTX > Ray Reconstruction, needs DLSS; setting `rayReconstruction` in PtSettings; `sl.dlss_d.dll` + `nvngx_dlssd.dll` are in both packs' `betapt-nvidia`): PathTracer skips its own denoiser on RR frames (`denoiseHere`), composes the noisy HDR `hdr`, `rr_guides.comp` writes normal+roughness and specular albedo, `VkBridge.dlssRR` -> `VkLive.dlssRR` -> `NvFeatures.rrRecord` (viewport 1, `DLSSDOptions` 224 bytes, offsets from the header by hand) returns HDR at window size, then `tonemap.comp` runs at window size (it samples the sky/fog picture now). On failure: `rrFailed`, the own denoiser until the next Vulkan restart. Roughness and specular albedo per pixel since 2.0.53 (open item 2).
2. DONE 2026-11-15 (2.0.52, 2.0.53): the Vulkan SPIR-V is recompiled from the current `pt_light.glsl` with glslang 16.6.0 (`C:\MinecraftBetaRaytracing\glslang-16.6.0\bin\glslang.exe`; `scripts/compile-vk-shaders.sh` finds it). Recompile after every change to `pt_light.glsl`, `pt_base.glsl` or `src/vk/glsl`: the GL tracer compiles its shaders at start-up, the Vulkan tracer only uses the .spv. Ray Reconstruction gets per-pixel roughness and reflectance: `pt_light.glsl` writes them into the albedo's and glow's spare alphas (only where a mirror ray was traced), `rr_guides.comp` turns them into normal+roughness and specular albedo (NVIDIA's EnvBRDFApprox2).
2b. Bots and local models (2026-11-16, bots 2.1.2): `tools/bot-model-eval.ps1` scores MrMcClean's Ollama models on the bots' own prompts (chat actions, line rules, facts, planner picks, speed); results and the table in `docs/LOCAL-MODEL.md` and `docs/bot-model-eval.md`. Both Tekkit packs' `tekkitbots.cfg` now use `huihui_ai/gemma-4-abliterated:12b` (backup `.before-gemma`); Qwen3.6 35B-A3B scored as well but takes 10.9 GB next to the tracer. Bots 2.1.2: survival-first planner prompt, typo-tolerant action filter (`ModelChat.plausible`/`oneOff`, a BotTest check), thinking models get a thinking budget (`LocalModel.THINKERS`). Beta/Alpha bots (`bots/Model.java`) only word lines and stay on qwen3.5:9b.
2c. Performance in MrMcClean's base (2026-11-16, copy of his world `saves\PerfCopy` in J25, LiveProbe `world:PerfCopy`, DLSS Quality, 1280x720 test window): the frame is CPU-bound (Vulkan GPU about 1-2 ms). 2.0.58: animated tiles are copied on the GPU into one grid and read back in one `glReadPixels` (one call per tile was about a fifth of a frame on NVIDIA), and the mob mesh reuses one `ChunkMesher.Group` (a new one each frame doubled its way up from 256 quads). 20.4-22.1 ms a frame before, 14.3 after the tiles, 11.5 after the mob mesh (87 fps); the same two changes are in Beta and Alpha. Next biggest (`profile` command, `tekkitpt-live/profile-<label>.txt`): mob meshing still about 15% (rebuilt every frame something moves), `VkLive.trace` 11%, the entity dry pass. A loaded bot model (Gemma 4 12B) costs about 1.7 ms: `/bot model off` frees it.
2d. 2026-11-17 evening (after the morning pause). Tested in the background, muted:
   - Beta (BetaPT) Classic Bots test 15/15: mining fixed (with no way down it walks 12 blocks off and tries again; it used to drift uphill).
   - Beta modpack: its bots are EE Balance's own copy (`modpack-repo/pack-mod`, package `eebalance.bots`; Beta PT's copy stands aside there through `BotsMixinPlugin`). That copy was Beta PT's from October: now synced (EE Balance 1.2.0, deployed to BetaPT-Modpack, BetaPTModpack, BetaPT-Vulkan-Check). Keep them in step: copy `betapt/.../bots/*.java` to `pack-mod/.../eebalance/bots/` with the package renamed (sed), keeping the pack's own BotsStation, PackBotEntity, BotChatServerMixin. Build pack-mod with Beta's wrapper: `C:\MinecraftBetaRaytracing\betapt\gradlew.bat -p C:\MinecraftBetaRaytracing\modpack-repo\pack-mod build -x test` (JDK 21). Last full modpack bot run 13/17 before the crafting fixes; the quick craft run (`classicbots-test\run` containing `craft`) 3/3.
   - Recipe crafting (Beta and the modpack, `bots/Recipes.java`): every crafting and furnace recipe read from the game (vanilla ShapedRecipe/ShapelessRecipe, ModLoader, StationAPI `Either` tag-or-item recipes; tags via `ItemStack.isIn(tag, TagEvaluationContext.DEFAULT)`, else by the tag's name). "Tess craft me a chest" makes planks then the chest; unknown words that name a crafted or smelted item become a crafting errand that gathers, smelts or hunts the raw parts. Modpack: 2,758 recipes (2,014 modded).
   - Tab list and Bots page work with whichever bots copy runs (`bots/ActiveBots`). Tests muted (`bots/TestQuiet`: music and sound to 0 in memory, put back before the game closes; Tekkit pack test and bot test lower the sound engine's master volume in front too).
   - Tekkit whole-pack quick test (J25): bots 82 passed, 3 failed (two talk checks where an event line came in as the answer; the new quest coverage check). Tracer 126 passed, 16 failed: 12 RTX "same scene as base" were chat lines left on the base picture (chat now cleared before the RTX shots), 4 "Options didn't open" (GuiOptions now opened with the game menu as parent). Rerun of those parts: menus 23/23 (Options with the Bots... button at every GUI scale; the test had been closing Options itself), RTX all passing, bots Machines 9/9 including the treetap step (3 Sticky Resin).
   - Tekkit bots: quest coverage check (`bots know a way to every quest item and place`, plus pack coverage by mod: 2,367 of 5,236 items, 45%). Water and lava buckets now priced (the planner could already fill them). New and tested: tapping IC2 Classic rubber trees for sticky resin (resin found by its ore name itemRawRubber) (`Knowledge.findTapping`, Planner `TAP`, `Make.Tap`, test step "tap a rubber tree for resin").
   2026-11-18: Beta modpack bot test 17/17 in 173 s (the no-pause fix works: Beta paused single player behind other windows). Tekkit bots: Galacticraft's compressor used as a crafting station (`Knowledge.stationFor`, coal every 4 crafts; test "Galacticraft compressor makes a plate" passes with Compressed Iron), recipes that leave `getIngredients()` empty are read through their own `getInput()` (`Knowledge.ingredientsOf`, used everywhere), the turtle quest now asks for `computercraft:turtle_expanded` (quest book version 4), and the coverage check says why each gap is one (`Knowledge.whyNot`, down the chain).
   2026-11-18 later: bot navigation from open source ideas (reference clones were read only; Baritone is LGPL-3.0 so ideas only, mineflayer-pathfinder and AltoClef are MIT and credited in the javadocs).
   - Classic Bots (Beta, Alpha, modpack copy): own A* navigator `bots/Nav.java` replaces Beta's mob path finder (40 blocks, recomputed every 2 s): tick costs (Baritone's walk/swim/ladder figures, falls from gravity), diagonals past open corners, steps, drops (3, any depth into water), swim, ladders, wooden doors, dig through, dig a step down, pillar; planned in slices (500 nodes a tick, 6000 max); the current route costs half; x1.5 near hostile mobs; best partial path; routes shortened to the corners a straight walk can't skip; replanned only when the goal moves, the route runs out or a block on it changes. `BotEntity.walkTo` follows it and digs or pillars where it says (`work`); `Brain.digTicks` (best tool carried). Survival reflexes first each tick (`Brain.survive`, AltoClef's idea): out of lava and fire (water first), up for air, out of a block it is stuck in (Beta; Alpha's entity already does that). Results: Beta 17/17 in 209 s (wood 18 s, was 28; mining 24 s, was 57); modpack 17/17 in 184 s (cobblestone 25 s, was 41); Alpha 15/15 in 384 s, then 13/15 (base chest not found, then the chore; seen before, flaky). Alpha's game window stays open after its bot test (far terrain thread keeps logging): close that test game by its PID.
   - Tekkit bots (fork session, commit b5c14f5): falls timed with gravity, ladder costs, the path it was on costs x0.5, x1.5 near hostile mobs, nodes reopen only for a > 0.01 improvement, straight runs shortened (`Navigator.shorten`), the next part of a partial path searched while walking (`ahead`). Bot test `quick only=working,machines` on J25: before 14/15 in 323 s, after 15/15 in 144 s and 158 s (chop 6 logs 22 s, was 45).
   2026-11-18 evening, all tested in the background: Alpha bot test never pauses behind other windows (`pauseGame` cancelled, as in Beta) and closes its game like the Alpha test (running = false, System.exit 15 s later); base chest spot kept out of the bot's own body, searched out to 5 blocks and 3 up or down, and only reported once placed; bot test field search in 8 directions and the player put on the surface before the build step (an earlier step could leave it in the bot's mine). Final: Alpha 15/15 in 244 s, Beta 17/17 in 211 s, modpack 17/17 in 164 s. Tekkit whole-pack quick test: tracer 142/0, bots 85/87 (the diary check now takes the model's own wording; the quest coverage check stays failing on purpose until the 11 gaps below are done). Runner that launches one game at a time and only reports a fresh log: scratchpad `botrun2.ps1` (launching three games at once through MultiMC dropped one).
   NEXT, in order:
   (1) Quest gaps left in Tekkit, each its own machine (the coverage check names the chain): Galacticraft Circuit Fabricator (powered; Basic Wafer, which the Compressor itself needs, so compressed iron, oxygen gear, launch pad) and NASA Workbench (rocket, then the Moon); Thaumcraft research and infusion (salis mundus, Thaumonomicon, goggles); Forestry Carpenter (impregnated casing for the apiary); Mystcraft Bookbinder (linking book); IC2 UU-Matter (advanced solar panel). Pack coverage: 45% of 5,236 items.
   (2) Frame Generation in a focused window ("frames presented 2"): needs the window in front, so only with MrMcClean's go-ahead.
   (3) 8,800 gallery blocks "not drawn by Minecraft in time": the old Nothirium terrain problem (docs/NEXT-RUN.md). DeepDVC still blocked on NVIDIA's DLL permission.
   (4) Beta skin: both plain Beta and the modpack show normal skins in the pose pictures; ask MrMcClean what looked wrong.
   (5) GitHub: the contributors sidebar still listed aMrMcClean2001 right after the history rewrite (commits all show MrMcClean1); check it later, else ask GitHub Support.
   Test helpers: `classicbots-test\run` (word `craft` = quick crafting check), `classicbots-test\debug` (debug log incl. `debug order`, `debug craft`, recipes not read), `classicbots-test\showlist`; Tekkit `tekkitbots-test\run` = `quick only=machines` (sections, also when chained with `tekkitsmp-test\run`).
5. Test noise left: about 230 gallery colour warnings of 14,000 blocks, and about 9,000 gallery blocks "not drawn by Minecraft in time" (its renderer doesn't keep up, so those are checked on the traced side only); crops traced a little darker on the OpenGL tracer (one scene miss on Java 8).
6. Audit leftovers: done in 2.0.51 (Beta config, simulate switch, VkProbe, CI builds music, NEXT-RUN.md marked). Left as they are on purpose: the ~130 empty catch blocks (nearly all optional mods read by reflection; each would need its own look).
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
