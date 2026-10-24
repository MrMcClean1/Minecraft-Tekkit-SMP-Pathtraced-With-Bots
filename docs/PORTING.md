# Porting Tekkit Bots to other setups

## Multiplayer servers

The mod is server-side only (`acceptableRemoteVersions = "*"`), so players can join without it. On a dedicated server:

- **The local model is off by default** (`localmodel mode=auto`).
- **Admin commands need operator level 2.** These are `/bot spawn`, `remove`, `forget`, `tp`, `perm`, `rollback` and `test`. Everyone can talk to bots, list them, see their status and use `/f` and `/quests`.
- **Factions and claims protect players from each other, not just from bots.** In claimed land only the faction (and its allies) can break, place or open things, and explosions there don't break blocks.
- **Optional proximity chat for players:** `chat proximityChat=true` and `proximityRadius`.
- **Bots count as players** for Morpheus, maps and mods that list players. Because they don't always sleep, `skipNightWithoutBots` lets the night pass once every real player is asleep.

## Raspberry Pi 4 (4 GB)

The CPU cost is mostly path searches and looking around. Suggested `scaling` settings:

```
I:autoSpawn=2
I:thinkInterval=10
I:tickBudgetMicros=2000
I:pathNodes=3000
I:scanRadius=12
I:scanInterval=80
I:chunkRadius=2
B:idleWhenAlone=true
```

Keep the local model off. The bot test's "time budget" line shows the average and worst time bots took per tick.

## Other Minecraft versions (Beta 1.7.3, Alpha 1.1.2_01, Tekkit Classic 1.2.5)

The code is split so a port replaces the Minecraft-facing parts and keeps the rest:

| Part | Files | Minecraft-specific? |
|---|---|---|
| Personality, Experience (learning), Keys | `Personality.java`, `Experience.java`, `Keys.java` | Plain Java except NBT saving (swap for the version's NBT) |
| Chat parsing, replies, model chat | `social/Chat.java`, `social/ModelChat.java`, `social/LocalModel.java` | Parsing and the model client are plain Java. Sending and receiving chat is per-version. |
| Quest book | `quest/QuestBook.java`, `quests/tekkit.json` | The format is version-neutral. Item names and progress checks are per-version. |
| Factions, claims, rollback, block owners | `faction/*` | The rules are plain. World saving (`WorldSavedData`) and events are per-version. |
| Trading | `trade/Trading.java` | The rules are plain. Values (ProjectE EMC, else the planner's cost) are per-version. |
| Planner and knowledge | `plan/*` | The search is plain. Reading recipes, smelting and drops is per-version. |
| Body, navigation, tasks | `Body.java`, `nav/*`, `act/*` | Per-version: block access, collision boxes, breaking and placing, entities |
| Joining as a player | `BotManager.java`, `net/*` | Per-version. Beta 1.7.3 servers (and StationAPI/Babric) need their own fake connection and player list handling. |

What a port would do:

1. Write a `Body` (look, hold, break, place, use, attack) and `Terrain` (passable, floor, dangerous) for the version.
2. Write a fake player connection like `net/BotNetHandler`. For Beta 1.7.3 that's a `ServerPlayer` with a `ServerPacketHandler` that drops packets.
3. Point `Knowledge.build` at the version's recipe and smelting tables. Beta has no ore dictionary, so ingredients are plain item IDs.
4. Write a quest book with that version's item names. The JSON format is the same.

Tekkit Classic (1.2.5, ModLoader/Forge 3) is the closest to Beta for the body and network parts.
