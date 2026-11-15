# Changelog

## Path tracer 2.0.52 and 2.0.53 (November 2026): Vulkan shaders up to date, Ray Reconstruction guides

- The Vulkan tracer's compiled shaders were from before 2.0.34's lighting restructure; recompiled (glslang 16.6.0), same picture.
- Ray Reconstruction gets each pixel's roughness and reflectance (water, glass, ice, metal blocks, diamond, obsidian, wet ground), so it keeps mirror surfaces sharp instead of treating everything as matte.

## Path tracer 2.0.51 (November 2026): clean-up

- The Beta tracer's leftovers are gone: the benchmark, multiplayer and autotest settings in `betapt.properties` (no longer read), the "simulate no Vulkan" switch, and the unused Vulkan probe and its shader. Effects > "Test at title screen" cycles Off, Quick, Full.
- The block gallery no longer flags blocks that have no texture in the pack itself (Minecraft draws them as the purple and black checkerboard too, e.g. Debark's stripped Aether logs).
- GitHub Actions builds Pack Music too.

## Path tracer 2.0.47 to 2.0.50 (November 2026): RTX Dynamic Vibrance, test window

- RTX Dynamic Vibrance (Effects > NVIDIA RTX: Off, Low, Medium, High): NVIDIA's AI vibrance filter on the finished picture. It needs NVIDIA's own `sl.deepdvc.dll` and `nvngx_deepdvc.dll`; the ones in the public Streamline SDK draw a "do not distribute" banner, so the packs don't include them and it reports "isn't supported" until real ones are in `betapt-nvidia`.
- Tests in the background keep the window at 1280 x 720 even when the loader replaces its window after start-up (Cleanroom did, and one run went full size).

## Path tracer 2.0.45 and 2.0.46 (November 2026): DLSS Ray Reconstruction

- DLSS Ray Reconstruction (Effects > NVIDIA RTX, with DLSS on): NVIDIA's denoiser trained for ray tracing denoises and upscales in one go, in place of the path tracer's own denoiser. Needs `sl.dlss_d.dll` and `nvngx_dlssd.dll` (Streamline SDK 2.14.16) in `betapt-nvidia`. The RTX test checks it at DLAA and Quality.
- FSR and DLSS took moving mobs' motion from the frame before (the motion pass read last frame's geometry).

## Path tracer 2.0.34 to 2.0.44 (November 2026): NVIDIA

Developed on an AMD card until now; these make it work on NVIDIA (tested on an RTX 5070 Ti).

