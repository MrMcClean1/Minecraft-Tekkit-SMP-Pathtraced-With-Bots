package com.mrmcclean.tekkitbots.nav;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.*;

/**
 * Long trips and remembered paths, on top of the block-level Pathfinder.
 *
 * Region routes (the HPA* idea, as in the hpa module of the bevy_northstar crate; written fresh): the land as 8 by 8
 * cells, each known by its ground height and whether it is water or lava, kept a minute. A* over the cells finds
 * the way round lakes, lava and cliffs, and the block search only plans to a waypoint about 32 blocks along it.
 *
 * Path memory (the idea of keeping what was worked out, as Maple and PerViamInvenire do; written fresh): the last
 * 32 complete paths per world by target. A new trip to the same target that starts on one of them takes the rest
 * of it, if every point is still walkable.
 */
public final class Region {
    private Region() {}

    // measurements for the bot tests
    public static int plans, partial, repairs, hits, coarse, spins, flights; public static long nodes, nanos;
    public static void resetStats() { plans = partial = repairs = hits = coarse = spins = flights = 0; nodes = nanos = 0; }
    public static String stats() { return plans + " plans (" + partial + " partial, " + repairs + " repairs, " + hits + " from memory, " + coarse + " with a region route), " + nodes + " nodes, " + nanos / 1000000 + " ms planning; odd moves: " + spins + " spins, " + flights + " long times in the air"; }

    // ---- remembered paths

    private static final Map<World, LinkedHashMap<Long, Path>> MEMORY = new WeakHashMap<>();

