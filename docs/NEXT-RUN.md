# Next run

Notes for the next work session, in priority order.

## 1. Path tracer performance (not fixed yet)

The 0.1.2/0.1.3 changes didn't improve frame rate in play. What the logs show (Ryzen 9 7900X, RX 7900 XT, 2560x1417, 228 mods, about 140 mobs):

- About 30 fps in Vulkan mode, with Auto quality dropping to 75-85% resolution.
- The Vulkan tracer's own GPU time is only 4-13 ms. OpenGL's "trace" stage takes 20-50 ms, because it is waiting on Vulkan.
- The CPU waits 11-15 ms a frame at the start of the trace call for the previous Vulkan frame to finish.
- Only one frame is ever in flight: OpenGL hands over to Vulkan, waits for it, then carries on. The two never overlap.

To do:

- **Check the hand-off trial.** Read the "Vulkan hand-off: ..." log line from the trial that picks the faster hand-off, and compare a run with `-Dbetapt.vk.sync=cpu` to one with `-Dbetapt.vk.sync=gpu`.
- **Two frames in flight.** Double-buffer the per-frame Vulkan resources: params, lights, instance buffer, top tree (TLAS), mob tree (BLAS), descriptor sets and fences. Then the CPU only waits for frame N-2, and OpenGL and Vulkan overlap.
- **Skip unused OpenGL work in Vulkan mode.** That includes `EntityCapture.upload` to the GL buffers, the GL path tracer uniforms, and the hand probe if Vulkan can answer it.
- **Stop rebuilding Minecraft's terrain chunks while the tracer draws the world** (`RenderGlobal.setupTerrain`/`updateChunks`). Tile entity rendering still needs the list of visible chunks, so keep that working.
- **Profile Minecraft's own frame time without the tracer** (F3 showed 48 fps with 228 mods), so we know how much of the frame the tracer actually adds.
- **Warn when Ollama runs on the same GPU.** Inference takes GPU time from the tracer. Suggest the 2B model, or running the model on the CPU, while path tracing.
- **Test before calling it fixed.** Get Perf lines from MrMcClean's PC before and after each change.

## 2. Bots: use Ollama and the language model for intelligence overall

Today the model is mostly used for chat. Next, use it to make the bots smarter in general, with the scripted logic kept as the fallback:

- **Planning.** Given the bot's quests, inventory, base, teammates and recent events, the model picks what to do next and why, as a choice from a list of real actions. The mod checks every choice, so the model can't make up actions.
- **Understanding orders.** Turn any wording into a structured order with an item, a count, who it's for, where, and whether it's a role or a group order. The current pattern matching would only be needed when the model is off.
- **Recovery.** When a task fails, ask the model what to try instead, for example a different way to get an item, or asking a teammate.
- **Team talk.** Bots split work between themselves: who mines, who builds, who guards.
- **Memory.** Bots use their notes and diary to learn which players they like, which places are dangerous, and what worked before.
- **Budget.** Keep it inside the Pi server limits (`servermodel`): one request at a time, per-player shares, and the script whenever the model is busy.
- **Test it.** Extend `tools/modelcheck` to cover each new prompt outside the game before testing in game.

## 3. Bots: features listed earlier that aren't built yet

Of the numbered model ideas list, items 1, 2, 3, 7 and 8 are built: conversation memory, recipe and quest answers, bot-initiated chat, roles and personality from chat, and daily summaries. These four aren't built yet:

| # | Feature | Code | Testing | Share of the work |
|---|---|---|---|---|
| 4 | **Multi-step requests**, such as "get iron, make a bucket, bring it to me" | medium | parser and model checks, plus a game run | 10–15% |
| 5 | **Trade haggling:** the bot counters an offer in its own words, within the rules `Trading` already has | medium | game runs (trades are fiddly) | 10–15% |
| 6 | **Faction diplomacy:** bots propose and answer ally, enemy and neutral offers, and talk about them | medium–large | several game runs with two factions | 15–25% |
| 9 | **The model helps pick goals:** it chooses the next quest or task, overlapping with section 2's planning | medium | long game runs, to see whether quest progress improves | 15–25% |

Order: build 4 first (it's what players notice most), then 9 together with section 2, then 5 and 6.

Also still to do:

- Real jobs for the **trader** (sell spare items, buy what the team needs) and **technician** (run and feed machines, set up IC2C power) roles.
- **Navigation:** flee toward home or teammates instead of in a straight line, pillar up when cornered, and recover better from water and holes.
- Clearer **base protection** messages: a bot says why it won't break something (a claim, or a player's block).
- **Older bases:** mark blocks placed before the mod was installed as the base owner's, so bot protection covers older bases. For example, a command that claims everything inside a selected area.

## 4. Bots that learn and adapt

Goal: bots get better the longer a world runs, and each one adapts to its players. All of this runs without retraining the model; Ollama is only asked to explain and propose, and the game's own outcomes decide what sticks. What exists to build on: `Experience` (danger spots, players' favourite requests, small personality nudges), `Talk` (notes on each player, and the diary) and `Memory` (places).

- **An outcome log.** Every task a bot tries is logged with what it was, how it went about it, whether it worked, how long it took, and why it failed (died, lost the path, no tool, a protected block). Kept per bot, plus a team log shared by bots on the same side.
- **Learned choices.** For each goal (get iron, reach the Nether, build a shelter) the bot keeps success rates for each way of doing it: mine at a given depth or trade for it, an old portal or a new one, this recipe or that one. It picks the best one most of the time and tries the others now and then (a simple bandit, such as UCB), so it keeps learning and doesn't get stuck on its first habit.
- **Lessons in words.** After a death, a failed task or a player correcting it, the model writes a one-line lesson ("lava pockets around y 11 west of base: carry a water bucket"). The lesson is tied to a place, an item or a player. When a similar situation comes up, the most relevant lessons go into the prompt. Rank them by keyword match first, or with an Ollama embedding model such as `nomic-embed-text` if it's installed. A lesson is kept only if things go better after it; otherwise it fades and is dropped.
- **Learning from its own successes.** Successful situation-to-plan pairs are kept and used as examples in the planning prompt (section 2), so a small model copies what worked in this world.
- **Learning from players.** Thanks, "good bot" or "bad bot", corrections ("not that chest", "don't dig near the house") and repeated requests change how the bot behaves toward that player. Corrections become standing rules, kept in that player's notes.
- **Shared knowledge.** What one bot learns (danger spots, portal locations, which approaches work) is shared with its teammates. Optionally, export it to a file so a new world or server starts smarter.
- **Limits.** Everything learned is capped in size, fades over time, and can be cleared (`/bot forget <name> lessons`). Nothing learned can override protection, claims, PvP rules or player permissions.
- **Measure it.** Track quest progress per hour, deaths, failed tasks and how often players correct a bot, across long runs. Add a long `BotTest` run that compares a fresh bot with one that has learned, so "it learns" is shown by numbers, not assumed.
- **Later (optional, PC only).** Export the logs as a dataset to fine-tune a small LoRA for the local model. This is too heavy for the Pi, and only worth it once the steps above show what's useful.