- The OpenGL tracer's main shader didn't build on NVIDIA ("too many instructions") and that switched the whole tracer off. The bounces are one loop and the three reflection rays share one call, so it builds, and in 20 s instead of 33.
- The Vulkan tracer starts on NVIDIA (it ran out of stack listing the card's 250 extensions).
- FSR 3.1 builds on NVIDIA (8 image units a shader: its images are renumbered as they load).
- DLSS works, in every mode, with Reflex, shader execution reordering and opacity micromaps: Streamline is told about frame-based tagging, and one Vulkan device is kept for the whole game (changing the DLSS mode or the window size made a second one, and the game died).
- Tests run in the background: a 1280 x 720 window in the corner behind the others, focus handed back, no mouse grab, keys and clicks ignored, sound off. Pictures are written on background threads (a full run takes about 10 minutes instead of 16), and a test stops after start-up if the tracer didn't start.

## Path tracer 2.0.3 to 2.0.33, Tekkit Bots 2.1.0 and 2.1.1 (November 2026)

- 2.0.26 to 2.0.33: wall torches and other tilted models, BuildCraft pipes textured as tubes, beds and chests no longer vanish (EntityCulling), AE2 screens (layered faces flattened into one tile), busy bases keep their nearest models (1024 models, 16384 boxes), a hitch log (`tekkitpt-hitches.log`), Distant Horizons' fade and clouds set while tracing. Tests: eye-level scenes against Minecraft's picture, sky, power, IC2 cables; testing is off by default every launch.
- NVIDIA RTX extras, all optional: DLSS, Reflex, shader execution reordering, opacity micromaps, with their own test part (`rtx`, `everything`) and report.html.
- Performance: no GPU wait every frame unless Low latency is on; Vulkan's settings kept on the CPU.
- Light blocks seen directly show their own texture; crops and other sheet models traced as sheets.
- 2.0.12 to 2.0.17: under Cleanroom (Java 25) the Vulkan tracer runs on the game's own LWJGL; mob textures (up to 1024); dropped and held items traced texel by texel; player skin overlays; Distant Horizons terrain in the right place behind the traced world.
- 2.0.3 to 2.0.10: your hand and held item take the traced light; tile-entity models no longer jiggle; the test survives a hard crash in the gallery; OpenGL pixel state reset before every upload.
- Tekkit Bots 2.1.0 and 2.1.1: bots build houses, towers, walls and castles from shared plans, farm wheat, and reach 6 blocks out when building.

## 2.0 (release)

Path tracer 2.0.2, Tekkit Bots 2.0.1, Pack Music 2.0.0, Beta Survival 2.0.0.

- Last full test on MrMcClean's GPU: 143 passed, 0 failed (every block state, mob, item, dimension, menus, keys, presets, the Vulkan check), in 21 minutes. Warnings left are small colour differences on about 2% of blocks and a few mobs drawn by their own renderers (listed in NEXT-RUN.md).
- Quarry frames and other joined blocks confirmed joined in the traced picture.
- The Alpha 1.1.2_01 resource pack checked with the tracer: it loads with no missing textures, and the traced world takes its textures. Turn it on in Options > Resource Packs (it's in the instance's resourcepacks folder and the release folder; alpha-pack/ rebuilds it).
- Testing off at start-up: the live probe folder is renamed tekkitpt-live.off (rename it back, with an `autostart` file in it, to run the test again; docs/TESTING.md).
- Quieter log: the list of joined blocks only with capture debugging on.

## 2.0.1

- Vulkan path tracer test: `vulkan` in `tekkitpt-test/run` checks about 48 tricky blocks traced against Minecraft's picture (colour, brightness, shape and texture), lights at midnight, noise and smearing, frame time and Distant Horizons, and saves `vk-blocks-compare.png` (docs/TESTING.md). Also part of the tracer's quick and full tests.
- Live probe and autostart test: with `.minecraft/tekkitpt-live/autostart`, the game goes straight into the tracer's test world, runs the Vulkan block check and stays there taking commands from `commands.txt` (pictures, Minecraft-vs-traced pairs, camera, server commands, pixel colours, perf), so the tracer can be looked at and fixed while it runs (docs/TESTING.md).
- Vulkan test: waits long enough for Minecraft's own picture (it was comparing against an empty sky). Blocks that join their neighbours are placed as a short run and a corner, so the joins show.
- `full` in `tekkitpt-live/autostart` (or the full pack test) checks everything in the pack: every block state, every mob, every item (one variant each, as dropped items), lights, menus, keys, presets, the Vulkan check and every dimension. Mobs and items go a page of 24 at a time, Minecraft's picture over the traced one, saved as mobs-N-compare.png and items-N-compare.png with the flagged ones boxed.
- Chests, signs, engines and other tile-entity models jiggled while you moved: their boxes went back into the world from the camera's position read at another moment of the frame. They now use the exact point they were drawn from.
- Test progress: the window title shows the percentage, the part and the time left ("Path tracer test 42% - Block gallery - 6 min, about 8 min left"), also in `tekkitpt-live/progress.txt`.
- Faster full test: gallery pages of 96 blocks instead of 60, only the page's chunks rebuilt for Minecraft's picture (instead of waiting for its renderer to notice), shorter settling, at most three looks for Minecraft's picture.
- Test fixes from the first full run on MrMcClean's GPU (95 passed, 13 failed, 871 warnings): every mob was flagged as not traced because the check looked at the server's copy of each mob (they are traced); blocks Minecraft itself draws with its missing texture are no longer flagged; mob and item pages wait for Minecraft's floor before its picture.
- From the second full run (685 s, 92 passed, 3 failed): blocks whose model still had Minecraft's missing texture on a face after every other try (Railcraft tank valves, Thaumcraft's infernal furnace, Thaumic Wonders' machines, Galacticraft machines, chisel voidstone, IC2 pixel foam, purple glazed terracotta and so on) take the block's particle texture or another face's instead of purple.
- Performance: animated block textures (1,279 in Tekkit: water, lava, fire, machines' screens) were copied into the tracer's texture grid all of them every other frame, over a thousand GPU copy calls a frame on the game's own thread. Now only the ones whose animation frame changed, once a game tick (interpolated ones like water and lava still every tick).
- Profiler: the probe's `profile <seconds> <label>` samples the game's thread every 2 ms and writes profile-<label>.txt (what's running, and how much time each mod and method is on the stack). The autostart test ends with one profile with the tracer on and one with it off. perf.csv measures real frame time (it read the tracer's own, stale when it isn't drawing).
- Third full run (1263 s, 88 passed, 0 failed): test noise removed: light blocks in the Vulkan check only count a missing texture (they glow), dropped items (they spin) too.
- Fruit leaves (Forestry, ExtraTrees): traced green with the leaf colour; the fruit overlay's colour (the model's second tint) was taken for the whole block.
- "Paler strong colours" was the test's measuring: a large orange concrete floor traces as vivid as Minecraft draws it (checked with the probe). The gallery measured almost the whole block, edges included, where the block blends with the floor; it now measures the middle only.
- Probe: `set <setting> <value>` changes a tracer setting while it runs (denoise false, renderScale 0.75...).
- Test: floors are stone everywhere, and a spot where Minecraft's picture doesn't show that floor (sky, the void, or the flat world's grass far below: its chunk wasn't drawn yet) is looked at again (only that area rebuilt) and otherwise counted as not compared, instead of flagged. That was most of the remaining flags (the Vulkan check's 17, mob page 0). Mobs that never reach the client (dummies, projectiles) are skipped.
- Performance measured while the tests and the game run: `tekkitpt-live/perf.csv` every 2 seconds, and a PERF line per test part in the report.
- Path tracer: modded blocks that join their neighbours (BuildCraft quarry frames, Thaumcraft tubes, Galacticraft wires and pipes, modded fences, walls and panes, Railcraft signals and so on: about 150 in the pack) are now read at each place with their joins, the way doors are. Quarry frames were drawn as separate boxes instead of joined beams.
- Bots on VoxelMap's map: each bot is a waypoint ("[Bot] Ash") on the world map (M) and the minimap, following it. On by default; `showOnMap=false` in tekkitbots.cfg turns it off.

## 2.0.0 (full release)

Everything below from 0.2.0 on, plus what's in this section. All four of our mods are now version 2.0.0: Tekkit Bots, Tekkit Path Tracer, Pack Music and Beta Survival (the jars are named -2.0.0; the old ones are disabled in the instance).

Test results for this release (cloud, software rendering, tracer part limited to keys and presets for time): Pack Music 9/9, Beta Survival and Beta combat 12/12, bots 80 of 81 (the one failure, "bring me 3 cobblestone", timed out once and passed in the three runs before it), path tracer keys and presets 16/16 with 5 key warnings left in that cloud instance (its own settings). The full tracer part runs on MrMcClean's GPU.


Whole pack
- One full quick test: an empty file `.minecraft/tekkitsmp-test/run` (or `-Dtekkitsmp.test=quick`) runs Pack Music's checks, the bot test (with the bot menu, and the model planner when Ollama is running) with Beta Survival's and Beta combat's checks, then the path tracer's quick test (with Distant Horizons and a check of every key pair), and closes. `python tools/test-summary.py <latest.log>` sums it up. See docs/TESTING.md.
- Keys: no two mods share a key any more. Our defaults: H bots (tap: menu, hold: order wheel), J quests, Y music, F6/F12/End/F10/Insert path tracer. New instances move other mods' clashing keys by themselves at the first title screen, from a table plus a pass that moves any clash left to the next free key. `tools/keybinds.py` moves other mods' clashing keys to free keys that fit (train controls on the arrows, minimap zoom on = and -, Thaumcraft's on [ and ], and so on) in an existing instance, keeps a copy of the old options.txt, and `--check` lists any clash. New instances get the same moves by themselves at the first title screen (only keys still on their defaults; config/tekkitbots-keys.done marks it done). Table in docs/INSTALL.md.

Path tracer
- Distant Horizons: when DH wasn't ready on the first frames after joining a world, the far terrain was switched off for the whole session ("far terrain stopped while path tracing" in MrMcClean's log, 10/30). It now skips those frames and keeps trying; it only stops after about 10 seconds of failures, and logs the reason once.

Bots
- Quick order wheel: hold H, move toward an order (follow, stay, come, protect, go home, skip that, get unstuck, stop), let go. It goes to the bot you look at, or the nearest one.
- Learned chores: the third time a player asks a bot for the same thing, it offers to keep a stack ready ("keep me stocked"); it then keeps 16 on hand (learnChores).
- Shared team knowledge: a bot looking for a block asks its teammates' memories before searching.
- Learned choices: the planner's experience with each way of getting things now gives ways it has hardly tried a small, fading bonus, so one bad try doesn't rule a way out for good.
- Diplomacy lines are in the bot's own words when the model is running.

Pack Music
- Self test (part of the full quick test, or `-Dpackmusic.selftest=true`).

## 0.2.1

Bots
- Machine chunk loading covers more mods, each switchable in tekkitbots.cfg (section machines: keepMachinesLoaded, buildcraft, ic2, forestry, extraMachines, chunkRadius, maxMachines, maxChunks). Only the machine's own chunk is loaded by default; pumps, fillers, builders, IC2 miners and pumps and Forestry farms get 1 chunk around them, BuildCraft quarries 2. Cables, pipes and fences don't count. Machines next to each other share chunks, every machine gets its own chunk before any radius, and the total stays under maxChunks (96). extraMachines takes your own lines, like `railcraft:*=0` or `!ic2:*generator*`; the first rule that matches wins. /bot machines shows the count and the budget.
- Trader and technician jobs: the trader walks up to players every so often with an offer; the technician runs machine recipes (macerating ore and the like) and gathers what they need.
- Haggling: "how about 2", "3 then" counter-offers, up to three rounds; how far a bot comes down depends on its greed and what it thinks of you.
- Chores on request: "haul ore home", "keep mining", "keep chopping", "stop the chores". Saved with the bot.
- Factions: bots propose alliances to factions they like and warn ones they don't; "accept alliance". /f claimbase [radius] claims the blocks of a base you built before claims existed.
- A bot that isn't allowed to break something says why (whose claim, or who placed it).
- Bases: "set up a base" / "set up a workshop" (also a button in the bot menu): a shelter if it has no home, then a chest, crafting table and furnace (crafted if it has none), a bed, and every machine it carries put down at home. A technician makes a macerator first. Bots already craft and run IC2 machines with a generator they put down; they now also use a machine of the right kind that's already within 24 blocks (theirs, the base's, a teammate's) instead of putting down another.
- Permissions and grief (tekkitbots.cfg, protection): othersChests and othersMachines (never, team or anyone; default team: only their faction's and allies' things), protectPlayerBuilds (on), playerGriefProtection (off: when on, players can't break what someone outside their faction placed, even outside claims), allowGrief (off: when on, nothing outside claims is protected). Claims always hold. Per-bot switches stay in /bot perm.
- Fixes: a bot that couldn't get back to where it died tried again forever, which kept it from everything else (portals, machines, orders) and cost the most time per tick; it now gives up once. No recovery trip for deaths in the void, lava or fire (the things are gone). "I left something alone" only explains what stopped the task it was on.
- Fleeing runs toward a teammate first, then home if that isn't toward the threat, and pillars up when it can't get away.

Beta Survival
- The self test checks Beta combat too (gamerule, no cooldown, no crits, the cooldown back with it off), puts the world's gamerules back afterwards, and only stops the server on a dedicated server.

Testing
- One full quick run: `-Dtekkitbots.test=quick -Dbetasurvival.selftest=true`, then `python tools/test-summary.py <latest.log>` (docs/TESTING.md).

## 0.2.0

New mods in the pack: Corail Tombstone 4.7.6 (death chests; 4.8.0 is packaged without its access transformer and crashes Forge on world load), Distant Horizons 3.3.3, Modern Beta 1.10.3 and Release Plus 1.10.0.1 (updated), MixinBooter 11.18 (Distant Horizons needs 11.8 or newer), and Pack Music 1.0.0 (new, ours).

Bots
- Machines keep working with nobody near: BuildCraft pumps, quarries, mining wells and flood gates keep their chunks loaded in any dimension, single player and servers, on by default (more mods and a chunk budget in 0.2.1). /bot machines lists them. Tested: a pump's chunk is held and let go when the pump is removed.
- After dying, a bot goes back for its things before anything but staying alive and players' orders: it gears up a little, waits for daylight if mobs killed it at night, brings teammates if a boss or player did, crosses dimensions, and opens its grave or picks its things up. "leave it" cancels; "go get your stuff". Saved with the bot. Config: recoverDeaths.
- "skip that" / "cancel that" (or /bot cancel <name>) drops the task and leaves that quest for 15 minutes. "get unstuck" (or /bot unstuck <name>), and bots notice by themselves when they haven't moved for a minute while going somewhere (autoUnstuck; unstuckTeleport as a last resort).
- /craft [count] <item> (and /craft ? <item>): multi-level crafting from your inventory, the parts first; 3 x 3 recipes need a crafting table close by (playerAutoCraft).
- The model picks what a bot does next from the things it really can do (modelPlanning, serverModelPlanning, planSeconds); the scripted checks still decide what's allowed, and survival and orders come first.
- Bots learn each player's shorthand: words not understood followed by a rephrase, or "no, I meant ...". "forget how I talk" clears it (learnPlayers).
- Requests in steps: "get some iron, then come here", "... and bring it to me".
- Lessons: a death becomes a one-line lesson (in the model's words when there is one) that goes into later plans (maxLessons).
- Bot menu on B: pick bots (shift for several), orders, jobs and quests, team and admin buttons, and what the bot is doing. Each button sends the same words as chat.
- Distant Horizons: bots read its far terrain when exploring (keep out of the sea, steer away from sheer climbs, prefer new biomes). Asked in the background; DH can't be waited on from the server thread (useDistantHorizons).
- Language: allowProfanity (off), slurs and the like never said whatever the settings, "no swearing around me" per player, smallTalk (off), logPrompts (off).
- Jobs described in other words ("can digging ores be your job from now on?") are understood without the model.
- /bot model use <model> [url] [api]: swap the model while the game runs; saved to the config.
- Default models from out-of-game tests: PC bonsai-2:9b (8/9, 3.2 GB, leaves graphics memory for the path tracer), Pi granite4.2:3b (7/9, 2.2 GB, the most accurate small one).

Path tracer
- The hand-light probe and the exposure were read back from the GPU every frame with a plain read, which made the CPU wait for the whole GPU queue (the Vulkan frame included). They're now read from a ring of three buffers with fences, newest finished first, never waiting.
- The CPU-wait hand-off (picked on MrMcClean's PC: 27 ms a frame against 38 with semaphores) waited with glFinish for all of OpenGL's work before each Vulkan frame. It now waits only for a fence set right after the tracer's last read of Vulkan's pictures, so the rest of OpenGL's frame (mobs, hand, HUD) runs on while Vulkan traces.
- Distant Horizons: DH's far terrain is drawn first, then the traced world over it (everything the rays hit, and the sky only where DH drew nothing), with Minecraft's lightmap on. Drawn after the tracer, DH's terrain landed in front of near blocks as dark streaks. The path tracer draws the render distance and DH's far terrain fills in behind it (betapt.dhMode far, default; off). Tracing DH's terrain (trace) isn't built yet.

Beta Survival 1.1.0
- Beta combat, on by default, per world (gamerule betaCombat): no attack cooldown, no sweeps, no critical hits, Beta knockback, each its own setting (config/betasurvival_combat.cfg). The Create World button cycles Beta rules ALL / SURVIVAL / COMBAT / OFF.

Pack Music 1.0.0 (new)
- A music player on Y (or the Music button on the title and pause screens): play, pause (restarts the track), skip, previous, volume, shuffle, the gap between tracks, and a playlist for each place (title screen, overworld, creative, underwater, Nether, End, Aether, Twilight Forest, other, credits) with each track on or off. Classic Minecraft and Aether music are mixed in by default, Twilight Forest's too. Records still play. Saved in config/packmusic.json.

## 0.1.2

- Path tracer: entities and tile entities far away or behind the camera are no longer re-drawn for capture every frame (mobs past 96 blocks, tile entities past 48). The Perf log line now shows averages for the interval (send, trace call, mob record time, sync mode, mob uploads) instead of a single frame.
- Path tracer: mob boxes are only re-uploaded when they change.
- Bots: take a bot off quests and keep it on its job. In chat: "stop questing", "take a 30 minute break from quests", "no quests for an hour", "you're our miner full-time", "go back to questing", "are you on quests". Command: `/bot quests [name] [on|off [role]|pause <minutes>]` (admins, or the bot's teammate). Saved with the bot. Off quests, a bot with a job works it full-time instead of every 4 minutes.
- Bots: better footing. A bot stuck on a corner, fence post or mob backs off to one side before searching again (longer each time at the same spot), and one knocked or fallen off its path searches again at once instead of walking into a wall.
- Path tracer: your last run showed OpenGL waiting about 20 ms a frame on the Vulkan tracer, which itself only took about 5 ms: the hand-off between them was the cost, not the tracing. Now the first few seconds in a world try both hand-offs (GPU semaphores, and the CPU waiting) and keep the faster one; the log says which ("Vulkan hand-off: ..."). Force one with `-Dbetapt.vk.sync=gpu` or `-Dbetapt.vk.sync=cpu`.
- Path tracer: double chests have their texture again. Their 128 x 64 texture didn't fit the 64-wide mob skin layout, so they were drawn in one flat colour; it's now scaled into a layer like any other.
- Path tracer: doors look right. Each half of a door keeps only part of its state, so drawn on its own the bottom half came out as a whole block; doors are now read from the world, like blocks with tile entities.

## v0.1.0 (October 2026)

First public version.

### Tekkit Path Tracer 0.1.0

- **The traced world:** every block state's shape and textures are read from its baked model, so modded blocks trace the way they look.
  - Water, lava and modded fluids appear in their own colours.
  - Biome grass and leaf colours, sky, sun, moon and clouds.
  - Block lights take their texture's colour.
- **Blocks whose look comes from their tile entity:** Forge Multipart and microblocks, ProjectRed, Chisels & Bits, Charset, and machine facings. These are read from the world block by block into spare rows of the block table.
- **Traced mobs and tile entities:** chests, signs and modded machines' moving parts. These are model boxes recorded from Minecraft's renderers each frame, plus quads that renderers, items and display lists draw directly. They cast shadows and show in reflections.
- **Two tracers with the same denoiser and AMD FSR 3.1 upscaling:** Vulkan hardware ray tracing (the default where available) and OpenGL 4.3 compute.
- **Fog:** starts at 1.12's distance.
- **Keys:** keys that clash with another mod's move to free ones at first start.
- **The window:** a normal window that fills the screen.
- **Performance:** Vulkan no longer re-sends the mob mesh when nothing moved (each send waits for the GPU's last frame); Auto quality stops lowering the picture when a lower level isn't faster; the Perf line in latest.log now splits the CPU time (send, trace call, GL/Vulkan sync mode, mob uploads).
- **Full pack test on the RX 7900 XT:** 42 passed, 0 failed over 22,547 block states from 78 mods, 11 dimensions, menus, keys and presets. The gallery's colour check no longer flags purple blocks (purple wool, magenta shulker boxes) as missing textures, or blocks Minecraft's own picture hadn't drawn yet.
- **Fixes from the full test:** blocks that can't make their tile entity bare (Project Red's machines) are left out of the gallery; a Galacticraft laser turret placed without an owner crashed the server (the gallery now leaves out blocks that can't be saved bare), and Project Red machines printed an error every frame while being read.
- **The pack test:** start-up, a block gallery compared with Minecraft's renderer, lights, mobs and tile entities, menus at every GUI scale, key clashes, presets, and every dimension.
- **Not on 1.12 yet:** the traced first-person hand, traced light on particles and rain, and LabPBR resource packs.

### Tekkit Bots 0.1.0

- **Joining:** bots join as real players, are saved like players and respawn. Each keeps only 25 chunks loaded.
- **Getting around:** pathfinding with digging, pillaring, bridging, swimming, ladders and doors.
- **A planner on the pack's real recipes, smelting and block drops:** chop, mine, branch-mine, craft, smelt, hunt and fill buckets.
- **Survival:** eat, fight, flee, wear armour, build a hut, sleep, store spare things.
- **Quests:** a quest book shared with players, with team sharing: 96 quests in 11 chapters, including bosses.
  - For players: a book screen on J, with tracking on screen and "Ask a bot" to send a teammate bot for what a quest needs.
  - Without the mod on the client: `/quests info|track|help` in chat, with progress over the hotbar.
- **Other dimensions:** bots go to the Nether, the Aether and the Twilight Forest on their own, building and lighting portals the way players do (obsidian cast from lava when needed), and come home through the portal they arrived by. The End uses a portal someone found. Each dimension can be switched off for bots.
- **Bosses:** `bossMode` never, group (the default) or solo. Bots gear up, rally teammates, and fall back to eat mid-fight.
- **Machines:** IC2's macerator, extractor and compressor, powered by a generator the bot places and fuels.
- **Chat:** orders, item requests, questions, team-ups and trading (ProjectE EMC prices).
  - Proximity chat.
  - Bots talk to each other and help each other.
  - When a player goes through a portal, bots following them go too.
- **Learning:** how each way of getting things went, danger spots, what each player keeps asking for, personality drift, and shared team knowledge.
- **Factions, claims and anti-grief:** player-placed blocks are protected, there's a rollback log, and each bot has permissions.
- **An optional local AI model for chat:** Ollama or LM Studio, `qwen3.5:9b` by default. It's on in single player, and bots fall back to scripts when it isn't there. Actions the model picks only run when the player's words point at them.
- **Chat from playing it:** loose wording ("get some wood guys", "a lot of wood for Cody"), group orders ("2 farm wood", "the other 2 go mining"), "protect me", "what are you all working on?"; requests from players are brought to them; a bot answering you by name is heard however far away it is; the model no longer addresses itself or makes up coordinates; followers spread out instead of piling onto you; "Something to eat" takes any food.
- **Talking:** answers to "how do I make X?", "what should I do next?" and "what did you do today?" from the pack's own data and the bot's diary; jobs ("you're our miner") and manner ("be quieter") given in chat; with the model, memory of the conversation and of each player, reactions to events in the bot's own voice, and a language filter.
- **A server model setup for multiplayer and the Raspberry Pi:** off until enabled. `qwen3.5:2b-q4_K_M` in about 2–2.5 GB, one request at a time, players first, a cap per player, a short queue, and a shared prompt that model servers can reuse.
- **Scaling settings** for servers and the Raspberry Pi.
- **The bot test.**

### Beta Survival 1.0.1

- Beta 1.7.3 survival rules for 1.12.2.
