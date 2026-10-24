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
- **Quest.** They share the quest book with you (`/quests`) and pick their next quest from it. Teammates spread out over different quests, and a quest finished by one faction member counts for the whole team.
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
| `stop` | drops its orders |
| `thanks`, `good job` / `bad bot` | it likes you a little more / less |

Item names can be loose: "iron" means iron ingots, "wood" means any logs, and modded items work by their in-game name ("copper cable", "macerator").

## Commands

- **Everyone:**
  - `/bot list`, `/bot status <name>`, `/bot order <name> <what to say>`, `/bot model`
  - `/quests [chapter]`
  - `/f create|join|invite|leave|kick|claim|unclaim|info|list|ally|enemy|neutral|open|board`
- **Operators** (in single player, the world's owner): `/bot spawn [name]`, `/bot remove <name>`, `/bot forget <name>`, `/bot tp <name>`, `/bot perm <name> <break|place|containers|trade|pvp> <true|false>`, `/bot rollback <name> <minutes>`, `/bot test [quick|full]`

## The optional local AI model

Bots don't need an AI model. Everything they do is scripted.

A model on your own computer can make their chat more natural. It understands requests phrased any way, answers open questions from the bot's real situation, and gives each bot its own voice. No internet service is involved and no tokens are spent. What bots actually do stays scripted: the model can only pick from the same list of actions you could ask for in chat.

- **Default:** `localmodel mode=auto` turns it on in single player and off on dedicated servers.
- **Setup:** install [Ollama](https://ollama.com) and leave it running. The first time, the mod asks Ollama to download the model: `qwen3.5:9b` (about 6.6 GB), run with thinking off for quick replies. Or run `ollama pull qwen3.5:9b` yourself.
- **Faster or smaller cards:** `qwen3.5:4b` or `llama3.2:3b`.
- **LM Studio or llama.cpp's server:** set `api=openai` and `url=http://localhost:1234`.
- **When it isn't available:** if the model is off, missing, busy (`maxPerMinute`) or slower than `timeoutMs`, bots answer with their scripts.
- **Status:** `/bot model` shows it.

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
- the local model off

The bot test reports the time bots take per tick.

Most of the logic is plain Java: the personality, the planner's choices, chat parsing, quests, trading and factions. Only the body, navigation and world access are Minecraft 1.12.2. [docs/PORTING.md](../docs/PORTING.md) lists what a port to Beta 1.7.3 or Alpha would have to replace.

## Testing

`/bot test` in a world runs the test in place. To run it at start-up, use `-Dtekkitbots.test=quick` (or `full`) in the JVM arguments, or put a file `run` in `.minecraft/tekkitbots-test/`. That makes a fresh survival world and checks:

- **Joining:** bots join as players; the planner finds ways to get things.
- **Working:** walking, chopping, crafting, mining, smelting.
- **Chat:** chat orders, teams, bot-to-bot orders, teammates handing things over.
- **Trading and protection:** trading, protection of player builds and claims, rollback.
- **Living:** a shelter, a zombie fight, eating, dying and learning from it.
- **Quests, saving and speed:** quests, saving with the world, and the time budget.

The report is in `.minecraft/tekkitbots-test/<date>/report.txt`, along with `items.txt` (every item's registry name, for writing quests).

## Limits

- **Other dimensions:** bots don't build portals. They don't take quests that need another dimension, but they can follow you through a portal.
- **Machines that need power:** bots craft and place machines, but running IC2 or BuildCraft setups is beyond them for now.
- **Long-distance following:** bots only walk, so following you far away takes them a while.

## Building

`gradlew build` uses Java 25 for Gradle (RetroFuturaGradle). The mod itself targets Java 8, with Jabel compiling the newer syntax. The jar ends up in `build/libs/`.
