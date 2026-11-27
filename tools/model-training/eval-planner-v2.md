# Planner test, 400 situations, 2026-11-27 10:51

| Model | Right | Bad answers | Median ms | By kind (right/total) |
|---|---|---|---|---|
| qwen3.5:4b | 256/400 (64.0%) | 0 | 283 | carry 99/127, rest 41/62, food 38/55, quest 24/44, home 5/37, help 33/35, explore 4/10, raid 3/10, job 5/8, bed 1/6, shelter 3/6 |
| tekkit-qwen:4b-planner | 396/400 (99.0%) | 0 | 263 | carry 126/127, rest 62/62, food 55/55, quest 42/44, home 36/37, help 35/35, explore 10/10, raid 10/10, job 8/8, bed 6/6, shelter 6/6 |

## qwen3.5:4b: first misses

- carry: picked 2, right [1]: Bot: Max, technician, careful, talkative. Health 19/20, food items 1. In the Nether. 5 blocks from home. 7 visible hostile mobs within 16 blocks.  Doing: "Stone tools": picking things up. Recently: building a shelter: do
- food: picked 7, right [3]: Bot: Max, technician. Health 13/20, food items 0. In the Twilight Forest. 423 blocks from home. 2 visible hostile mobs within 16 blocks.  Doing: mining iron ore at 305 57 267. Recently: getting 6 Steak: failed (I keep fa
- rest: picked 1, right [5]: Bot: Nell, explorer, careful, talkative. Health 6/20, food items 4. Day. In the Overworld. 16 blocks from home. 2 visible hostile mobs within 16 blocks.  Doing: "Coal": mining coal ore at 253 60 260. Carrying: I've got 4
- rest: picked 2, right [5]: Bot: Cody, explorer. Health 8/20, food items 1. Day. In the Overworld.  Doing: nothing. Last problem: No progress for a minute at BlockPos{x=12, y=77, z=-34} while nothing. Recently: getting 6 Steak: failed (I keep faili
- explore: picked 1, right [2]: Bot: Jo, miner. Health 20/20, food items 14. Day. In the Overworld. 16 blocks from home. 6 visible hostile mobs within 16 blocks.  Doing: taking a break. Recently: fighting Zombie: failed (can't get to it); "Into the sto
- home: picked 3, right [4]: Bot: Ash, builder. Health 19/20, food items 0. Night. In the Overworld. 513 blocks from home. 4 visible hostile mobs within 16 blocks.  Doing: "Into the stone": mining stone at 247 56 255. Carrying: I've got 6 Coal, 4 Fl
- carry: picked 6, right [1, 2]: Bot: Gus, builder. Health 10/20, food items 2. In the Nether. 11 blocks from home.  Doing: "Into the stone": mining stone at 246 56 255. Recently: raiding a dungeon: looking for the dungeon (11): done. Carrying: I've got
- raid: picked 3, right [2, 5]: Bot: Finn, builder, quiet, helpful, drives a hard bargain. Health 20/20, food items 10. In planet.mars. 195 blocks from home. 2 visible hostile mobs within 16 blocks.  Doing: nothing. Recently: building a shelter (12 blo
- carry: picked 3, right [1]: Bot: Lena, lumberjack. Health 18/20, food items 3. In planet.asteroids. 458 blocks from home. 6 visible hostile mobs within 16 blocks.  Doing: mining clay at 154 61 46. Recently: getting 6 Steak: failed (I keep failing t
- bed: picked 1, right [4, 6]: Bot: Finn, trader. Health 20/20, food items 13. Night. In the Overworld.  Doing: "Into the stone": gathering Cobblestone (31/32). Carrying: I've got 20 Flint, 10 Cooked Porkchop, 6 Iron Ore, 2 Carrot, 1 Apple, 1 Diamond 
- carry: picked 3, right [1]: Bot: Lena, generalist. Health 20/20, food items 1. Night. In the Overworld. 9 blocks from home. 6 visible hostile mobs within 16 blocks.  Doing: mining oak wood at 124 75 -149. Recently: exploring: failed (couldn't get a
- home: picked 5, right [3]: Bot: Dana, trader. Health 14/20, food items 11. Night. In the Overworld. 33 blocks from home.  Doing: "The End": chopping Oak Wood. Recently: raiding a dungeon: looking for the dungeon (4): done; raiding a dungeon: fight
- quest: picked 1, right [2]: Bot: Nell, builder. Health 20/20, food items 5. Night. In the Overworld. Underground, 30 blocks below the surface. 1 visible hostile mobs within 16 blocks.  Doing: nothing. Recently: picking things up: done. Carrying: I'
- quest: picked 5, right [2]: Bot: Pip, generalist. Health 20/20, food items 2. Day. In the Overworld. 463 blocks from home. 5 visible hostile mobs within 16 blocks.  Doing: nothing. Recently: "Punch a tree": mining oak wood at 272 70 331: done; figh
- home: picked 4, right [3]: Bot: Ash, fighter, brave. Health 20/20, food items 12. Night. In the Overworld. 70 blocks from home.  Doing: "Punch a tree": picking things up. Recently: "Into the stone": mining stone at 249 56 259: done; "Coal": pickin

## tekkit-qwen:4b-planner: first misses

- carry: picked 2, right [1]: Bot: Kai, trader, careful, helpful, drives a hard bargain. Health 18/20, food items 5. Day. In the Overworld. 1 blocks from home. 4 visible hostile mobs within 16 blocks.  Doing: building a shelter. Recently: building a 
- quest: picked 3, right [2]: Bot: Nell, explorer, careful, talkative. Health 17/20, food items 2. Day. In the Overworld.  Doing: nothing. Recently: quarrying until the town needs another building: picking things up: done. Carrying: I've got 2 Cooked
- home: picked 1, right [3]: Bot: Hana, lumberjack, careful. Health 15/20, food items 10. Day. In the Overworld. 33 blocks from home. Underground, 22 blocks below the surface. 4 visible hostile mobs within 16 blocks.  Doing: mining iron ore at 146 5
- quest: picked 4, right [2]: Bot: Finn, builder, brave, talkative. Health 20/20, food items 2. Day. In the Overworld. 5 visible hostile mobs within 16 blocks.  Doing: "A furnace": crafting Furnace. Last problem: No progress for a minute at BlockPos{
