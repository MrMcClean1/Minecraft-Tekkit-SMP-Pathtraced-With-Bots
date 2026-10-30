package com.mrmcclean.tekkitbots.travel;

import com.mrmcclean.tekkitbots.BotConfig;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Loader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Far terrain from Distant Horizons, when it's installed: the ground's height, what's on top (water, sand, stone)
 * and the biome, far past the loaded chunks, from DH's saved level-of-detail data (its API, read by reflection so
 * the mod runs without DH). Bots use it to plan long trips and exploring: they see oceans, mountains and new
 * biomes before they get there.
 */
public final class FarTerrain {
    private FarTerrain() {}

    /** What DH knows about one column. */
    public static final class Column {
        public final int top; public final boolean water; public final String surface, biome;
        Column(int top, boolean water, String surface, String biome) { this.top = top; this.water = water; this.surface = surface; this.biome = biome; }
    }

    private static Boolean present;
    private static Object repo, worldProxy, cache;
    private static Method column, levels, wrapped;
    private static Field payload, success, topY, state, biomeW;

    public static boolean available() {
        if (!BotConfig.useDistantHorizons) return false;
        if (present == null) present = Loader.isModLoaded("distanthorizons");
        if (!present) return false;
        if (repo == null) try {
            Class<?> d = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
            repo = d.getField("terrainRepo").get(null);
            worldProxy = d.getField("worldProxy").get(null);
            if (repo == null || worldProxy == null) return false;
            Class<?> lw = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper");
            Class<?> cc = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataCache");
            column = repo.getClass().getMethod("getColumnDataAtBlockPos", lw, int.class, int.class, cc);
            levels = worldProxy.getClass().getMethod("getAllLoadedLevelWrappers");
            wrapped = Class.forName("com.seibel.distanthorizons.api.interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject");
            cache = repo.getClass().getMethod("createSoftCache").invoke(repo);
            Class<?> res = Class.forName("com.seibel.distanthorizons.api.objects.DhApiResult");
            payload = res.getField("payload"); success = res.getField("success");
            Class<?> pt = Class.forName("com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint");
            topY = pt.getField("topYBlockPos"); state = pt.getField("blockStateWrapper"); biomeW = pt.getField("biomeWrapper");
        } catch (Throwable e) { present = false; repo = null; com.mrmcclean.tekkitbots.TekkitBots.LOG.info("Distant Horizons is there but its API didn't answer ({}); bots explore without it", e.toString()); return false; }
        return true;
    }

    private static Object levelFor(World w) {
        try {
            if (!(Boolean) worldProxy.getClass().getMethod("worldLoaded").invoke(worldProxy)) return null;
            for (Object l : (Iterable<?>) levels.invoke(worldProxy)) if (wrapped.invoke(l) == w) return l;
        } catch (Throwable ignored) {}
        return null;
    }

    // DH answers from its own threads (and may need the server thread to), so it's never asked on the server
    // thread: a worker asks, the answers are kept by chunk, and Explore uses what's known so far.
    private static final java.util.concurrent.ConcurrentHashMap<Long, Column> known = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<Long> asked = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Column NONE = new Column(Integer.MIN_VALUE, false, "", "");
    private static final java.util.concurrent.ThreadPoolExecutor WORKER = new java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(128), r -> { Thread t = new Thread(r, "Tekkit Bots far terrain"); t.setDaemon(true); return t; },
            new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());

    private static long key(World w, int x, int z) { return ((long) w.provider.getDimension() << 48) ^ ((long) (x >> 4) & 0xFFFFFFL) << 24 ^ ((long) (z >> 4) & 0xFFFFFFL); }

    /** What's known about the column at x, z (the chunk's), or null: not known yet (it's asked for in the background) or DH has nothing. */
    public static Column at(World w, int x, int z) {
        if (!available()) return null;
        long k = key(w, x, z);
        Column c = known.get(k);
        if (c != null) return c == NONE ? null : c;
        if (asked.add(k)) {
            if (known.size() > 20000) { known.clear(); asked.clear(); }
            WORKER.execute(() -> { Column got = fetch(w, x, z); known.put(k, got == null ? NONE : got); });
        }
        return null;
    }

    private static Column fetch(World w, int x, int z) {
        Object level = levelFor(w);
        if (level == null) return null;
        try {
            Object r = column.invoke(repo, level, x, z, cache);
            if (r == null || !(Boolean) success.get(r)) return null;
            Object[] pts = (Object[]) payload.get(r);
            if (pts == null || pts.length == 0) return null;
            // the highest point with something in it
            Object best = null; int bestY = Integer.MIN_VALUE;
            for (Object p : pts) {
                if (p == null) continue;
                Object sw = state.get(p);
                Object st = sw == null ? null : wrapped.invoke(sw);
                if (!(st instanceof IBlockState) || ((IBlockState) st).getMaterial() == Material.AIR) continue;
                int y = topY.getInt(p);
                if (y > bestY) { bestY = y; best = p; }
            }
            if (best == null) return null;
            IBlockState st = (IBlockState) wrapped.invoke(state.get(best));
            Object bw = biomeW.get(best);
            String biome = "";
            if (bw != null) try { biome = String.valueOf(bw.getClass().getMethod("getName").invoke(bw)); } catch (Throwable ignored) {}
            boolean water = st.getMaterial() == Material.WATER || st.getMaterial() == Material.ICE && biome.toLowerCase(Locale.ROOT).contains("ocean");
            return new Column(bestY, water, String.valueOf(st.getBlock().getRegistryName()), biome);
        } catch (Throwable e) { return null; }
    }
}
