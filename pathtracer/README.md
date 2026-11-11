# Tekkit Path Tracer (Minecraft 1.12.2)

The Beta Path Tracer on Minecraft 1.12.2 with Forge, for Tekkit SMP (2025). Client only.

What it does:

- The traced world: every block state's shape and textures read from its baked model, so modded blocks trace the
  way they look. Water, lava, modded fluids in their own colour (oil, fuel), sky, sun, biome grass and leaf
  colours, block lights in their texture's colour.
- Blocks whose look comes from their tile entity (Forge Multipart and microblocks, ProjectRed, Chisels & Bits,
  Charset, machines that keep their facing there) are read from the world block by block and given rows of their
  own in the block table (the IDs no block uses: about 1,000 x 16 in Tekkit), so they trace as they look.
- Traced mobs and tile entities (chests, signs, modded machines' moving parts): their model boxes, recorded from
  Minecraft's own renderers each frame, cast shadows and are lit like the world. Renderers that draw quads
  themselves (Forge's fast renderers, items, paintings, display lists like Energy Control's) become thin boxes in
  their texture's colour. Particles, rain, name tags and your first-person hand are drawn by Minecraft.
- Two tracers: Vulkan ray tracing hardware (the default where the GPU has it) and OpenGL compute, with the same
  denoiser and AMD FSR 3.1 upscaling.
- Settings: Options > Video Settings > Path Tracer... (or Mods > Tekkit Path Tracer > Config), with the Effects page.
- Keys: F6 on/off, F12 view, End denoiser, F10 look, Insert presets (Options > Controls > Path Tracer). On first start,
  any of these another mod already uses moves to a free key and a chat message says which.
- The window opens filling the screen (a normal window, sized to the desktop minus the taskbar).

`config/betapt.properties`: `enabled=false` starts with the tracer off; `windowFit=false` keeps the launcher's
window size; `borderless=true` makes it frameless at the full screen resolution.

How it differs from Beta: 1.12 packs its textures into one atlas (8192 x 8192 with Tekkit's 20,000 textures);
`render/Atlas.java` copies them into a grid 128 tiles wide for the shaders. Chunks are 256 high, block states are
read through `Block.BLOCK_STATE_IDS` (12-bit ID, 4-bit meta), and the sun rises in the east.

Not on 1.12 (yet): the traced first-person hand, traced light on particles and rain, LabPBR resource packs.

Build: Java 25 for Gradle (RetroFuturaGradle), the mod targets Java 8 (Jabel for the newer syntax).

    .\gradlew build -x test -x downloadFernflower   ->  build/libs/tekkitpt-<version>.jar   (put it in the instance's mods folder)

The Vulkan side (`src/vk`) is built against LWJGL 3 and loads in its own class loader; its shader is compiled with
`scripts/compile-vk-shaders.sh` (glslangValidator).

## Pack test

Like the Beta modpack's test: it makes a flat creative world "TekkitPTTest" and checks, with Minecraft's renderer
and the tracer (see also ../docs/TESTING.md):

- start-up: OpenGL 4.3, the texture grid, the hooks, the window size, whether Vulkan ray tracing runs
- block gallery: each mod's blocks on a floor in the sky (each page on fresh ground, fluids in a glass rim), the
  traced colour of each compared with Minecraft's (purple "no texture", much darker or brighter, or a different
  colour gets flagged; light blocks only for "no texture"). Forestry's saplings, leaves and pods are left out: set
  without their item's data they crash the game.
- lights at midnight: each light block lights the floor beside it
- mobs (vanilla and modded) and tile entities: traced, or flagged as left to Minecraft
- menus: the Path Tracer and Effects pages and Video Settings at every GUI scale, no button overlapping or off screen
- keys: clashes with other mods' keys
- presets: each one renders
- dimensions: the Nether, the End, the Twilight Forest, the Aether, Galacticraft's Moon, Mars, Asteroids and Venus
  (the full test: every dimension), with frame times

Start it: Options > Video Settings > Path Tracer... > Effects... > "Test at title screen" (Quick or Full), or put
an empty file `run` in `.minecraft\tekkitpt-test\` ("full" in it for the full test) and start the game, or
`-Dtekkitpt.test=quick|full` (`-Dtekkitpt.test.only=gallery,lights,mobs,menus,keys,presets,dims` for some parts).
Quick takes a few minutes on a real GPU; Full goes through every block state and dimension.
Results: `.minecraft\tekkitpt-test\<date>_<time>\report.txt` and the pictures. The game closes when it's done.
