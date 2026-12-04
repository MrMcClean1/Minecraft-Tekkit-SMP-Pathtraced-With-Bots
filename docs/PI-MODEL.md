# A bot chat model on a Raspberry Pi (multiplayer)

On a dedicated server, the bots' language model is off unless you turn it on. The `servermodel` settings are made for a small machine with many players: one request at a time, a fair share for each player, and scripted answers whenever the model is busy.

## What fits in 3.5 GB

| Model | RAM in use (about) | Replies on a Pi 4 (estimate) | Notes |
|---|---|---|---|
| `granite4.2:3b` (default) | 2-2.5 GB | 15-40 s | The best quality that fits. It mostly follows the chat format; the mod drops any action your words don't point at. |
| `qwen3.5:2b-q4_K_M` | 2-2.5 GB | 15-40 s | The old default: 6/9 in tests. |
| `qwen3.5:0.8b` | 1-1.3 GB | 5-15 s | Faster and plainer. It often leaves out the action line, so bots stick to their scripted orders. |
| `qwen3.5:4b-q4_K_M` | 3.3 GB plus context | too slow | Doesn't leave room for anything else in 3.5 GB. |

I tested the 2B model's answers on a PC, not a Pi; the Pi timings are estimates for a Pi 4's CPU. Run `/bot model` in game to see whether replies arrive in time, and raise `timeoutMs` if they don't.

## Setting it up

On the Pi (64-bit Raspberry Pi OS or another 64-bit OS):

```
curl -fsSL https://ollama.com/install.sh | sh
ollama pull granite4.2:3b
```

Keep Ollama to one model and one request at a time, so it stays inside the RAM budget. Add these to its service (`sudo systemctl edit ollama`):

```
[Service]
Environment="OLLAMA_NUM_PARALLEL=1"
Environment="OLLAMA_MAX_LOADED_MODELS=1"
Environment="OLLAMA_KEEP_ALIVE=-1"
```

Then `sudo systemctl restart ollama`.

In the server's `config/tekkitbots.cfg`:

```
servermodel {
    B:enabled=true
    S:model=granite4.2:3b
    S:url=http://localhost:11434
}
```

If the model runs on another machine on your network, point `url` at it. On that machine, set `OLLAMA_HOST=0.0.0.0` so Ollama accepts connections from the network.

## How it shares the model between players

- **One question at a time.** The model's context is small (`context=1024`), and it runs on all four cores (`threads=4`).
- **Players first.** Questions aimed at a bot go ahead of general chat. Bots asking each other use the script unless `botToBot=true`.
- **Fair shares.** No player gets more than `perPlayerPerMinute` replies a minute (3 by default), and the whole server gets at most `maxPerMinute` (8 by default).
- **A short queue.** At most `queue` requests wait (4 by default). Beyond that, a bot answers from its script straight away instead of making anyone wait. A more important question can push out a less important one.
- **No waiting in silence.** While the model is busy with someone else, the bot says "hmm, one sec" (`thinkingNotice`).
- **A shared opening.** Every bot sends the same system prompt and puts its own name and situation after it. Ollama and llama.cpp can then reuse that worked-out opening, which saves most of the time a reply takes on a Pi.
- **Always loaded.** The model is never unloaded (`keep_alive -1`), so no reply waits for it to load again.

## llama.cpp instead of Ollama

llama.cpp's `llama-server` uses a little less memory than Ollama. Start it with the GGUF file, then set `api=openai` and point `url` at it:

```
llama-server -m qwen3.5-2b-q4_k_m.gguf -c 1024 -t 4 --port 8080
```

```
servermodel {
    B:enabled=true
    S:api=openai
    S:url=http://localhost:8080
    S:model=qwen3.5-2b
}
```

The mod asks llama.cpp to reuse the shared prompt (`cache_prompt`).

## All the settings

| Setting | Default | |
|---|---|---|
| `enabled` | `false` | Use a model on this dedicated server. |
| `api` | `ollama` | `ollama`, or `openai` for llama.cpp. |
| `url` | `http://localhost:11434` | Where the model server is. |
| `model` | `qwen3.5:2b-q4_K_M` | |
| `timeoutMs` | `45000` | Slower than this and the bot answers from its script. |
| `maxPerMinute` | `8` | Replies a minute for the whole server. |
| `perPlayerPerMinute` | `3` | Replies a minute for one player. |
| `queue` | `4` | Requests waiting at most. |
| `threads` | `4` | CPU threads. |
| `context` | `1024` | Context window in tokens. |
| `thinkingNotice` | `true` | The bot says "hmm" while it waits its turn. |
| `botToBot` | `false` | Bots talking to bots go through the model too. |
| `events` | `false` | Bots react to finds, quests and trips in their own words (more load). |

With the 2B model, recipe, quest and day answers are said plainly from the game's data (`localmodel wordsFacts=auto`); in tests it added made-up steps when asked to reword them.

Setting `localmodel mode=off` turns the model off everywhere, servers included.
