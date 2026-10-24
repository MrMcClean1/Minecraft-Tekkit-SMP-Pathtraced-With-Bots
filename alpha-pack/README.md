# Alpha 1.1.2_01 resource pack builder

An optional resource pack that gives Tekkit SMP (2025) the look of Minecraft Alpha 1.1.2_01. No Mojang art is in this repository: the builder makes the pack on your computer from Mojang's own jars.

Double-click `build-alpha-pack.bat` (Windows; it runs `BuildAlphaPack.java` with Java). It:

1. Downloads Mojang's Alpha 1.1.2_01 and 1.12.2 client jars and checks them by SHA-1.
2. Writes `Alpha 1.1.2_01.zip`. Put it in the instance's `resourcepacks` folder and turn it on in Options > Resource Packs.

**What changes:**

- Blocks and items that existed in Alpha
- The mobs, armour and chests
- The GUI, font and particles
- The sun, moon and clouds
- One flat Alpha grass and leaf colour (grass tiles and oak leaves are divided by it, so tinted mod blocks still look right)

**What stays the same:** newer and modded blocks keep their own textures, and water, lava and fire stay 1.12.2's.
