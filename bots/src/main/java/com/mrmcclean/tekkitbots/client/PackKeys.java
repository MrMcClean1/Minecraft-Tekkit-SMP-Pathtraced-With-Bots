package com.mrmcclean.tekkitbots.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * The pack's keys without clashes, in a new instance too: once, at the first title screen, keys other mods put on the
 * same key as another mod (or ours) move to free keys that fit. Only keys still on their mod's default move, so
 * nothing a player set changes. The same table as tools/keybinds.py (docs/INSTALL.md lists it). Done once per
 * instance (config/tekkitbots-keys.done); delete that file to run it again.
 */
public final class PackKeys {
    private PackKeys() {}
    private static boolean checked;

    static final Map<String, int[]> MOVES = new HashMap<>();
    static {
        m("key.narrator", 48, 0); m("invtweaks.key.sort", 19, 0); m("key.jei.focusSearch", 33, 0);
        m("Change Caster Focus", 33, 26); m("Change Goggles Lens", 36, 27); m("Open Spaceship Inventory", 33, 25);
        m("key.minimap.zoom", 44, 13); m("key.minimap.togglefullscreen", 45, 12); m("key.minimap.waypointhotkey", 49, 211);
        m("Hub Expand Key", 45, 39); m("Side Inventory Key", 46, 41); m("key.craftingGrid", 46, 43);
        m("Toggle Key", 47, 58); m("Mode Switch Key", 50, 66); m("ALT Key", 56, 184);
        m("keybind.railcraft.loco.faster", 52, 200); m("keybind.railcraft.loco.slower", 51, 208); m("keybind.railcraft.loco.reverse", 53, 203);
        m("keybind.railcraft.loco.whistle", 49, 205); m("keybind.railcraft.loco.mode", 50, 54); m("keybind.railcraft.cart.bed", 208, 83);
        m("key.music_player_previous", 79, 72); m("key.music_player_toggle", 80, 76); m("key.music_player_next", 81, 73); m("key.music_player_gui", 82, 71);
        // AE2's wireless terminals default to Shift+E/T/R/F/I, and a plain key still fires with Shift held: no Shift
        n("key.open_wireless_crafting_terminal.desc", 18, 49); n("key.open_wireless_terminal.desc", 20, 52);
        n("key.open_wireless_pattern_terminal.desc", 19, 0); n("key.open_wireless_fluid_terminal.desc", 33, 0); n("key.open_wireless_interface_terminal.desc", 23, 0);
    }
    private static void m(String name, int from, int to) { MOVES.put(name, new int[]{from, to}); }
    private static void n(String name, int from, int to) { MOVES.put(name, new int[]{from, to, 1}); } // and no modifier

    /** Keys that share on purpose: one works in menus or on a mount, the other in the world. */
    static final String[][] SHARED = {
            {"key.forward", "key.modernbetaforge.leftNav", "key.carpet_forward"}, {"key.back", "key.modernbetaforge.rightNav", "key.carpet_backward"},
            {"key.left", "key.jei.bookmark"}, {"key.sprint", "Boost Key", "key.control"}, {"key.playerlist", "binniecore.key.hold.for.help.tooltips", "key.toggle_focus.desc"},
            {"pe.key.fire_projectile", "key.jei.showRecipe"}, {"pe.key.mode", "key.jei.toggleOverlay"}, {"key.pickItem", "schematica.key.pickBlock"},
            {"key.loadToolbarActivator", "pe.key.armor_toggle"}, {"key.saveToolbarActivator", "pe.key.extra_function"}};

    public static boolean sharedOnPurpose(KeyBinding a, KeyBinding b) {
        for (String[] g : SHARED) {
            boolean ia = false, ib = false;
            for (String n : g) { ia |= n.equals(a.getKeyDescription()); ib |= n.equals(b.getKeyDescription()); }
            if (ia && ib) return true;
        }
        // a vanilla creative-only hotbar key and anything else
        return a.getKeyDescription().endsWith("ToolbarActivator") && !b.getKeyCategory().startsWith("key.categories")
                || b.getKeyDescription().endsWith("ToolbarActivator") && !a.getKeyCategory().startsWith("key.categories");
    }

    /** Forge counts a key bound to Ctrl/Shift/Alt itself as clashing with every Ctrl+/Shift+/Alt+ key. */
    public static boolean modifierArtifact(KeyBinding a, KeyBinding b) {
        java.util.List<Integer> mods = java.util.Arrays.asList(29, 157, 42, 54, 56, 184);
        return mods.contains(a.getKeyCode()) && b.getKeyModifier() != net.minecraftforge.client.settings.KeyModifier.NONE
                || mods.contains(b.getKeyCode()) && a.getKeyModifier() != net.minecraftforge.client.settings.KeyModifier.NONE;
    }

    static boolean vanillaOrOurs(KeyBinding k) {
        String c = k.getKeyCategory();
        return c.startsWith("key.categories") && !k.getKeyDescription().contains(".carpet") && !k.getKeyDescription().equals("key.control") && !k.getKeyDescription().equals("key.narrator")
                || c.equals("Tekkit Bots") || c.equals("Pack Music") || c.equals("Path Tracer");
    }

    static void once(Minecraft mc) {
        if (checked) return;
        checked = true;
        File done = new File(mc.gameDir, "config/tekkitbots-keys.done");
        if (done.isFile()) return;
        int moved = 0;
        for (KeyBinding k : mc.gameSettings.keyBindings) {
            int[] mv = MOVES.get(k.getKeyDescription());
            if (mv == null || k.getKeyCode() != mv[0] || k.getKeyCode() != k.getKeyCodeDefault()) continue;
            k.setKeyModifierAndCode(mv.length > 2 ? net.minecraftforge.client.settings.KeyModifier.NONE : k.getKeyModifierDefault(), mv[1]);
            moved++;
        }
        // anything still clashing (mods whose defaults differ from the table): the mod's key moves to the next free key
        int[] pool = {25, 39, 40, 41, 43, 12, 13, 26, 27, 66, 211, 58, 184, 54, 157, 72, 73, 75, 76, 77, 71, 201, 209, 199, 207, 210, 83, 78, 74, 181, 55};
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (KeyBinding k : mc.gameSettings.keyBindings) taken.add(k.getKeyCode());
        int next = 0;
        KeyBinding[] all = mc.gameSettings.keyBindings;
        for (int i = 0; i < all.length; i++) for (int j = 0; j < all.length; j++) {
            KeyBinding a = all[i], b = all[j];
            if (i == j || a.getKeyCode() == 0 || !a.conflicts(b) || sharedOnPurpose(a, b) || modifierArtifact(a, b)) continue;
            // move b if it's another mod's key on its default, and a is vanilla, ours, or comes first
            if (vanillaOrOurs(b) || b.getKeyCode() != b.getKeyCodeDefault() || (!vanillaOrOurs(a) && j < i)) continue;
            while (next < pool.length && taken.contains(pool[next])) next++;
            if (next >= pool.length) break;
            b.setKeyModifierAndCode(b.getKeyModifierDefault(), pool[next]);
            taken.add(pool[next]);
            moved++;
        }
        if (moved > 0) { KeyBinding.resetKeyBindingArrayAndHash(); mc.gameSettings.saveOptions(); }
        try { done.getParentFile().mkdirs(); java.nio.file.Files.write(done.toPath(), ("moved " + moved + " keys\n").getBytes("UTF-8")); } catch (Exception ignored) {}
        com.mrmcclean.tekkitbots.TekkitBots.LOG.info("Pack keys: moved {} clashing keys to free ones (docs/INSTALL.md)", moved);
    }
}
