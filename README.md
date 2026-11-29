# Tekkit SMP Plus: path tracing, AI players and Beta rules for Tekkit SMP (2025)

Mods for the Technic pack **Tekkit SMP (2025)** (Minecraft 1.12.2, Forge 14.23.5.2860):

| | |
|---|---|
| [`pathtracer/`](pathtracer) | **Tekkit Path Tracer.** Real-time path-traced light, shadows and reflections for the whole pack. It uses Vulkan hardware ray tracing where the GPU has it and OpenGL 4.3 compute elsewhere, with temporal and spatial denoising and AMD FSR 3.1 upscaling. Modded blocks, machines, mobs and multiparts are traced the way they look in game. Client only. |
| [`music/`](music) | **Pack Music.** A music player (Y): play, pause, skip, volume, and which tracks play on each screen and in each dimension, with classic Minecraft, Aether and Twilight Forest music. Client only. |
| [`bots/`](bots) | **Tekkit Bots.** AI players that join as real players and work their way up through the pack on their own. They chat (with proximity chat), team up with you and each other, trade, follow orders, do the quest book, go to the Nether, Aether and Twilight Forest, take on bosses, run IC2 machines and learn from experience. You get the same quest book on J. A local AI model for chat (Ollama) is optional, with a small setup for a Raspberry Pi server. Server side, so players don't need it (the quest book screen needs it on the client). |
| [`betasurvival/`](betasurvival) | **Beta Survival.** Beta 1.7.3 survival rules: no sprinting, no hunger, food heals at once, no natural healing. |
| [`alpha-pack/`](alpha-pack) | **Alpha resource pack builder.** Builds an Alpha 1.1.2_01 look from Mojang's own jars (nothing copyrighted is in the repo). |

## Quick start

1. Install Tekkit SMP (2025) from the Technic launcher (or a MultiMC/Prism instance with the same mods).
2. Put the jars from the [latest release](../../releases) in the pack's `mods` folder.
3. Start a world. The path tracer is on (F6 toggles it, unless another mod already has F6: then it moves to a free key and says so in chat), and three bots join. Say "hi" in chat.

Full instructions: [docs/INSTALL.md](docs/INSTALL.md).

## What you need

- **Path tracer:** a GPU with OpenGL 4.3, which covers any card from the last ten years. Vulkan ray tracing needs an RT-capable card (NVIDIA RTX, AMD RX 6000 or newer, Intel Arc); without one it uses OpenGL compute. It was developed on an AMD Radeon RX 7900 XT.
- **Bots:** nothing extra. For the optional local AI brain: [Ollama](https://ollama.com) and ~3.4 GB of VRAM for `qwen3.5:4b` (auto-pulled) or our fine-tuned **`minecraft-qwen:4b`** model on [GitHub Releases](../../releases) (99.5% planner, 95% chat, 25/25 eval; also works with Classic, Indev, Alpha, Beta, and Beta Modpack bots). See [docs/LOCAL-MODEL.md](docs/LOCAL-MODEL.md) and [tools/model-training/README.md](tools/model-training/README.md).
- **Java 8** for the game. Building needs Java 25 (Gradle) and downloads Java 8 for the mods.

## Talking to the bots

```
<You> Ash, follow me
<Ash> Lead the way, MrMcClean.
<You> bring me 16 iron
<Ash> Okay, 16 Iron Ingot coming up.
<You> join my team
<Ash> Count me in. Team Builders!
<Bea> Ash, can you give me 3 Coal?
<Ash> Sure, here's 3 Coal.
```

The bots understand orders, item requests, team-ups, trades and questions. The full list, commands, settings, the learning and the anti-grief rules are in [bots/README.md](bots/README.md).

## Documentation

- [docs/INSTALL.md](docs/INSTALL.md): installing, settings, keys
- [pathtracer/README.md](pathtracer/README.md): the path tracer (how it works on 1.12, settings, limits)
- [bots/README.md](bots/README.md): the bots
- [docs/LOCAL-MODEL.md](docs/LOCAL-MODEL.md): the optional local AI model for bot chat
- [docs/PI-MODEL.md](docs/PI-MODEL.md): a small model for bot chat on a multiplayer server or Raspberry Pi
- [docs/TESTING.md](docs/TESTING.md): the in-game tests for both mods
- [docs/PORTING.md](docs/PORTING.md): servers, the Raspberry Pi, and other Minecraft versions
- [betasurvival/README.md](betasurvival/README.md): Beta survival rules
- [CHANGELOG.md](CHANGELOG.md)

## Building

Each mod is its own Gradle project (RetroFuturaGradle):

```
cd pathtracer && ./gradlew build     # build/libs/tekkitpt-<version>.jar
cd bots && ./gradlew build           # build/libs/tekkitbots-<version>.jar
cd music && ./gradlew build          # build/libs/packmusic-<version>.jar
cd betasurvival && ./gradlew build   # build/libs/betasurvival-<version>.jar
```

The version is `mod_version` in each project's `gradle.properties`. `JAVA_HOME` has to point at a Java 25 JDK when you run Gradle.

Gradle runs on Java 25; the mods are compiled for Java 8 (Jabel lets the source use newer syntax). The first build downloads and decompiles Minecraft, which takes a few minutes. GitHub Actions builds all four on every push and attaches the jars to a release when a `v*` tag is pushed (`.github/workflows`).

## Related

These grew out of the Beta Path Tracer for Minecraft Beta 1.7.3 and its modpack (separate repositories).

## Licence

MIT (see [LICENSE](LICENSE)). The Gradle setup is based on CleanroomMC's ForgeDevEnv template (MIT). Minecraft is Mojang's; no Mojang assets are included.
