# Run the companion prototype

Build from the bots directory on the development PC. The second command starts a minimal Forge 1.12.2 dedicated server with the existing offline cache.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot'
.\gradlew.bat --offline build -x downloadFernflower
.\gradlew.bat --offline runServer -x downloadFernflower
```

For the full modpack, install the built tekkitbots-2.1.2.jar on a matching server and client. Join a disposable overworld and run `/bot test companion` as an operator. The suite moves players, places blocks and changes game rules. Read the resulting report under the server's tekkitbots-test directory.

## Configure inference

Singleplayer uses the localmodel section in config/tekkitbots.cfg. Select mode auto and model qwen3.5:4b. For multiplayer, start Ollama with the model installed on the server host and set the following entries inside the existing servermodel section.

```text
B:enabled=true
S:api=ollama
S:url=http://localhost:11434
S:model=qwen3.5:4b
I:context=1024
```

Enable modelPlanning and serverModelPlanning for autonomous job selection. On the GTX 1060 host, run `pwsh -File tools/companion-server-benchmark.ps1` from the checkout root. It measures five food decisions after warmup and reports model VRAM and effective context. Check GPU placement with `ollama ps`. Use the gameplay suite separately to exercise movement, player orders, occlusion and recovery.

When Minecraft and the GPU are on separate PCs, keep Ollama listening on the GPU host's loopback address. Set the Minecraft servermodel URL to http://127.0.0.1:21434. From the Minecraft host, use SSH local forwarding to reach the GPU host. For the portable Windows installation, the following starts the forward and the model service together. Substitute your SSH identity and host.

```powershell
ssh -o ExitOnForwardFailure=yes -i <identity-file> -L 127.0.0.1:21434:127.0.0.1:11434 <user@host> C:\TekkitCompanionAI\start-ollama.cmd
```

Keep that session open while playing. If Ollama is already running on the GPU host, use the same forward with `-N` and omit the remote command.

## Run the singleplayer checks

These commands use the disposable CompanionLab instance on the development PC. Run one at a time from the repository root.

```powershell
.\tools\companion-test.ps1 -CachedLaunch -Tracer off
.\tools\companion-test.ps1 -CachedLaunch -Tracer on -Vision
python tools/companion-stalled-model.py
python tools/companion-replay.py docs/companion
```

Optional vision uses visionBots to select bots by name. Each frame is an independent 256 by 192 raster of nearby loaded world geometry from the bot's eyes. On a dedicated server the bots use game-side sight and text planning. Immediate retreat and follow resumption run on the game thread.

## Verified runs on November 25, 2026

| Configuration | Result |
| --- | --- |
| Tekkit SMP singleplayer, RTX 5070 Ti, path tracing and vision enabled | 20/20. First retreat in 276 ms. Qwen selected food. See singleplayer-vision-planning.txt. |
| Singleplayer, vision and planning requests stalled | 20/20. The planning slot was released and follow resumed. See stalled-inference.txt. |
| Dedicated Forge development server, separate network client, Qwen on GTX 1060 6 GB | 17/17 in 21 seconds. First retreat in 649 ms, follow resumed in 2 s, food plan accepted in 1 s. See gtx1060-multiplayer.txt. |

On the GTX 1060 with driver 582.78, Ollama 0.40.18 loaded all 33 layers of Qwen3.5-4B Q4_K_M onto the GPU. The runner reported 2,929 MiB VRAM and a 2,048-token effective context. Five warm benchmark requests produced five correct food choices with a median of 1,088 ms. A separate gameplay run overlapping setup and benchmark traffic waited 22 seconds for an accepted plan. Immediate game actions continued during the wait.

Replaying the six recorded images on the RTX 5070 Ti detected both visible creepers with zero false alarms. Player visibility was correct in five of six scenes. Median image response time was 326 ms. These encounters established no improvement over game-side sensing for evasive movement, so vision stays optional.
