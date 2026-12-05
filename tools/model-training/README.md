# Training the bots' model on the game

The bots ask a local model (Ollama, `qwen3.5:4b`) what to do next (`plan/ModelPlanner.java`). These scripts teach
it this pack's situations and the right picks: a LoRA adapter on Qwen3.5-4B, loaded in Ollama on top of the same
`qwen3.5:4b` (`FROM qwen3.5:4b` + `ADAPTER`), so the base model, its vision (bot-eye pictures) and its 4-bit size stay
as they are. It runs anywhere `qwen3.5:4b` runs, the GTX 1060 6 GB server included.

Everything big lives outside the repo in `C:\MinecraftBetaRaytracing\training` (venv, base weights, llama.cpp, data, runs).

## Once: setup (about 15 GB)

`training\setup.sh` (Git Bash): a venv with PyTorch for CUDA 12.8, Unsloth (transformers, peft, trl, datasets),
the `Qwen/Qwen3.5-4B` weights from Hugging Face, and `git clone --depth 1 https://github.com/ggml-org/llama.cpp`
for its LoRA-to-GGUF converter.

## Data

- `planner_gen.py`: situations written exactly as the game writes them (keep `SYSTEM`, the situation lines and the
  option labels in step with `ModelPlanner`), labelled by `judge()`: staying alive first (hurt, out in the night,
  mobs, no food; well underground counts as sheltered), then a teammate in trouble, then useful work (carry on, the
  quest, the job, a raid when it has a good sword and food), else a home or exploring. The judge only uses what the
  prompt shows. Real task names come from `training\corpus\doing.txt` (from the game logs), quests from the quest book.
  `--test` writes a held-out set with every acceptable answer, for scoring.
- `from_log.py`: real planner calls from a game. Turn on `B:logPrompts=true` in `tekkitbots.cfg`, play or let the
  bots run, then convert `logs\tekkitbots-prompts.log`: each situation is read back out of the prompt and labelled by
  the same judge (round trip checked: the test set written as a log and read back gives the same labels).

```
python planner_gen.py --n 6000 --seed 1 --out ..\..\..\training\data\planner-train-v2.jsonl
python planner_gen.py --n 400 --seed 99 --test --out ..\..\..\training\data\planner-test-v2.jsonl
python from_log.py <instance>\.minecraft\logs\tekkitbots-prompts.log --out ..\..\..\training\data\planner-real.jsonl
```

## Train, package, score

Nothing else on the graphics card (`ollama stop qwen3.5:4b`):

```
cd C:\MinecraftBetaRaytracing\training
venv\Scripts\python ..\Tekkit-AI-Companions\tools\model-training\train.py --data data\planner-train-v2.jsonl --out runs\planner-v2
venv\Scripts\python ..\Tekkit-AI-Companions\tools\model-training\export.py --run runs\planner-v2 --name minecraft-qwen:4b
python ..\Tekkit-AI-Companions\tools\model-training\eval_planner.py --models qwen3.5:4b,minecraft-qwen:4b --data data\planner-test-v2.jsonl
```

In game: `/bot model use minecraft-qwen:4b`, or `S:model=minecraft-qwen:4b` in `tekkitbots.cfg` (both `localmodel` and
`servermodel`) and `model.name=minecraft-qwen\:4b` in `classicbots.properties` (Classic, Indev, Alpha, Beta, and Beta
Modpack). On another PC (the server), copy `model-q4_k_m.gguf`, `mmproj-f16.gguf` and `Modelfile.gguf` over and run
`ollama create minecraft-qwen:4b -f Modelfile.gguf` there.

## Results

| Model | Planner test (400) | Notes |
|---|---|---|
| qwen3.5:4b | 256/400 (64.0%) | worst: going home at night 5/37, to bed 1/6, raids 3/10 (eval-base.md) |
| minecraft-qwen:4b-planner (planner-v2: 6000 examples, 2 epochs, rank 16, loss 0.050, 37 min on an RTX 5070 Ti) | 396/400 (99.0%) | home 36/37, bed 6/6, rest 62/62, food 55/55, raid 10/10; 263 ms median against 283 |

**minecraft-qwen:4b (all-v6)** (true 5-era universal model: Tekkit planner-v3 6,000 + real CompanionLab logs 150 + quests 4,000 + updated chat-v6 3,200 + Classic/Indev/Alpha/Beta/Modpack plans, blueprints & new-mod chat 3,600 = 16,950 examples, 2 epochs, loss 0.062, ~83 min on RTX 5070 Ti) and **minecraft-qwen:0.8b (v2)** (9,550 examples across all 5 eras, 2 epochs, loss 0.107, ~10 min on RTX 5070 Ti):

