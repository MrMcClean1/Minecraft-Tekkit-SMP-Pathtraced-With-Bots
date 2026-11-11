# Installing

Everything here is for **Tekkit SMP (2025)** on the Technic Platform: Minecraft 1.12.2, Forge 14.23.5.2860, pack v1.0.5. The mods also work in a MultiMC/Prism instance of the same pack.

## The mods

Get the jars from the GitHub release, or build them (see the main README). Then put them in the instance's `mods` folder:

| Jar | Side | What it is |
|---|---|---|
| `tekkitpt-<version>.jar` | client | Tekkit Path Tracer: path-traced lighting, shadows and reflections (Vulkan ray tracing or OpenGL 4.3 compute) |
| `tekkitbots-<version>.jar` | server (and single player) | Tekkit Bots: AI players |
| `betasurvival-<version>.jar` | both | Beta 1.7.3 survival rules: no sprinting, no hunger, food heals at once |

Optional extras:

- **The Alpha resource pack.** Double-click `alpha-pack/build-alpha-pack.bat`. It downloads Mojang's Alpha 1.1.2_01 and 1.12.2 jars (checked by SHA-1) and writes `Alpha 1.1.2_01.zip`. Put that in `resourcepacks`.
- **The Aether and Twilight Forest.** These are what the MultiMC instance adds to the Technic pack: Aether 1.5.4.1 (Modrinth) and Twilight Forest 3.11.1021 (CurseForge).

### Technic launcher

Install Tekkit SMP (2025) as usual. Then open `%APPDATA%\.technic\modpacks\tekkit-smp\mods` and copy the jars in.

### MultiMC / Prism

Make an instance with Minecraft 1.12.2 and Forge 14.23.5.2860, then add the pack's mods and configs. Give it Java 8 and at least 6 GB of memory.

## Settings worth knowing

| File | Setting |
|---|---|
| `config/betapt.properties` | `enabled` (tracer on at start), `windowFit` (window fills the screen), `borderless` |
| `config/tekkitbots.cfg` | `autoSpawn` and `maxBots` (how many bots), `dimensions` (where bots may go), `bosses bossMode`, `localmodel mode`, `servermodel` (multiplayer model), `chat botProximity`, `protection` (claims, player builds) |
| `config/tekkitbots/quests.json` | the quest book (written on first run; delete it to get the built-in one back; a newer built-in book replaces it and keeps yours as `quests-v<n>.json`) |

Pack configs that the path tracer needs changed, already done in the MultiMC instance:

- `config/nothirium.cfg`: `renderEngine=GL20`
- `config/renderlib.cfg`: `opengldebugoutput enabled=false`
- `config/entityculling.cfg`: `enabled=false` (with it on, beds, chests and other tile entities drop out of the traced picture)

## Keys

No two mods share a key in this pack (except ones that only work in different places, like JEI's keys in menus and the same letters in the world). New instances fix this by themselves at the first title screen. For an instance made before 2.0.0, close the game and run this once (it keeps a copy of the old `options.txt`, and only moves keys still on their old defaults):

```
python tools/keybinds.py "%USERPROFILE%\Desktop\MultiMC\instances\TekkitSMP\.minecraft\options.txt"
```

Our mods:

| Key | Action |
|---|---|
| H | Bot menu (tap), quick order wheel (hold, move the mouse to an order, let go) |
| J | Quest book |
| Y | Music player |
| F6 | Path tracer on/off |
| F12 | Path tracer view |
| End | Path tracer denoiser |
| F10 | Path tracer look |
| Insert | Path tracer presets |

Moved from other mods' defaults so nothing fights:

| Key | Action | Was |
|---|---|---|
| B | Baubles (alone now) | also the bot menu and a narrator toggle (Ctrl+B still toggles the narrator) |
| Middle click | Inventory Tweaks sort (R is JEI's recipe key) | R |
| click the search box | JEI search | F (F swaps the hovered item to your off hand) |
| [ and ] | Thaumcraft caster focus, goggles lens | F, J |
| P | Galacticraft spaceship inventory | F |
| = and - | Minimap zoom, full screen | Z, X |
| Delete | Minimap waypoint | N |
| Alt + arrow keys, Alt + Right Shift | Railcraft train: faster, slower, reverse, whistle; mode | Alt + . , / N M (Left Alt alone is Chisels & Bits' mode) |
| numpad . | Railcraft cart bed | Down |
| Caps Lock, F8 | Jetpack toggle and mode switch | V, M |
| ; ` \\ Right Alt | Hub expand, side inventory, Translocators crafting grid, the "ALT Key" binding | X, C, C, Left Alt |
| numpad 8, 5, 9, 7 | The other music player mod's keys (WAILA has numpad 1-4 and 0) | numpad 1-4 |

`python tools/keybinds.py --check` lists any clash (after adding mods, say).

Settings: Options > Video Settings > Path Tracer...

## Talking to the bots

Just chat near them: `follow me`, `bring me 16 iron`, `join my team`, `what are you doing?`. Also see `/bot help`, `/quests` and `/f help`.

**J** opens your quest book (Controls > Tekkit Bots to change it). Track a quest to keep its progress on screen, or ask a bot to help with it.

The full list is in [bots/README.md](../bots/README.md). For the optional local AI model, see [LOCAL-MODEL.md](LOCAL-MODEL.md); on a multiplayer server or a Raspberry Pi, [PI-MODEL.md](PI-MODEL.md).
