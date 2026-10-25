# Tekkit Bots (Minecraft 1.12.2)

AI players for Tekkit SMP (2025). They join the world as real players, then work their way up through the pack on their own: chop trees, craft tools, mine, smelt, build a shelter, fight off monsters, and follow the quest book from wooden tools to iron, diamonds and the mods. You can talk to them in chat, team up with them, trade with them, and they help each other.

The mod runs only on the server side. In single player that's the game's own built-in server. On a dedicated server, players don't need it installed.

## What the bots do

- **Play as players.** Each bot is a real `EntityPlayerMP`, so every mod sees a player:
  - machines, containers, permissions and teams work with them
  - they're saved in `playerdata/` like anyone else
  - they respawn when they die
- **Find their way.** A* pathfinding that walks, jumps, swims, climbs ladders, digs through, digs down, pillars up and bridges gaps. They open wooden doors and keep away from lava and long falls.
- **Make things the way you would.** A planner reads the pack's real recipes, furnace recipes and block drops when the server starts, so modded items count. To get something, a bot works out the next step: craft it if it can, else get the first missing ingredient, smelt it, mine or chop the block it drops from, or hunt the mob that drops it. It asks again after every step.
  - Blocks break at their real speed with the best tool on hand, and the normal events fire, so protections and other mods see a player breaking them.
  - Crafting fires the crafting events too, so quests and achievements count it.