| Test | minecraft-qwen:4b (v5) | minecraft-qwen:4b (v6) | minecraft-qwen:0.8b (v2) |
|---|---|---|---|
| Tekkit Planner held-out (400) | 99.5% (398/400) | **98.8%** (395/400, 0 bad, 255 ms) | - |
| Tekkit Planner real game calls (150) | 100.0% (150/150) | **100.0%** (150/150, 0 bad, 219 ms) | - |
| Tekkit Quest questions (300) | 97.0% (291/300) | **96.3%** (289/300, 300/300 rules, 167 ms) | - |
| Tekkit Chat orders, small talk, new mods (300) | 95.0% (285/300) | **96.0%** (288/300, 300/300 rules, 150 ms) | - |
| Classic/Indev/Alpha/Beta Blueprints (30, incl. 4 new) | not trained | **100.0%** (30/30, 567 ms) | **100.0%** (30/30, 235 ms) |
| Classic/Indev/Alpha/Beta Planner format (150) | not trained | **100.0%** valid (76.7% exact, 164 ms) | **100.0%** valid (73.3% exact, 85 ms) |

**minecraft-qwen:4b (all-v5)** (formerly `tekkit-qwen:4b`; planner-v3 6000 + real CompanionLab logs 150 + quests 4000 + chat 3000 = 13,150 examples, 2 epochs, loss 0.056, 72 min on RTX 5070 Ti; works across Tekkit SMP, Beta 1.7.3, Beta Modpack, Alpha 1.1.2, Indev, and Classic 0.30):

| Test | qwen3.5:4b | minecraft-qwen:4b (v4) | minecraft-qwen:4b (v5) |
|---|---|---|---|
| Planner held-out (400; v3 for v5) | 64.0% | 98.8% | **99.5%** (398/400, 0 bad JSON, 252 ms) |
| Planner real game calls (150, CompanionLab) | | 88/150 (fixed judge) | **100.0%** (150/150, 0 bad JSON, 222 ms) |
| Quest questions (300, phrasings held out) | 6.7% | 97.3% | **97.0%** (291/300, 167 ms) |
| Chat orders, small talk, tricks (300) | 55.3% | 93.0% | **95.0%** (285/300, 147 ms) |
| `tools/bot-model-eval.ps1 -V2` (25, never trained on) | 19/25 | 25/25 | **25/25** (158 ms) |

Pre-built weights (`model-q4_k_m.gguf` split into two parts, `mmproj-f16.gguf`, `Modelfile.gguf`, LoRA adapter zip, `SHA256SUMS.txt`, and `install-minecraft-qwen.ps1`) are published on GitHub Releases:
https://github.com/MrMcClean1/Minecraft-Tekkit-SMP-Pathtraced-With-Bots/releases/tag/model-minecraft-qwen-4b-v5

**minecraft-qwen:4b (all-v4)** (planner 6000 + quests 4000 + chat 3000, 2 epochs, loss 0.056, 70 min), against
qwen3.5:4b on the same held-out tests (new phrasings and new player lines, never trained on):

| Test | qwen3.5:4b | minecraft-qwen:4b | on the GTX 1060 |
|---|---|---|---|
| Planner (400) | 64.0% | 98.8% | 98/100, 1,668 ms |
| Quest questions (300, every quest, phrasings held out) | 6.7% | 97.3% | |
| Chat orders, small talk, tricks (300) | 55.3% | 93.0% | 92.7%, 985 ms |
| tools/bot-model-eval.ps1 -V2 (25, never trained on) | 19/25 | 25/25 | |

Most chat misses left are `bring` where the test wanted `get` ("we need 8 sticks, go get them"). On the GTX 1060:
100% on the GPU, 3.2 GB, 4,300 of 6,144 MiB on the card in all.

On the GTX 1060 6 GB server (Ollama 0.40.18, first 100 test cases, through an SSH tunnel): qwen3.5:4b 65/100 in
1,820 ms median, minecraft-qwen:4b-planner 99/100 in 1,694 ms, 100% on the GPU, 3.2 GB (4,267 of 6,144 MiB used on the
card in all). Same files, same Ollama version as here: copy `model-q4_k_m.gguf`, `mmproj-f16.gguf` and
`Modelfile.gguf`, then `ollama create` there.

The planner test comes from the same generator as the training data (other seed), so it shows the rules were
learned; real games (`from_log.py` on logged calls, and the bot test) show how far that carries.

Ollama no longer loads LoRA adapters (`ADAPTER` gives "LoRA adapters are no longer supported") and only quantizes
safetensors imports to int4/int8/nvfp4/mxfp4/mxfp8, so `export.py` merges, converts with llama.cpp and quantizes to
Q4_K_M with `llama-quantize` (llama.cpp's Windows CPU build in `training\llama-bin`): 2.6 GB model + 0.67 GB vision
projector, the same 3.3 GB and layout as `qwen3.5:4b`.
