#!/usr/bin/env python3
"""Pack keybinds without clashes: moves the keys that fight each other to free keys that make sense, then lists any
clash left. Close the game first (it rewrites options.txt when it exits).

Usage: python tools/keybinds.py [path/to/.minecraft/options.txt] [--check]
The first run keeps the original as options.txt.before-keybinds. A key is only moved if it's still on the pack's
default (anything you set yourself stays). --check only lists clashes.
"""
import os, shutil, sys

# name in options.txt (after "key_") -> (pack default it had, or a tuple of them, new key). LWJGL key codes.
MOVES = {
    "Bot menu": (48, 35),                      # B -> H (tap H: bot menu, hold H: order wheel); B stays Baubles
    "key.narrator": (48, 0),                   # B -> none (Ctrl+B still toggles the narrator)
    "invtweaks.key.sort": (19, 0),             # R -> none: middle-click sorts; R is JEI's recipe key in menus
    "key.jei.focusSearch": (33, 0),            # F -> none: F swaps the hovered item to your off hand in menus; click JEI's search box
    "Change Caster Focus": (33, 26),           # F -> [   (Thaumcraft's casters; G stays the caster toggle)
    "Change Goggles Lens": (36, 27),           # J -> ]   (J stays the quest book)
    "Open Spaceship Inventory": (33, 25),      # F -> P   (Galacticraft, in a rocket)
    "key.minimap.zoom": (44, 13),              # Z -> =   (Mo' Creatures keeps Z for flying mounts)
    "key.minimap.togglefullscreen": (45, 12),  # X -> -
    "key.minimap.waypointhotkey": (49, 211),   # N -> Delete
    "Hub Expand Key": (45, 39),                # X -> ;
    "Side Inventory Key": (46, 41),            # C -> `
    "key.craftingGrid": (46, 43),              # C -> \   (Translocators)
    "Toggle Key": (47, 58),                    # V -> Caps Lock (on/off)
    "Mode Switch Key": (50, 66),               # M -> F8 (M stays the minimap menu)
    "ALT Key": (56, 184),                      # Left Alt -> Right Alt (Left Alt stays Chisels & Bits' mode)
    "keybind.railcraft.loco.faster": (52, 200),   # train controls on the arrow keys
    "keybind.railcraft.loco.slower": (51, 208),
    "keybind.railcraft.loco.reverse": (53, 203),  # was /, the command key
    "keybind.railcraft.loco.whistle": (49, 205),
    "keybind.railcraft.loco.mode": (50, 54),      # M -> Right Shift
    "key.music_player_previous": ((79, 75), 72),  # numpad 1-4, 0 and 4 are WAILA's, 6 is HammerCore's:
    "key.music_player_toggle": (80, 76),          # the other music player goes to numpad 8, 5, 9 and 7
    "key.music_player_next": ((81, 77), 73),
    "key.music_player_gui": (82, 71),
    "keybind.railcraft.cart.bed": (208, 83),      # Down -> numpad . (Down is the train's "slower")
    # our own mods' old defaults (new defaults are in the mods themselves)
    "Path tracer on/off": (65, 64),            # F7 (More Overlays) -> F6
    "Path tracer view": (199, 88),             # Home (Smooth Font) -> F12
    "Path tracer denoiser": (67, 207),         # F9 (More Overlays) -> End
    "Path tracer preset": (210, 62),           # Insert -> F4 (consistent across all versions)
    "MAtmos": (62, 210),                       # F4 -> Insert (frees F4 for Path tracer preset)
    "Bot order wheel (hold)": (47, 0),         # an early build had its own key: now it's holding H
}

# keys whose pack default has a modifier (code:MODIFIER as options.txt writes it) -> new value. In 1.12 a key with no
# modifier still fires while Shift is held, so Shift+E opened the inventory and the AE2 terminal together.
MOVES_FULL = {
    "key.open_wireless_crafting_terminal.desc": ("18:SHIFT", "49"),   # Shift+E -> N
    "key.open_wireless_terminal.desc": ("20:SHIFT", "52"),            # Shift+T -> .
    "key.open_wireless_pattern_terminal.desc": ("19:SHIFT", "0"),     # Shift+R -> none (right-click the terminal)
    "key.open_wireless_fluid_terminal.desc": ("33:SHIFT", "0"),       # Shift+F -> none
    "key.open_wireless_interface_terminal.desc": ("23:SHIFT", "0"),   # Shift+I -> none (Aether's accessories keep I)
}

# keys that share on purpose: one only works in menus or when riding/flying, the other in the world
SHARED_ON_PURPOSE = [
    {"key.forward", "key.modernbetaforge.leftNav", "key.carpet_forward"},
    {"key.back", "key.modernbetaforge.rightNav", "key.carpet_backward"},
    {"key.left", "key.jei.bookmark"},
    {"key.sprint", "Boost Key", "key.control"},
    {"key.playerlist", "binniecore.key.hold.for.help.tooltips", "key.toggle_focus.desc"},  # AE2's TAB is in its terminal only
    {"pe.key.fire_projectile", "key.jei.showRecipe"},
    {"pe.key.mode", "key.jei.toggleOverlay"},
    {"key.loadToolbarActivator", "pe.key.armor_toggle"},
    {"key.saveToolbarActivator", "pe.key.extra_function"},
    {"key.pickItem", "schematica.key.pickBlock"},
]

def find():
    for p in sys.argv[1:]:
        if not p.startswith("--"): return p
    for p in [os.path.expanduser(r"~/Desktop/MultiMC/instances/TekkitSMP/.minecraft/options.txt"),
              os.path.expanduser(r"~/AppData/Roaming/MultiMC/instances/TekkitSMP/.minecraft/options.txt"), "options.txt"]:
        if os.path.isfile(p): return p
    sys.exit("No options.txt found: pass its path")

path = find()
lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
moved = []
if "--check" not in sys.argv:
    for i, l in enumerate(lines):
        if not l.startswith("key_"): continue
        name, val = l[4:].split(":", 1)
        if name in MOVES_FULL and val == MOVES_FULL[name][0]:
            lines[i] = "key_" + name + ":" + MOVES_FULL[name][1]; moved.append(name); continue
        parts = val.split(":")
        old = MOVES.get(name, (None,))[0]
        if name in MOVES and parts[0].lstrip("-").isdigit() and int(parts[0]) in (old if isinstance(old, tuple) else (old,)):
            parts[0] = str(MOVES[name][1]); lines[i] = "key_" + name + ":" + ":".join(parts); moved.append(name)
    if moved:
        if not os.path.exists(path + ".before-keybinds"): shutil.copyfile(path, path + ".before-keybinds")  # the first run's copy is the original
        open(path, "w", encoding="utf-8").write("\n".join(lines) + "\n")
by = {}
for l in lines:
    if not l.startswith("key_"): continue
    name, val = l[4:].split(":", 1)
    code, mod = (val.split(":") + [""])[:2]
    if code in ("0",): continue
    by.setdefault((code, mod), set()).add(name)
left = []
for k, names in by.items():
    if len(names) < 2: continue
    if any(names <= s for s in SHARED_ON_PURPOSE): continue
    left.append((k, sorted(names)))
print(f"{path}: moved {len(moved)} keys" + (f" ({', '.join(moved)})" if moved else ""))
for (code, mod), names in left: print("   still shared:", code, mod, names)
print("No clashes left." if not left else f"{len(left)} clashes left.")
sys.exit(1 if left else 0)
