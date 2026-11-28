package com.mrmcclean.tekkitbots.town;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;

import java.util.*;

/**
 * A bot town (optional, BotConfig.towns): bots with jobs grow a village around a centre over in-game days. One street
 * runs north from the centre with plots either side, doors onto the street; the field is south of the centre and the
 * market chest sits on the centre itself. A new plot is laid out every townDaysPerHouse days. Saved with the world.
 */
public final class Town extends WorldSavedData {
    public static final String NAME = "tekkitbots_town";

    public enum Job { BUILDER, FARMER, MINER, GUARD, TRADER;
        public String word() { return name().toLowerCase(Locale.ROOT); }
        public static Job of(String w) { for (Job j : values()) if (j.word().startsWith(w.toLowerCase(Locale.ROOT))) return j; return null; }
    }

    public static final class Plot {
        public BlockPos origin, door; public int facing, slot; public String kind; public boolean built, path; public long builtDay = -1;
        NBTTagCompound write() {
            NBTTagCompound t = new NBTTagCompound();
            t.setLong("o", origin.toLong()); t.setLong("d", door.toLong()); t.setInteger("f", facing); t.setString("k", kind);
            t.setBoolean("b", built); t.setBoolean("p", path); t.setLong("bd", builtDay); t.setInteger("s", slot);
            return t;
        }
        static Plot read(NBTTagCompound t) {
            Plot p = new Plot();
            p.origin = BlockPos.fromLong(t.getLong("o")); p.door = BlockPos.fromLong(t.getLong("d")); p.facing = t.getInteger("f");
            p.kind = t.getString("k"); p.built = t.getBoolean("b"); p.path = t.getBoolean("p"); p.builtDay = t.getLong("bd"); p.slot = t.getInteger("s");
            return p;
        }
    }

    public boolean active;
    /** Called off (/bot town stop): not founded again by itself. */
    public boolean stopped;
    public int dim;
    public BlockPos center = BlockPos.ORIGIN;
    public long foundedDay;
    public final Map<String, Job> jobs = new LinkedHashMap<>(); // bot name (lower case) -> job
    public final List<Plot> plots = new ArrayList<>();
    public final LinkedList<String> log = new LinkedList<>();
    public int trades, deposits;

    public Town(String name) { super(name); }

    public static Town get() {
        World w = BotManager.INSTANCE.server().getWorld(0);
        Town t = (Town) w.getMapStorage().getOrLoadData(Town.class, NAME);
        if (t == null) { t = new Town(NAME); w.getMapStorage().setData(NAME, t); }
        return t;
    }

    /** The town this bot works in, or null (feature off, no town, not a member, another dimension). */
    public static Town of(Bot b) {
        if (!BotConfig.towns || b.entity == null) return null;
        Town t = get();
        if (!t.active || t.dim != b.dim() || !t.jobs.containsKey(b.name.toLowerCase(Locale.ROOT))) return null;
        return t;
    }

    public Job jobOf(Bot b) { return jobs.get(b.name.toLowerCase(Locale.ROOT)); }

    public static long day(World w) { return w.getWorldTime() / 24000L; }

    /** True if the block at p is real solid terrain (never air, liquids, leaves, logs, or plants). */
    public static boolean solidGround(World w, BlockPos p) {
        net.minecraft.block.state.IBlockState s = w.getBlockState(p);
        net.minecraft.block.Block blk = s.getBlock();
        net.minecraft.block.material.Material m = s.getMaterial();
        if (m == net.minecraft.block.material.Material.AIR || m.isLiquid() || m == net.minecraft.block.material.Material.LEAVES || m == net.minecraft.block.material.Material.PLANTS || m == net.minecraft.block.material.Material.VINE) return false;
        if (blk instanceof net.minecraft.block.BlockLog || blk instanceof net.minecraft.block.BlockLeaves || blk instanceof net.minecraft.block.BlockChest) return false;
        return com.mrmcclean.tekkitbots.nav.Terrain.floor(w, p);
    }