    static void remember(World w, BlockPos target, Path raw) {
        if (raw == null || !raw.complete || raw.size() < 4) return;
        for (Path.Move m : raw.moves) if (m == Path.Move.PILLAR || m == Path.Move.BRIDGE || m == Path.Move.DIG_DOWN) return; // they change the ground
        MEMORY.computeIfAbsent(w, k -> new LinkedHashMap<Long, Path>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Long, Path> e) { return size() > 32; }
        }).put(target.toLong(), raw);
    }

    /** The rest of a remembered path to this target that passes start, or null. */
    static Path recall(World w, BlockPos start, BlockPos target) {
        LinkedHashMap<Long, Path> m = MEMORY.get(w);
        Path p = m == null ? null : m.get(target.toLong());
        if (p == null) return null;
        // the point nearest the start (within 3 blocks, same level give or take one); the walk to it is short and straight
        int from = -1; double bd = 9.5;
        for (int i = 0; i < p.size(); i++) {
            BlockPos q = p.points.get(i);
            double dx = q.getX() - start.getX(), dz = q.getZ() - start.getZ();
            if (Math.abs(q.getY() - start.getY()) <= 1 && dx * dx + dz * dz <= bd) { bd = dx * dx + dz * dz; from = i; }
        }
        if (from < 0 || from >= p.size()) return null;
        Path out = new Path();
        out.complete = true;
        for (int i = from; i < p.size(); i++) {
            BlockPos q = p.points.get(i); Path.Move mv = p.moves.get(i);
            boolean wet = Terrain.water(Terrain.state(w, q));
            if (!Terrain.loaded(w, q) || !Terrain.passable(w, q) || !Terrain.passable(w, q.up())
                    || (mv == Path.Move.WALK || mv == Path.Move.DIAGONAL || mv == Path.Move.UP || mv == Path.Move.DIG) && !wet && !Terrain.floor(w, q.down()) && !Terrain.ladder(w, q)) {
                m.remove(target.toLong());
                return null;
            }
            out.points.add(q); out.moves.add(mv);
        }
        hits++;
        return out;
    }

    // ---- region routes

    static final int CELL = 8;
    private static final Map<World, HashMap<Long, long[]>> LAND = new WeakHashMap<>(); // cell -> {height, kind, time}

    private static long ck(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    /** {ground height, 0 land / 1 water / 2 lava / 3 unknown, time} of a cell, from its middle column. */
    private static long[] land(World w, int cx, int cz) {
        HashMap<Long, long[]> m = LAND.computeIfAbsent(w, k -> new HashMap<>());
        long k = ck(cx, cz), now = System.currentTimeMillis();
        long[] c = m.get(k);
        if (c != null && now - c[2] < 60000) return c;
        BlockPos mid = new BlockPos(cx * CELL + CELL / 2, 64, cz * CELL + CELL / 2);
        if (!Terrain.loaded(w, mid)) return new long[]{-1, 3, now};
        BlockPos top = w.getTopSolidOrLiquidBlock(mid); // skips leaves
        IBlockState s = w.getBlockState(top.down());
        IBlockState at = w.getBlockState(top);
        int kind = Terrain.water(s) || Terrain.water(at) ? 1 : s.getMaterial() == net.minecraft.block.material.Material.LAVA || at.getMaterial() == net.minecraft.block.material.Material.LAVA ? 2 : 0;
        c = new long[]{top.getY(), kind, now};
        if (m.size() > 20000) m.clear();
        m.put(k, c);
        return c;
    }

    /** A waypoint about 32 blocks along a region route from start to target, or null if the target is close or no route was found. */
    static BlockPos waypoint(World w, BlockPos start, BlockPos target) {
        int scx = Math.floorDiv(start.getX(), CELL), scz = Math.floorDiv(start.getZ(), CELL), gcx = Math.floorDiv(target.getX(), CELL), gcz = Math.floorDiv(target.getZ(), CELL);
        if (Math.abs(scx - gcx) + Math.abs(scz - gcz) <= 5) return null;
        int pad = 6, x0 = Math.min(scx, gcx) - pad, x1 = Math.max(scx, gcx) + pad, z0 = Math.min(scz, gcz) - pad, z1 = Math.max(scz, gcz) + pad;
        final double walk = 4.6, swim = 9, jump = 7;
        HashMap<Long, double[]> g = new HashMap<>(); // cell -> {cost, parent x, parent z, closed}
        PriorityQueue<double[]> q = new PriorityQueue<>(Comparator.comparingDouble((double[] a) -> a[0]));
        g.put(ck(scx, scz), new double[]{0, Integer.MIN_VALUE, 0, 0});
        q.add(new double[]{0, scx, scz});
        int n = 0;
        boolean found = false;
        while (!q.isEmpty() && n++ < 4000) {
            double[] c = q.poll();
            int cx = (int) c[1], cz = (int) c[2];
            double[] cg = g.get(ck(cx, cz));
            if (cg[3] > 0) continue;
            cg[3] = 1;
            if (cx == gcx && cz == gcz) { found = true; break; }
            long[] here = land(w, cx, cz);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                int nx = cx + dx, nz = cz + dz;
                if (dx == 0 && dz == 0 || nx < x0 || nx > x1 || nz < z0 || nz > z1) continue;
                long[] there = land(w, nx, nz);
                if (there[1] == 2) continue;
                double step = (dx != 0 && dz != 0 ? 1.414 : 1) * CELL * walk;
                if (there[1] == 1) step *= swim / walk * 1.5;
                if (there[1] != 3 && here[1] != 3) { long dh = Math.abs(there[0] - here[0]); if (dh > 3) step += (dh - 3) * jump * 3; }
                double ng = cg[0] + step;
                double[] o = g.get(ck(nx, nz));
                if (o != null && (o[3] > 0 || o[0] <= ng)) continue;
                g.put(ck(nx, nz), new double[]{ng, cx, cz, 0});
                double hx = nx - gcx, hz = nz - gcz;
                q.add(new double[]{ng + Math.sqrt(hx * hx + hz * hz) * CELL * walk, nx, nz});
            }
        }
        if (!found) return null;
        List<int[]> cells = new ArrayList<>();
        for (int cx = gcx, cz = gcz; ; ) {
            cells.add(0, new int[]{cx, cz});
            double[] c = g.get(ck(cx, cz));
            if (c[1] == Integer.MIN_VALUE) break;
            cx = (int) c[1]; cz = (int) c[2];
        }
        // Keep the waypoint inside the bot's own loaded chunk radius (at chunkRadius=2, unloaded chunks start ~17 blocks
        // away; picking >=32 blocks landed in unloaded BEDROCK and failed every moveTo when no real player was nearby).
        int maxDist = com.mrmcclean.tekkitbots.BotConfig.chunkRadius > 0
                ? Math.max(12, com.mrmcclean.tekkitbots.BotConfig.chunkRadius * 16 - 10) : 32;
        BlockPos best = null;
        for (int i = 0; i < cells.size() - 1; i++) {
            int[] c = cells.get(i);
            int x = c[0] * CELL + CELL / 2, z = c[1] * CELL + CELL / 2;
            double dist = Math.sqrt((double) (x - start.getX()) * (x - start.getX()) + (double) (z - start.getZ()) * (z - start.getZ()));
            if (dist < 10) continue;
            long[] l = land(w, c[0], c[1]);
            if (l[1] == 3) break;
            best = new BlockPos(x, (int) l[0], z);
            if (dist >= maxDist) break;
        }
        if (best != null) { coarse++; return best; }
        return null; // the target's own cell is next: plan to the target itself
    }
}
