package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.quest.QuestNet;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Bots on VoxelMap's world map (M) and minimap: a waypoint per bot, "[Bot] Ash", moved to where the bot is every few
 * seconds (the bot menu's list from the server carries their positions). showOnMap in tekkitbots.cfg (on by default);
 * off removes them. VoxelMap is read by reflection, so the mod runs without it. The waypoints are this game's only:
 * stale ones from an earlier game are removed when the map starts.
 */
final class BotMapMarkers {
    private BotMapMarkers() {}
    static final String PREFIX = "[Bot] ";
    private static Boolean present;
    private static Object manager;
    private static Method getWaypoints, add, delete;
    private static Constructor<?> make;
    private static java.lang.reflect.Field fx, fy, fz, fdims, fenabled;
    private static final Map<String, Object> mine = new HashMap<>();
    private static int ticks;
    private static boolean cleaned;

    static void tick(Minecraft mc) {
        if (mc.world == null || mc.player == null) { mine.clear(); cleaned = false; return; }
        if (++ticks % 60 != 0) return;
        if (!ready()) return;
        try {
            if (!cleaned) { // stale markers saved by an earlier game
                cleaned = true;
                for (Object w : new ArrayList<>((List<?>) getWaypoints.invoke(manager)))
                    if (String.valueOf(w.getClass().getField("name").get(w)).startsWith(PREFIX)) delete.invoke(manager, w);
            }
            if (!BotConfig.showOnMap) { for (Object w : mine.values()) delete.invoke(manager, w); mine.clear(); return; }
            QuestNet.NET.sendToServer(new QuestNet.Request(5, "")); // fresh positions for next time
            JsonObject d = GuiBotMenu.data;
            if (d == null || !d.has("bots")) return;
            Set<String> seen = new HashSet<>();
            for (JsonElement e : d.getAsJsonArray("bots")) {
                JsonObject b = e.getAsJsonObject();
                if (!b.has("x") || !b.get("online").getAsBoolean()) continue;
                String name = PREFIX + b.get("name").getAsString();
                seen.add(name);
                int x = b.get("x").getAsInt(), y = b.get("y").getAsInt(), z = b.get("z").getAsInt(), dim = b.has("dim") ? b.get("dim").getAsInt() : 0;
                Object w = mine.get(name);
                if (w == null) {
                    TreeSet<Integer> dims = new TreeSet<>(); dims.add(dim);
                    w = make.newInstance(name, x, z, y, true, 0.3f, 0.9f, 1f, "", "", dims);
                    add.invoke(manager, w);
                    mine.put(name, w);
                } else {
                    fx.setInt(w, x); fy.setInt(w, y); fz.setInt(w, z);
                    @SuppressWarnings("unchecked") TreeSet<Integer> dims = (TreeSet<Integer>) fdims.get(w);
                    dims.clear(); dims.add(dim);
                }
            }
            for (Iterator<Map.Entry<String, Object>> it = mine.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Object> en = it.next();
                if (!seen.contains(en.getKey())) { delete.invoke(manager, en.getValue()); it.remove(); }
            }
        } catch (Throwable t) {
            present = false;
            com.mrmcclean.tekkitbots.TekkitBots.LOG.warn("Bots on VoxelMap's map stopped: {}", t.toString());
        }
    }

    private static boolean ready() {
        if (present == null) present = net.minecraftforge.fml.common.Loader.isModLoaded("voxelmap");
        if (!present) return false;
        if (manager != null) return true;
        try {
            Class<?> vm = Class.forName("com.mamiyaotaru.voxelmap.interfaces.AbstractVoxelMap");
            Object inst = vm.getMethod("getInstance").invoke(null);
            if (inst == null) return false;
            manager = inst.getClass().getMethod("getWaypointManager").invoke(inst);
            Class<?> wp = Class.forName("com.mamiyaotaru.voxelmap.util.Waypoint");
            make = wp.getConstructor(String.class, int.class, int.class, int.class, boolean.class, float.class, float.class, float.class, String.class, String.class, TreeSet.class);
            fx = wp.getField("x"); fy = wp.getField("y"); fz = wp.getField("z"); fdims = wp.getField("dimensions"); fenabled = wp.getField("enabled");
            getWaypoints = manager.getClass().getMethod("getWaypoints");
            add = manager.getClass().getMethod("addWaypoint", wp);
            delete = manager.getClass().getMethod("deleteWaypoint", wp);
            return true;
        } catch (Throwable t) {
            present = false; manager = null;
            com.mrmcclean.tekkitbots.TekkitBots.LOG.info("VoxelMap is there but its waypoints didn't answer ({}); bots aren't marked on its map", t.toString());
            return false;
        }
    }
}
