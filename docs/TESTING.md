# Testing

Each mod has an in-game test that builds a world, checks itself and writes a report. Use these after updating the pack or the mods.

## Full quick test (everything in one run)

One run checks the whole pack: the path tracer, Distant Horizons behind it, Pack Music, the bots (with the bot menu, machine loading, /craft and the model planner when Ollama is running), Beta Survival and Beta combat. Start it either way:

- Make an empty file `.minecraft/tekkitsmp-test/run` in the TekkitSMP instance and start the game. The file is used up, so the next start is normal.
- Or add `-Dtekkitsmp.test=quick` to the instance's JVM arguments (Edit > Settings > Java), and take it out afterwards.

Leave the game alone while it runs. In order:

1. Pack Music checks itself at the title screen (tracks found, play, pause, play again, skip, volume, a track switched off for one place, the settings file) and puts your settings back.
2. The bot test (a fresh survival world, every section), with Beta Survival's and Beta combat's checks when that world starts, then back to the title screen.
3. The path tracer's quick test (its own creative world: start-up, a few blocks per mod, lights, mobs, menus, every key pair for clashes, presets, dimensions, and Distant Horizons drawing behind the tracer).
4. The game closes.

The bots go first: a world made after the tracer's flat test world came out with different terrain, and two portal checks failed there.

Then:

```
python tools/test-summary.py "%USERPROFILE%\Desktop\MultiMC\instances\TekkitSMP\.minecraft\logs\latest.log"
```

It prints each part's passes and failures (and anything skipped, like the model check with Ollama off) and exits 1 if anything failed or didn't finish. Each part also writes its own report (`tekkitpt-test/` and `tekkitbots-test/`).

Outside this run:

- **Model prompts:** `tools/modelcheck` against a running Ollama (`ModelCheck2`, see its README), about a minute on a GPU.

What the newer bot sections check:

- **Recovery:** a bot dies with its things and goes back for its grave, "leave it", getting unstuck when boxed in, "skip that", multi-level crafting.
- **Learning:** shorthand learned from a rephrase, "forget how I talk", a request in steps, a prompt-injection line ignored, lessons from failures.
- **Machines:** a pump's chunk is kept loaded, then let go when the pump is gone; the radius rules for BuildCraft, IC2 and Forestry.
- **Extras:** haggling over a trade, chores on and off, the technician's machine job, `/f claimbase`, the othersChests / allowGrief settings, "set up a base".

## Live probe and autostart test (for fixing the tracer with Claude)

Off by default every launch. It is on for one launch when the folder `.minecraft/tekkitpt-live` has a file `arm` in it at start-up (the file is used up), or when the folder exists and a path tracer test is armed. An instance whose folder is still named `tekkitpt-live.off` (the 2.0 release) needs it renamed to `tekkitpt-live` first.

While it is on, the game reads `commands.txt` from it every half second, runs the commands and deletes the file. Answers go to `log.txt`, pictures to `shot-<name>.png`. The game keeps running when you alt-tab away.

Performance is measured the whole time: while the folder is there, `tekkitpt-live/perf.csv` gets a line every 2 seconds (fps, average and worst frame, Vulkan GPU and CPU time, send and trace-call time, hand-off, resolution, render distance, position, and which test part is running), and every test report has a PERF line per part.

Autostart: a file `tekkitpt-live/autostart` makes the game go from the title screen straight into the tracer's test world, run the test parts named in it (`vulkan` if it's empty; any of gallery, lights, mobs, items, menus, keys, presets, vulkan, dims; `full` for everything: every block state, every mob, every item, every dimension), copy the report and `vk-blocks-compare.png` into `tekkitpt-live`, and stay there taking commands. Rename or delete `autostart` for normal play.

| Command | What it does |
|---|---|
| `shot <name>` | picture of the screen as it is |
| `both <name>` | Minecraft's own picture, then the traced one from the same view |
| `tracer on` / `tracer off` | switch the tracer |
| `look <x> <y> <z> <yaw> <pitch>` | put the camera there and hold it; `free` lets go |
| `wait <frames>` | let frames render first |
| `cmd <command>` | a server command (`time set 18000`, `setblock ...`) |
| `pixel <name> <x> <y> [radius]` | average colour at a point of an earlier picture |
| `perf` | frame time, GPU and CPU time, hand-off, stages |
| `info` | position, what you look at, the tracer's state |
| `gui` | close the pause menu or chat |

## Vulkan path tracer test (quick, about 2 minutes on the GPU)

For the Vulkan tracer's bugs. Put `vulkan` in a file `.minecraft/tekkitpt-test/run` (or `-Dtekkitpt.test=vulkan`) and start the game. It makes the tracer's test world and checks:

- Vulkan is the tracer drawing, and which hand-off it uses.
- About 48 blocks that are easy to get wrong (torches, lava, water, glass, panes, leaves, chests, doors, beds, signs, ladders, rails, plants, cobwebs, stairs, slabs, fences, furnaces, anvils, skulls, redstone, BuildCraft engines, frames, quarries and pumps, IC2 machines and cables, Worldspikes, Ender chests and so on) from an angle, traced against Minecraft's own picture: colour, brightness, and the shape and texture pattern.
- The same blocks at midnight: light blocks glow and light the floor.
- A still picture stays still (noise and flicker), and turning away and back leaves no smear.
- Frame time and the GPU time for that scene, and Distant Horizons behind the tracer.

The game closes when it's done. In `tekkitpt-test/<date>/` the picture to send is `vk-blocks-compare.png`: every block as Minecraft draws it over how it's traced, the flagged ones boxed in red. `report.txt` has the list.

