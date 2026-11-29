# The optional local AI model for Tekkit Bots

The bots work fully without any AI model. Their actions are all scripted: getting around, mining, crafting, fighting, quests, trading and protections.

A language model running **on your own computer** can make their chat feel like other players. It never reaches the internet and never spends tokens.

## What it's used for

- **Requests in your own words.** The scripted parser knows phrasings like "bring me 16 iron". The model also understands "could you grab some iron for a bucket?", typos, and hints like "I'm out of torches". Its answer ends with an `ACTION:` line naming one of the scripted commands, and that goes through the same parser as typed chat. A bot can't do anything through the model that you couldn't ask for directly.
- **Questions and small talk.** It answers questions such as "how's the mine going?" or "what should we build next?" from the bot's real situation: current task, quest, health, inventory and time of day.
- **A voice per bot.** Each bot's personality (careful, greedy, talkative...) goes into the prompt.
- **Memory.** The last few lines with you and a few saved notes go in too, so "how's it going with that?" makes sense to it.
- **Facts in its own words.** Recipe, next-quest and "what did you do today?" answers come from the game; a big enough model rewords them, and a reply that loses the facts is replaced by the plain answer.
- **Reactions.** Finds, quests, bosses, new dimensions and near deaths get a line in its own voice, a few minutes apart at most.

## What it isn't used for

- **Deciding what to do.** The planner reads the pack's real recipes. A model can be confidently wrong about modded recipes, so it doesn't plan anything.
- **Fighting, moving, building, trading prices or protections.** All of these stay scripted.

## Setting it up