    /** Surface spot standing on real terrain under trees (never perched on leaves or floating in air). */
    public static BlockPos groundPos(World w, BlockPos col) {
        BlockPos p = w.getTopSolidOrLiquidBlock(col);
        while (p.getY() > 2) {
            net.minecraft.block.state.IBlockState below = w.getBlockState(p.down());
            if (below.getMaterial().isLiquid()) return p; // keep liquid surface so flat() rejects water/lava
            if (solidGround(w, p.down())) return p;
            p = p.down();
        }
        return p;
    }

    /** Ground spot near hint (scans around hint first so overhangs or tree canopies never lift a town chest into the air). */
    public static BlockPos groundNear(World w, BlockPos hint) {
        for (int dy = 3; dy >= -5; dy--) {
            BlockPos p = hint.up(dy);
            if (p.getY() < 2 || p.getY() > 250) continue;
            if (w.getBlockState(p).getBlock().isReplaceable(w, p) && solidGround(w, p.down())) return p;
        }
        return groundPos(w, hint);
    }

    /** Nearest dry solid-ground spot within maxR blocks of hint, or groundNear(w, hint). */
    public static BlockPos nearestDryGround(World w, BlockPos hint, int maxR) {
        BlockPos p0 = groundNear(w, hint);
        if (w.getBlockState(p0).getBlock().isReplaceable(w, p0) && solidGround(w, p0.down())) return p0;
        for (int r = 1; r <= maxR; r++) {
            BlockPos best = null;
            double bestD = Double.MAX_VALUE;
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                BlockPos p = groundNear(w, hint.add(dx, 0, dz));
                if (!w.getBlockState(p).getBlock().isReplaceable(w, p) || !solidGround(w, p.down())) continue;
                double d = dx * dx + dz * dz + Math.abs(p.getY() - hint.getY()) * 2.0;
                if (d < bestD) { bestD = d; best = p; }
            }
            if (best != null) return best;
        }
        return p0;
    }

    /** Founds the town here with these bots, jobs handed out in order (builder, farmer, miner, guard, trader). */
    public void found(World w, BlockPos at, Collection<Bot> bots) {
        at = nearestDryGround(w, at, 12);
        active = true; stopped = false; dim = w.provider.getDimension(); center = at; foundedDay = day(w);
        jobs.clear(); plots.clear(); log.clear(); trades = 0; deposits = 0;
        Job[] order = Job.values();
        int i = 0;
        for (Bot b : bots) { jobs.put(b.name.toLowerCase(Locale.ROOT), order[i++ % order.length]); if (b.entity != null) b.setHome(at); }
        note(w, "founded at " + at.getX() + " " + at.getY() + " " + at.getZ() + " with " + jobs.size() + " bots");
        grow(w);
        markDirty();
    }

    /**
     * A town founds itself (towns on, the default): no town yet and never called off, three or more bots in the
     * Overworld. Centred where the first of them has its home (or stands), with all of them. True if it did.
     */
    public static boolean autoFound() {
        if (!BotConfig.towns) return false;
        Town t = get();
        if (t.active || t.stopped) return false;
        List<Bot> l = new ArrayList<>();
        for (Bot b : BotManager.INSTANCE.all()) if (b.entity != null && b.dim() == 0 && !b.entity.isDead) l.add(b);
        if (l.size() < 3) return false;
        World w = BotManager.INSTANCE.server().getWorld(0);
        BlockPos at = l.get(0).home() != null ? l.get(0).home() : w.getTopSolidOrLiquidBlock(l.get(0).entity.getPosition());
        t.found(w, at, l);
        t.note(w, "founded by the bots themselves");
        return true;
    }

    public void note(World w, String what) {
        log.addLast("day " + (day(w) - foundedDay) + ": " + what);
        while (log.size() > 40) log.removeFirst();
        markDirty();
    }

    /** Lays out the plots the town has grown to by today: one at the start, one more every townDaysPerHouse days. */
    public void grow(World w) {
        int want = (int) Math.min(MAX_PLOTS, 1 + (day(w) - foundedDay) / Math.max(1, BotConfig.townDaysPerHouse));
        if (plots.size() >= want) return;
        int slot = plots.isEmpty() ? 0 : plots.get(plots.size() - 1).slot + 1;
        while (plots.size() < want && slot < MAX_SLOTS) {
            // the next slot up the street with flat, dry ground under the whole building (else the one after)
            Plot p = plotAt(w, slot++, plots.isEmpty() ? "hut" : "house");
            if (!flat(w, p, 1)) continue;
            plots.add(p);
            note(w, "planned a " + p.kind + " (plot " + plots.size() + ")");
        }
        // hilly terrain fallback: if strict flatness found too few plots, allow up to 3-block elevation steps (still dry)
        if (plots.size() < want) {
            Set<Integer> used = new HashSet<>();
            for (Plot p : plots) used.add(p.slot);
            for (int s = 0; s < MAX_SLOTS && plots.size() < want; s++) {
                if (used.contains(s)) continue;
                Plot p = plotAt(w, s, plots.isEmpty() ? "hut" : "house");
                if (!flat(w, p, 3)) continue;
                plots.add(p);
                used.add(s);
                note(w, "planned a " + p.kind + " (plot " + plots.size() + ")");
            }
        }
    }

    static final int MAX_PLOTS = 12, MAX_SLOTS = 24;

    /** Flat enough to build on: the ground under every block of the plan within maxDiff of the door's, no water or lava. */
    static boolean flat(World w, Plot p, int maxDiff) {
        com.mrmcclean.tekkitbots.plan.Blueprint plan = com.mrmcclean.tekkitbots.plan.Blueprint.of(p.kind, 0);
        for (int[] b : plan.blocks) {
            if (b[1] != 0) continue;
            int[] q = com.mrmcclean.tekkitbots.plan.Blueprint.place(b, p.origin.getX(), p.origin.getY(), p.origin.getZ(), p.facing);
            BlockPos top = groundPos(w, new BlockPos(q[0], 0, q[2]));
            if (Math.abs(top.getY() - p.origin.getY()) > maxDiff || w.getBlockState(top.down()).getMaterial().isLiquid() || w.getBlockState(top).getMaterial().isLiquid()) return false;
        }
        return true;
    }

    /** A dry, solid quarry site outside the town strip (probes 8 directions so oceans or lava east of town do not trap miners). */
    public BlockPos findQuarry(World w) {
        int[][] dirs = {{32, 0}, {-32, 0}, {26, 20}, {-26, 20}, {26, -20}, {-26, -20}, {0, 32}, {40, 0}, {-40, 0}};
        for (int[] d : dirs) {
            BlockPos top = groundPos(w, center.add(d[0], 0, d[1]));
            if (!w.isBlockLoaded(top)) continue;
            if (!w.getBlockState(top).getMaterial().isLiquid() && solidGround(w, top.down())) return top;
        }
        return groundPos(w, center.add(32, 0, 0));
    }

    /** Slot i: east side for even, west for odd, rows 10 blocks apart up the street. */
    Plot plotAt(World w, int i, String kind) {
        Plot p = new Plot();
        p.kind = kind; p.slot = i;
        int half = p.kind.equals("hut") ? 2 : 3;
        int rowZ = center.getZ() - 6 - (i / 2) * 10;
        boolean east = i % 2 == 0;
        int doorX = east ? center.getX() + 3 : center.getX() - 3;
        int y = groundPos(w, new BlockPos(doorX, 0, rowZ)).getY();
        p.door = new BlockPos(doorX, y, rowZ);
        if (east) { p.facing = 3; p.origin = new BlockPos(doorX, y, rowZ - half); }  // looking east: right is south
        else { p.facing = 1; p.origin = new BlockPos(doorX, y, rowZ + half); }       // looking west: right is north
        return p;
    }

    /** A town's own blocks (its buildings, paths, chest and field) inside its area: no bot breaks them (the builder clears only plain ground). */
    public static boolean protects(World w, BlockPos p) {
        if (!BotConfig.towns || BotManager.INSTANCE.server() == null) return false;
        Town t = get();
        if (!t.active || t.dim != w.provider.getDimension()) return false;
        int dx = p.getX() - t.center.getX(), dz = p.getZ() - t.center.getZ();
        if (Math.abs(dx) > 12 || dz > 14 || dz < -10 * (MAX_SLOTS / 2) - 10) return false;
        net.minecraft.block.Block b = w.getBlockState(p).getBlock();
        return b == net.minecraft.init.Blocks.COBBLESTONE || b instanceof net.minecraft.block.BlockPlanks || b instanceof net.minecraft.block.BlockLog
                || b instanceof net.minecraft.block.BlockChest || b == net.minecraft.init.Blocks.FARMLAND || b instanceof net.minecraft.block.BlockDoor || b == net.minecraft.init.Blocks.TORCH;
    }

    public BlockPos chest() { return center; }
    public BlockPos field() { return center.add(0, 0, 9); }

    public Plot nextToBuild() { for (Plot p : plots) if (!p.built) return p; return null; }
    public Plot nextPath() { for (Plot p : plots) if (p.built && !p.path) return p; return null; }
    public Plot shelter(BlockPos near) {
        Plot best = null;
        for (Plot p : plots) if (p.built && (best == null || p.door.distanceSq(near) < best.door.distanceSq(near))) best = p;
        return best;
    }

    public String summary(World w) {
        int built = 0, paths = 0;
        for (Plot p : plots) { if (p.built) built++; if (p.path) paths++; }
        StringBuilder s = new StringBuilder();
        s.append(active ? "Town at " + center.getX() + " " + center.getY() + " " + center.getZ() + ", day " + (day(w) - foundedDay) : "No town");
        if (!active) return s.toString();
        s.append(": ").append(built).append(" of ").append(plots.size()).append(" buildings up, ").append(paths).append(" paths, ")
                .append(trades).append(" trades, ").append(deposits).append(" loads to market. Jobs:");
        for (Map.Entry<String, Job> e : jobs.entrySet()) s.append(' ').append(e.getKey()).append('=').append(e.getValue().word());
        return s.toString();
    }

    @Override public void readFromNBT(NBTTagCompound n) {
        active = n.getBoolean("active"); stopped = n.getBoolean("stopped"); dim = n.getInteger("dim"); center = BlockPos.fromLong(n.getLong("center"));
        foundedDay = n.getLong("founded"); trades = n.getInteger("trades"); deposits = n.getInteger("deposits");
        jobs.clear();
        NBTTagCompound j = n.getCompoundTag("jobs");
        for (String k : j.getKeySet()) { Job x = Job.of(j.getString(k)); if (x != null) jobs.put(k, x); }
        plots.clear();
        NBTTagList pl = n.getTagList("plots", 10);
        for (int i = 0; i < pl.tagCount(); i++) plots.add(Plot.read(pl.getCompoundTagAt(i)));
        log.clear();
        NBTTagList lg = n.getTagList("log", 8);
        for (int i = 0; i < lg.tagCount(); i++) log.add(lg.getStringTagAt(i));
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound n) {
        n.setBoolean("active", active); n.setBoolean("stopped", stopped); n.setInteger("dim", dim); n.setLong("center", center.toLong());
        n.setLong("founded", foundedDay); n.setInteger("trades", trades); n.setInteger("deposits", deposits);
        NBTTagCompound j = new NBTTagCompound();
        for (Map.Entry<String, Job> e : jobs.entrySet()) j.setString(e.getKey(), e.getValue().word());
        n.setTag("jobs", j);
        NBTTagList pl = new NBTTagList();
        for (Plot p : plots) pl.appendTag(p.write());
        n.setTag("plots", pl);
        NBTTagList lg = new NBTTagList();
        for (String s : log) lg.appendTag(new NBTTagString(s));
        n.setTag("log", lg);
        return n;
    }
}
