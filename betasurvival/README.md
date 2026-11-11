# Beta Survival (Minecraft 1.12.2, Forge)

Beta 1.7.3's survival rules for Tekkit SMP (2025): no sprinting, no hunger bar, food heals at once (as much as it
would have filled the bar: cooked porkchop 4 hearts, as in Beta), eating takes no time, and no healing over time.
Optional, on by default: each world keeps its own choice in the gamerule `betaSurvival` (the Create World screen has
a "Beta survival: ON" button; `/gamerule betaSurvival false` turns it off later), and the config's `enabledByDefault`
is the default for new worlds. Each rule is a setting in `config/betasurvival.cfg` (or Mods > Beta Survival > Config).

While you hold food, the hearts it would give back flash on your health bar (like AppleSkin, and the Beta pack's
Apple Slices, which is already its newest version, 1.0.2). Install it on the server and on
every client (the client side hides the food bar and the sprint key).

Build: `gradle build` (RetroFuturaGradle, CleanroomMC's ForgeDevEnv template; Gradle runs on Java 25, the mod
targets Java 8) -> `build/libs/betasurvival-<version>.jar`.

Self test: start a server with `-Dbetasurvival.selftest=true` (or set `extra_jvm_args` in gradle.properties and
`gradle runServer`): it checks the rules on a stand-in player, logs PASS / FAIL and stops the server.

How hunger is switched off: 1.12 heals by itself only with the food bar at 18 or more, and stops sprinting at 6 or
less. Everyone's food is held at 17 with no saturation or exhaustion, so it never heals by itself and never starves;
sprinting is stopped directly.