1. Install [Ollama](https://ollama.com) and leave it running. On Windows with an AMD Radeon RX 7000 card, Ollama uses the GPU through ROCm.
2. Start the game. In single player, `localmodel mode=auto` turns the model on. The first time, the mod asks Ollama to download `qwen3.5:4b` (about 3.4 GB). Bots use scripted chat until it's ready.
3. Check it with `/bot model`.

To download it yourself instead: `ollama pull qwen3.5:4b`.

## Which model

| Model | Size | Notes |
|---|---|---|
| **`minecraft-qwen:4b`** (recommended custom fine-tune, v5) | 3.4 GB in graphics memory | Fine-tuned on 13,150 Minecraft planner, quest, and chat examples (`tools/model-training/README.md`): **99.5%** planner, **97.0%** quest answers, **95.0%** chat orders, **25/25** eval in ~0.16 s (RTX 5070 Ti) / ~1.0 s (GTX 1060 6 GB). Works across Tekkit SMP, Beta 1.7.3, Beta Modpack, Alpha 1.1.2, Indev, and Classic 0.30. Download from GitHub Releases (`model-minecraft-qwen-4b-v5`), run `install-minecraft-qwen.ps1`, then `/bot model use minecraft-qwen:4b`. |
| `qwen3.5:4b` (auto-pull default, every version) | 3.1 GB in graphics memory | Base model pulled automatically by Ollama if you do not install `minecraft-qwen:4b`: 19/25 in game (20/25 with alternative prompts), planner 5/5, 0.19 s a reply. |
| `bonsai-2:9b` | 3.2 GB | Good instruction following. Run with thinking off (the mod sends `think: false`), so replies come in 1–3 s on a recent GPU. |
| `qwen3.5:4b` | ~3.4 GB | Faster, for smaller cards, or to leave more VRAM to the path tracer. |
| `llama3.2:3b` | ~2 GB | Fastest of these, and good at following the ACTION format. |
| `gemma4:e4b` | ~10 GB download | Gemma 4's small model. |

### Turning it off in game (for the path tracer)

`/bot model off` (or **AI model off** in the bot menu, for operators) switches the model off and saves it: bots go back to scripted chat and fixed priorities, and Ollama unloads the model straight away, so its graphics memory goes back to the path tracer. `/bot model on` brings it back. In MrMcClean's base (2026-11-16, DLSS Quality, 1280x720 test window) a loaded Gemma 4 12B cost about 1.7 ms a frame: 22.1 ms with it, 20.4 ms without. Beta's and Alpha's bots have the same: `/bot model off|on`.
### MrMcClean's models, measured (2026-11-16, RTX 5070 Ti 16 GB)

`tools/bot-model-eval.ps1` sends every installed model the bots' own prompts: 25 chat lines (orders, loose wording, a typo, small talk and traps that must stay `none`), the rule checks on the line (at most 20 words, no emojis or quotes, never "an AI"), a recipe reworded without losing a fact, and 5 planner situations with one clearly right pick. "In game" is after the mod's own filter (`ModelChat.plausible`). The answers are in `docs/bot-model-eval.md`.

| Model | Chat actions | In game | Planner | Reply | In VRAM |
|---|---|---|---|---|---|
| `qwen3.5:4b` (default from 2026-11-22) | 18/25 | 19/25 | 5/5 | 0.19 s | 3.1 GB |
| `huihui_ai/gemma-4-abliterated:12b` (the packs' model until 2026-11-22; `/bot model use` it for the best loose wording) | 25/25 | 23/25 | 3/5, 4/5 with the survival-first prompt | 0.35 s | 7.5 GB |
| `hf.co/unsloth/Qwen3.6-35B-A3B-GGUF:UD-IQ2_M` | 23/25 | 22/25 | 5/5 | 0.2 s | 10.9 GB: too much next to the path tracer |
| `qwen3.5:9b` (the packs' model before) | 20/25 | 20/25 | 5/5 | 0.27 s | 5.5 GB |
| `richardyoung/gpt-oss-20b-abliterated` | 20/25 | 19/25 | 5/5 | 0.95 s (always thinks) | 13 GB |
| `hf.co/TrevorJS/gemma-4-12B-it-uncensored-GGUF:Q4_K_M` | 17/25 | | 5/5 | 0.37 s | 7.4 GB |
| `gpt-oss:20b` | 15/25 | | 5/5 | 1 s (always thinks) | 13 GB |
| `deepseek-r1:8b` | 14/25 | | 0/5 | 7 s (always thinks) | 5.2 GB |

What came out of it (bots 2.1.2): the planner prompt now says staying alive comes first; the filter takes typos ("foll0w", "exlpore") and "gimme"/"hand me"; models that always think (gpt-oss, DeepSeek-R1) used to answer nothing (they spent the whole reply budget thinking) and now get a thinking budget. A clearer action list in the chat prompt was tried and made the small models worse, so it stayed as it was. Run it again after pulling a model: `powershell -File tools\bot-model-eval.ps1 -Models "name1,name2" -Out docs\bot-model-eval.md` (`-V2` tries the alternative prompts).
VRAM is shared with the path tracer. A 20 GB card holds both comfortably; on 8–12 GB use a 3–4B model.

On a dedicated server, such as a Raspberry Pi, the model has its own settings (`servermodel`), and it's off until you turn it on. There's a small-model setup built for that in [PI-MODEL.md](PI-MODEL.md).

## LM Studio or llama.cpp

In `config/tekkitbots.cfg`:

```
localmodel {
    S:api=openai
    S:url=http://localhost:1234
    S:model=<the model name LM Studio shows>
}
```

## The model on another PC (worked example)

The smartest setup for a Pi server: the Pi runs Minecraft, your gaming PC runs the model, and the bots on the Pi ask the PC over your network.

On the PC (Windows):

1. Install Ollama, then in PowerShell: `ollama pull bonsai-2:9b`
2. Let other machines reach it: `setx OLLAMA_HOST 0.0.0.0`, then quit Ollama from the tray and start it again.
3. Allow it through the firewall once: `New-NetFirewallRule -DisplayName "Ollama" -Direction Inbound -Protocol TCP -LocalPort 11434 -Action Allow` (PowerShell as administrator).
4. Find the PC's address: `ipconfig` (the IPv4 address, say 192.0.2.50). Give the PC a fixed address in your router so it doesn't change.

On the Pi, in `config/tekkitbots.cfg`, `servermodel` section:

    S:url=http://192.0.2.50:11434
    S:model=bonsai-2:9b
    B:enabled=true

Or while the server runs: `/bot model use bonsai-2:9b http://192.0.2.50:11434`. Check from the Pi with `curl http://192.0.2.50:11434/api/tags`.

When the PC is off or asleep, the bots notice the model isn't answering and use their scripted chat and fixed priorities until it's back. The same works for LM Studio (`api=openai`, port 1234) and for a single-player game pointing at another machine.

## All the settings

| Setting | Default | |
|---|---|---|
| `mode` | `auto` | `auto` (on in single player; dedicated servers use the `servermodel` settings), `on`, `off` (off everywhere) |
| `autoPull` | `true` | ask Ollama to download the model if it's missing |
| `api` | `ollama` | `ollama` or `openai` |
| `url` | `http://localhost:11434` | the model server |
| `model` | `bonsai-2:9b` | the model's name on that server |
| `timeoutMs` | `8000` | slower than this and the bot answers from its script |
| `maxPerMinute` | `20` | most model calls a minute (all bots together) |
| `memory` | `true` | give the model the last lines with each player and what the bot remembers of them |
| `memoryLines` | `8` | lines of conversation kept per player |
| `events` | `true` | bots react to finds, quests, bosses and trips in their own words |
| `eventMinutes` | `4` | at most one such line per bot this often, and only with a player in earshot |
| `wordsFacts` | `auto` | the model words recipe, quest and day answers; `auto` means only models bigger than about 4B (small ones add made-up steps) |
| `cleanLanguage` | `true` | a model reply with swearing or slurs is replaced by a scripted line |

## Why these models

They were picked from 2026 rankings of models that run locally through Ollama ([MorphLLM's Ollama model list](https://www.morphllm.com/best-ollama-models), [LocalAIMaster's small-model guide](https://localaimaster.com/blog/small-language-models-guide-2026)). The aim was short chat replies that follow a fixed output format, at a size that fits next to a path-traced game.

Qwen 3.x models think before answering by default, which is slow and can break structured output when thinking is switched off through some endpoints ([ollama/ollama#14645](https://github.com/ollama/ollama/issues/14645)). So the mod asks for plain text with an `ACTION:` line and reads it itself, rather than relying on a JSON format.


## Swapping models

Any Ollama or OpenAI-style model works. In game, an admin types `/bot model use <model> [url] [ollama|openai]`; it switches at once and is saved to `config/tekkitbots.cfg`. Tested defaults (out of game, 9 checks): bonsai-2:9b 8/9, qwen3.5:4b 7/9, granite4.2:3b 7/9, bonsai-2:4b 7/9, bonsai-2:2b 7/9, qwen3.5:2b 6/9. Only bonsai-2:4b, bonsai-2:9b and qwen3.5:4b picked the sensible option in the planning check, which the model-driven bots now use. granite4.2:8b and gemma4:12b weren't tested (too big for the test machine).