## Path tracer pack test

How to start it:

- In game: Options > Video Settings > Path Tracer... > Effects... > "Test at title screen" (Quick or Full), then restart.
- Or a file `.minecraft/tekkitpt-test/run` with a word in it: `quick` (or empty), `full`, `vulkan`, `rtx` (the Vulkan check and the NVIDIA extras: DLSS in every mode, Ray Reconstruction, Dynamic Vibrance (a warning without NVIDIA's files for it), Reflex, shader execution reordering, micromaps), `everything` (full, Vulkan forced on, the NVIDIA extras and the performance part; about 10 minutes), or a comma list of parts: `gallery, lights, mobs, items, menus, keys, presets, vulkan, rtx, perf, scenes, sky, power, cables, dims`.
- Or the JVM argument `-Dtekkitpt.test=quick|full` (add `-Dtekkitpt.test.only=gallery,lights,mobs,menus,keys,presets,dims` for some parts).

It makes a flat creative world `TekkitPTTest` and checks:

- **Start-up:** OpenGL 4.3, the texture grid, the hooks, the window size, and Vulkan ray tracing.
- **Block gallery:** a few states per mod (quick) or every state (full), on fresh ground per page. Each traced colour is compared with Minecraft's own picture. Missing textures, much darker or brighter results and different colours get flagged. Light blocks only get flagged for missing textures.
  - Blocks whose tile entity needs the item's data are left out, because they crash when placed bare. These are Forestry saplings, leaves and pods.
- **Lights at midnight**, **mobs and tile entities** (traced or not), **menus at every GUI scale**, **key clashes**, **presets**.
- **Dimensions:** the Nether, the End, the Twilight Forest, the Aether, Galacticraft's Moon, Mars, Asteroids and Venus, with frame times.
- **Scenes:** eye-level rows against a wall (torches and levers, plants, machines, beds, chests and signs, BuildCraft pipes, Applied Energistics 2 blocks, cables and parts), Minecraft's picture over the traced one (`scene-*-compare.png`).
- **Sky:** clouds from below against Minecraft's. **Power:** an IC2 geothermal generator through a cable and a Forestry electrical engine to a BuildCraft quarry. **Cables:** each IC2 cable type at lengths 1 to 32.

The report is `.minecraft/tekkitpt-test/<date>/report.txt`, with the pictures (`gallery-N-flagged.png` marks what was flagged). The game closes when it's done.

A test armed at launch runs in the background (Windows): the window opens at 1280 x 720 in the bottom right corner behind your other windows and hands the focus back, the mouse is never grabbed, and keys and clicks in the game are ignored until the test ends. Pictures are written on background threads. If the tracer doesn't start, the test stops after start-up instead of failing every page.

## Bot test

How to start it:

- `/bot test [quick|full]` in a world (runs there, around you).
- Or a file `.minecraft/tekkitbots-test/run`.
- Or the JVM argument `-Dtekkitbots.test=quick|full`. This makes a fresh survival world `TekkitBotsTest`.
- Add `-Dtekkitbots.test.only=dimensions,machines` (any section names) to run just those sections after the setup.

It checks:

- **Joining:** bots join as survival players; the pack's recipes and natural blocks are read; the planner finds a way to a wooden pickaxe and to iron.
- **Working:** walking 20 blocks, chopping 6 logs, crafting a wooden pickaxe, mining stone for a stone pickaxe, smelting iron in a furnace it places.
- **Chat:** "follow me", "bring me 3 cobblestone", "join my team", "what are you doing?".
- **Bots with bots:** one bot gives another an order (proximity chat); a teammate hands over what's asked for.
- **Trading:** 4 iron for 8 coal.
- **Protection:** player-placed blocks are off limits, other factions' claims too, and rollback puts a bot's digging back.
- **Living:** building a shelter, fighting a zombie, eating when hungry, dying, respawning and remembering the spot.
- **Dimensions:** portals refuse a bot that isn't travelling, and a dimension switched off stays off; a bot builds a Nether portal, an Aether portal and a Twilight Forest pool, goes through each and comes back.
- **Bosses:** the never, group and solo rules, and a bot without a group keeping away from a Naga.
- **Machines:** IC2's recipes are read, and a bot macerates iron ore with a machine and generator it puts down itself.
- **Your quest book:** the book for the host, tracking a quest, asking a bot to help, and the book screen opening (saved as `questbook.png`).
- **Talking:** recipe, next-quest and day questions answered, a job and a manner change given in chat, the conversation remembered, notes and diary saved, an event said.
- **Model prompts (outside the game):** `ModelCheck2` in the repo's tools checks memory, recipe and day wording, events and roles against a running Ollama in about a minute.
- **Quests:** the book loads and quests get done; one bot is left to itself for the whole test and its progress is reported.
- **Other:**
  - chat it doesn't understand gets an answer (from the local model if it's running)
  - bots save with the world
  - time per tick
- **Full test only:** all three bots on their own for 10 more minutes.

The report is `.minecraft/tekkitbots-test/<date>/report.txt`. Next to it is `items.txt`, every item's registry name and ore names, for writing quests.

## Automated runs

Both tests run headless on Linux under `xvfb-run` with Mesa's llvmpipe (software OpenGL 4.5, and Vulkan ray queries through lavapipe). That's how they were developed.

In software, Minecraft's own renderer rarely finishes drawing in time, so the gallery only checks the traced side there. Run the gallery on a real GPU for the colour comparison.
