# Model prompt checks

Quick checks of the bots' model prompts against a running Ollama, outside the game (about a minute instead of a 20-minute game run).

- `ModelCheck.java`: small talk and the ACTION line.
- `ModelCheck2.java`: conversation memory, recipe and day answers worded from facts (with the same fall-back-to-plain rule the mod uses), events, jobs, and the scripted parsers.

Build the bots first (`cd bots && ./gradlew build`), then compile these against `bots/build/libs/tekkitbots-<version>-dev.jar` plus Gson, log4j-api, netty and the deobfuscated Minecraft jar from the Gradle cache, and run with a model name:

```
java -cp out:<those jars> com.mrmcclean.tekkitbots.social.ModelCheck2 qwen3.5:2b-q4_K_M
```

Results with `qwen3.5:2b-q4_K_M` (October 2026): 6–7 of 8. It handles memory, events and wording from facts; it can't pick a job from loose wording (the scripted "you're our miner" covers that), and when rewording facts it sometimes adds steps that aren't there, which is why small models say facts plainly by default.