- **Look after themselves.** They eat when hungry or hurt and wear the best armour they carry. They fight monsters with their best weapon, back away from creepers and run when badly hurt. They build a 5 x 5 hut when night comes, sleep in a bed, and put spare things in their chest.
- **Quest.** They share the quest book with you and pick their next quest from it. Teammates spread out over different quests, and a quest finished by one faction member counts for the whole team.
- **Go to other dimensions.** They go to the Nether, the Aether and the Twilight Forest by themselves, for quests and for materials found only there (glowstone, quartz, Aether and Twilight blocks).
  - They use a portal they know or can see. If there isn't one, they build it the way you would:
    - a Nether portal from 10 obsidian, lit with flint and steel (obsidian made by pouring water on lava, when there's none to mine)
    - an Aether portal from glowstone, lit with a water bucket
    - a Twilight Forest pool dug into grass, ringed with flowers, with a diamond thrown in
  - They remember the portal they came through and go home that way when they're done.
  - The End needs a portal someone has found (bots don't hunt for strongholds).
  - Each dimension can be switched off for bots, and they won't follow you into one that's off.
- **Take on bosses, if you let them.** The Wither, the Ender Dragon, the Twilight Forest bosses (Naga, Lich, Minoshroom, Hydra...) and the Aether's (Slider, Valkyrie Queen, Sun Spirit). `bossMode` decides:
  - `never`: they keep away.
  - `group` (the default): only when geared up and with enough fighters together. A bot on a boss quest calls its teammates, and they come.
  - `solo`: a geared bot goes alone.
  - In a fight they fall back to eat when hurt, then go again.
- **Run machines.** IndustrialCraft's macerator, extractor and compressor (Classic or IC2), with their recipes read from the mod. A bot puts the machine down with a generator against it, feeds the generator coal, loads the machine and collects the output, whenever a recipe needs a machine product.
- **Talk.**
  - **Proximity chat:** a bot's voice carries 48 blocks.
  - **Hearing:** bots hear you within 32 blocks, or anywhere if you say their name.
  - **Bots with bots:** they ask each other for things and give each other orders, without chattering back and forth forever.
- **Cooperate.** Ask a bot to join your team and it joins your faction, follows you, helps you fight, and brings what you ask for. When it's short of something it asks its teammates first, then posts it on the faction board.
- **Trade.** Prices come from ProjectE's EMC values. Each bot adds a margin based on how greedy it is and what it thinks of you; teammates trade at cost. Both sides of a swap happen at once.
- **Learn and adapt.** No training run is needed; it's plain counts kept in each bot's save:
  - It remembers how each way of getting things went (successes, failures, time taken), and its planner prefers what has worked for it.
  - Paths keep away from places where it died or got badly hurt.
  - It notices what you keep asking for and starts bringing it unasked.
  - Dying makes it more careful, winning fights braver, trading a better trader, and thanks more helpful.
  - Ores and useful blocks one bot sees, its teammates know about too.
  - It remembers how deep each ore turned up and looks there next time.
- **Leave your things alone (anti-grief).**
  - Bots never break or take from blocks someone outside their faction placed.
  - They don't build in other factions' claims.
  - They never attack players unless PvP is on and it's an enemy, or a player attacks them and self-defence is on.
  - Every block a bot changes is logged, so `/bot rollback <name> <minutes>` puts it back.
  - Each bot has permissions: break, place, containers, trade and pvp.

## Talking to bots

Say it in chat near a bot, or start with its name ("Ash, ..."). "Everyone" talks to all bots in earshot.

| Say | The bot |
|---|---|
| `follow me` / `stay here` / `come here` / `go home` | follows you, waits, comes to you, goes home |
| `help me` | comes and fights what's attacking you |
| `bring me 16 iron`, `get 20 cobblestone`, `mine 10 coal`, `craft a bucket` | gets them (crafting, smelting and mining as needed) and brings them if you said "me" |
| `give me 3 bread` | hands over what it has |
| `join my team` / `leave my team` | joins your faction (making one if you don't have one) / leaves |
| `build a shelter`, `explore`, `go to sleep`, `set home here` | does it |
| `what are you doing?`, `what do you have?`, `quest`, `where are you?` | tells you |
| `trade 4 iron for 8 coal`, `sell me 16 coal`, `what do you sell?`, `deal` | trades |
| `how do I make a macerator?`, `what do I need for a bucket?` | the recipe (real counts), furnace, machine or block, read from the pack |
| `what should I do next?` | your next quest and what's left of it |
| `what did you do today?` / `yesterday?` | its day: quests, finds, trips, deaths, trades, how much it mined and crafted |
| `you're our miner` (lumberjack, builder, explorer, fighter, trader) | takes that job: it puts time into it between quests |
| `be quieter`, `be braver`, `be careful`, `be generous` | adjusts its manner |
| `2 farm wood`, `the other 2 go mining`, `everyone get some wood` | that many of the bots near you take it on |
| `get a lot of wood for Cody`, `protect me`, `what are you all working on?` | fetches for someone else, guards you, tells you |
| `stop` | drops its orders |
| `thanks`, `good job` / `bad bot` | it likes you a little more / less |

Item names can be loose: "iron" means iron ingots, "wood" means any logs, and modded items work by their in-game name ("copper cable", "macerator").

## Your quests

The quest book is yours too: 96 quests in 11 chapters, from punching a tree to rockets and bosses.

- **J** opens the book (with the mod installed on your side). Chapters are on the left and quests in the middle. The quest you pick shows on the right with its tasks, your progress, what it needs first, and which bots are working on it.
  - **Track** keeps that quest's tasks and progress on screen while you play. Finishing it moves the tracker to your next quest.
  - **Ask a bot** sends the nearest teammate bot to fetch what the quest still needs (or to come along, for a fight or a trip), and hand it to you.
- **Without the mod on your side** (on a server), the same things are in chat: `/quests`, `/quests <chapter>`, `/quests info <id>`, `/quests track <id>`, `/quests untrack`, `/quests help <id>`. A tracked quest's progress shows over the hotbar as it changes.
- Quests finish by themselves when you've done the tasks, and they count for your whole faction.
- The book is `config/tekkitbots/quests.json`. Edit it freely. When an update brings a newer book, your old one is kept beside it as `quests-v<n>.json`.

## Commands

- **Everyone:**
  - `/bot list`, `/bot status <name>`, `/bot order <name> <what to say>`, `/bot model`
  - `/quests [chapter]`, `/quests info|track|help <id>`, `/quests untrack`
  - `/f create|join|invite|leave|kick|claim|unclaim|info|list|ally|enemy|neutral|open|board`
- **Operators** (in single player, the world's owner): `/bot spawn [name]`, `/bot remove <name>`, `/bot forget <name>`, `/bot tp <name>`, `/bot perm <name> <break|place|containers|trade|pvp> <true|false>`, `/bot rollback <name> <minutes>`, `/bot test [quick|full]`

## Settings

`config/tekkitbots.cfg`, besides scaling (below) and the model:

| Section | Setting | Default | |
|---|---|---|---|
| `dimensions` | `allowNether`, `allowEnd`, `allowAether`, `allowTwilightForest` | `true` | Where bots may go, by themselves or behind you. |
| | `allowOtherDimensions` | `true` | Galacticraft planets and the like: only behind a player. |
| | `travelOnOwn` | `true` | Bots go to allowed dimensions by themselves. |
| | `buildPortals` | `true` | Bots build portals when they need one. |
| | `returnHome` | `true` | Bots come back to the Overworld when they're done. |
| `bosses` | `bossMode` | `group` | `never`, `group` or `solo`. |
| | `bossGroupSize` | `2` | Fighters a group fight needs (players and bots, counting the bot). |
| | `bossMinArmour` | `12` | Armour points first (full iron is 15). |
| | `bossRetreatHealth` | `8` | Below this a bot falls back and eats. |
| `machines` | `useMachines` | `true` | Bots use machines for recipes that need them. |
| | `powerMachines` | `true` | Bots put a generator by their machines and fuel it. |
| `general` | `autoSpawn`, `maxBots` | `3`, `8` | How many bots join by themselves; the most at once. |

## The optional local AI model

Bots don't need an AI model. Everything they do is scripted.

A model on your own computer can make their chat more natural. It understands requests phrased any way, answers open questions from the bot's real situation, and gives each bot its own voice. No internet service is involved and no tokens are spent. What bots actually do stays scripted: the model can only pick from the same list of actions you could ask for in chat.

- **Default:** `localmodel mode=auto` turns it on in single player. A dedicated server has its own settings (`servermodel`), off until you turn them on.
- **Multiplayer and the Raspberry Pi:** the server setup shares one small model fairly between players: one request at a time, players before bots, a cap per player, a short queue, and scripted answers when it's busy. The default `qwen3.5:2b-q4_K_M` needs about 2–2.5 GB of RAM. See [docs/PI-MODEL.md](../docs/PI-MODEL.md).
- **Setup:** install [Ollama](https://ollama.com) and leave it running. The first time, the mod asks Ollama to download the model: `qwen3.5:9b` (about 6.6 GB), run with thinking off for quick replies. Or run `ollama pull qwen3.5:9b` yourself.
- **Faster or smaller cards:** `qwen3.5:4b` or `llama3.2:3b`.
- **LM Studio or llama.cpp's server:** set `api=openai` and `url=http://localhost:1234`.
- **When it isn't available:** if the model is off, missing, busy (`maxPerMinute`) or slower than `timeoutMs`, bots answer with their scripts.
- **Status:** `/bot model` shows it.
- **What it remembers:** the last few lines with each player, and a few lasting notes (what it brought you, trades, that you thanked it or hit it, your team). It answers "how's it going with that?" knowing what "that" was. Notes are saved; the conversation itself only lasts while the server runs.
- **Answers from game facts:** recipe, next-quest and day questions are worked out by the script from the pack's data; a model bigger than about 4B may put them in its own words (`wordsFacts=auto`). A reply that drops the item or quest it was asked about is replaced by the plain answer, so it can't wander off the facts.
- **Reacting to events:** finds, finished quests, bosses, arriving in a new dimension, near death and coming back from it get a line in the bot's own words, at most every `eventMinutes` per bot and only when a player can hear it. Off on dedicated servers unless `servermodel events=true`.
- **Clean language:** a model reply with swearing or slurs is replaced by a scripted line (`cleanLanguage`).

See [docs/LOCAL-MODEL.md](../docs/LOCAL-MODEL.md).

## Scaling (servers, the Raspberry Pi, other versions)

These are in the `scaling` section of `config/tekkitbots.cfg`:

| Setting | What it does |
|---|---|
| `autoSpawn`, `maxBots` | how many bots |
| `thinkInterval` | ticks between a bot's decisions |
| `tickBudgetMicros` | thinking time per tick for all bots together; past it, the rest wait for the next tick |
| `pathNodes` | most nodes one path search may look at |
| `scanRadius`, `scanInterval` | how far and how often bots look around |
| `chunkRadius` | chunks each bot keeps loaded with a Forge ticket |
| `idleWhenAlone` | bots wait when no real player is in their dimension |

`chunkRadius` matters most. The default is 2, so 25 chunks per bot. A real player loads 625 at view distance 12.

For the Pi 4, try:
- 2–3 bots
- `thinkInterval` 10
- `scanRadius` 12
- `pathNodes` 3000
- `idleWhenAlone` true
- the local model off, or the small server model ([docs/PI-MODEL.md](../docs/PI-MODEL.md))

The bot test reports the time bots take per tick.

Most of the logic is plain Java: the personality, the planner's choices, chat parsing, quests, trading and factions. Only the body, navigation and world access are Minecraft 1.12.2. [docs/PORTING.md](../docs/PORTING.md) lists what a port to Beta 1.7.3 or Alpha would have to replace.

## Testing

`/bot test` in a world runs the test in place. To run it at start-up, use `-Dtekkitbots.test=quick` (or `full`) in the JVM arguments, or put a file `run` in `.minecraft/tekkitbots-test/`. That makes a fresh survival world and checks:

- **Joining:** bots join as players; the planner finds ways to get things.
- **Working:** walking, chopping, crafting, mining, smelting.
- **Chat:** chat orders, teams, bot-to-bot orders, teammates handing things over.
- **Trading and protection:** trading, protection of player builds and claims, rollback.
- **Living:** a shelter, a zombie fight, eating, dying and learning from it.
- **Dimensions:** portals refuse bots that aren't travelling or are kept out of a dimension; building and going through a Nether, an Aether and a Twilight Forest portal, and coming back.
- **Bosses:** the boss rules for each mode, and keeping away from a boss without a group.
- **Machines:** IC2's recipes, and macerating iron ore with a machine and generator the bot puts down itself.
- **Your quest book:** the book, tracking, asking a bot to help, and the book screen (with a screenshot).
- **Talking:** recipe, next-quest and day questions, a job and a change of manner given in chat, remembering the conversation, notes and diary saving, and an event being said.
- **Quests, saving and speed:** quests, saving with the world, and the time budget.

The report is in `.minecraft/tekkitbots-test/<date>/report.txt`, along with `items.txt` (every item's registry name, for writing quests).

## Limits

- **The End:** bots go through an End portal someone has found, but they don't look for strongholds with eyes of ender.
- **Summoned bosses:** bots fight the Wither when one is out, but they don't summon it.
- **Space:** Galacticraft rockets and planets are only reached behind a player.
- **Machines:** IC2's macerator, extractor and compressor. Bigger setups (cables, BuildCraft pipes and quarries, reactors) are beyond them.
- **Long-distance following:** bots only walk, so following you far away takes them a while.

## Building

`gradlew build` uses Java 25 for Gradle (RetroFuturaGradle). The mod itself targets Java 8, with Jabel compiling the newer syntax. The jar ends up in `build/libs/`.
