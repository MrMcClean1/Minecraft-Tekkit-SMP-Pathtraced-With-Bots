# Tekkit Path Tracer (Minecraft 1.12.2)

The Beta Path Tracer's engine (OpenGL compute tracer, denoiser, FSR 3 upscaling) on Minecraft 1.12.2 with Forge,
for Tekkit SMP (2025). Client only.

What works so far (0.1.0, tested in the cloud on Mesa llvmpipe, vanilla 1.12.2 and the full Tekkit SMP pack):
the traced world (every block state's shape and textures read from its baked model, so modded blocks trace as
they look), water, lava, modded fluids in their own colour (oil, fuel), sky, sun, biome grass and leaf colours, block lights. Minecraft still draws entities, tile
entities (chests, machines' moving parts), particles, clouds and your hand on top, sorted by the traced depth.
The window opens borderless at the monitor's resolution (2560 x 1440 on a 1440p screen); `borderless=false` in
`config/betapt.properties` keeps Minecraft's normal window. The tracer starts on (`enabled=false` there to start off).
Keys: F7 on/off, Home view, F9 denoiser, F10 look, F4 presets (Options > Controls > Path Tracer).

Not yet: traced mobs and hand, tile entities as traced boxes, the Vulkan hardware tracer, the in-game settings
screen, LabPBR maps.

How it differs from Beta: 1.12 packs its textures into one atlas (8192 x 8192 with Tekkit's 20,000 textures);
`render/Atlas.java` copies them into a grid 128 tiles wide for the shaders. Chunks are 256 high, block states are
read through `Block.BLOCK_STATE_IDS` (12-bit ID, 4-bit meta), and the sun rises in the east.

Build: Java 25 for Gradle (RetroFuturaGradle), the mod targets Java 8 (Jabel for the newer syntax).

    gradle build      ->  build/libs/tekkitpt-0.1.0.jar   (put it in the instance's mods folder)

Test: `-Dtekkitpt.test=true` makes a flat creative world, builds a row of blocks and saves the view traced and with
Minecraft's renderer to `.minecraft/screenshots/tekkitpt-traced.png` and `-vanilla.png`, then quits.
