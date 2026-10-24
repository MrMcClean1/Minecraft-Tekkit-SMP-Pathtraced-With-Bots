# Tekkit SMP (2025) path tracing and Beta rules

Minecraft 1.12.2 / Forge, for the Technic pack Tekkit SMP (2025), v1.0.5.

- `betasurvival/`: Beta 1.7.3 survival rules (no sprinting, no hunger, food heals at once, no natural healing).
- `alpha-pack/`: an optional Alpha 1.1.2_01 resource pack. Double-click `build-alpha-pack.bat`: it downloads Mojang's Alpha 1.1.2_01 and 1.12.2 jars (checked by SHA-1) and writes `Alpha 1.1.2_01.zip`. Blocks and items that existed in Alpha, the mobs, armour, chests, GUI, font, particles, sun, moon and clouds, with one flat Alpha grass and leaf colour. Newer and modded blocks keep their own textures; water, lava and fire stay 1.12.2's.
- MultiMC: instance `Tekkit SMP` (MultiMC/instances/TekkitSMP): Minecraft 1.12.2, Forge 14.23.5.2860, the pack's 197 mod and config zips from Technic's Solder, Beta Survival, The Aether 1.5.4.1 (Modrinth), Twilight Forest 3.11.1021 (CurseForge), its own Java 8 (MultiMC/java/jdk8u504-b01-jre), 6 GB.
- `pathtracer/`: the Beta Path Tracer ported to 1.12.2 (Tekkit Path Tracer 0.1.0: the traced world, mobs and machines, Vulkan or OpenGL, a pack test). See its README.
- Next: traced mobs, tile entities and the Vulkan tracer on 1.12.2, and player bots.
