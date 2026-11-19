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
        public BlockPos origin, door; public int facing; public String kind; public boolean built, path; public long builtDay = -1;
        NBTTagCompound write() {
            NBTTagCompound t = new NBTTagCompound();
            t.setLong("o", origin.toLong()); t.setLong("d", door.toLong()); t.setInteger("f", facing); t.setString("k", kind);
            t.setBoolean("b", built); t.setBoolean("p", path); t.setLong("bd", builtDay);
            return t;
        }
        static Plot read(NBTTagCompound t) {
            Plot p = new Plot();
            p.origin = BlockPos.fromLong(t.getLong("o")); p.door = BlockPos.fromLong(t.getLong("d")); p.facing = t.getInteger("f");
            p.kind = t.getString("k"); p.built = t.getBoolean("b"); p.path = t.getBoolean("p"); p.builtDay = t.getLong("bd");
            return p;
        }
    }

    public boolean active;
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

    /** Founds the town here with these bots, jobs handed out in order (builder, farmer, miner, guard, trader). */
    public void found(World w, BlockPos at, Collection<Bot> bots) {
        active = true; dim = w.provider.getDimension(); center = at; foundedDay = day(w);
        jobs.clear(); plots.clear(); log.clear(); trades = 0; deposits = 0;
        Job[] order = Job.values();
        int i = 0;
        for (Bot b : bots) jobs.put(b.name.toLowerCase(Locale.ROOT), order[i++ % order.length]);
        note(w, "founded at " + at.getX() + " " + at.getY() + " " + at.getZ() + " with " + jobs.size() + " bots");
        grow(w);
        markDirty();
    }

    public void note(World w, String what) {
        log.addLast("day " + (day(w) - foundedDay) + ": " + what);
        while (log.size() > 40) log.removeFirst();
        markDirty();
    }

    /** Lays out the plots the town has grown to by today: one at the start, one more every townDaysPerHouse days. */
    public void grow(World w) {
        int want = (int) Math.min(MAX_PLOTS, 1 + (day(w) - foundedDay) / Math.max(1, BotConfig.townDaysPerHouse));
        while (plots.size() < want) {
            Plot p = plotAt(w, plots.size());
            plots.add(p);
            note(w, "planned a " + p.kind + " (plot " + plots.size() + ")");
        }
    }

    static final int MAX_PLOTS = 12;

    /** Plot i: east side for even, west for odd, rows 10 blocks apart up the street; the first is a hut, then houses. */
    Plot plotAt(World w, int i) {
        Plot p = new Plot();
        p.kind = i == 0 ? "hut" : "house";
        int half = p.kind.equals("hut") ? 2 : 3;
        int rowZ = center.getZ() - 6 - (i / 2) * 10;
        boolean east = i % 2 == 0;
        int doorX = east ? center.getX() + 3 : center.getX() - 3;
        int y = w.getTopSolidOrLiquidBlock(new BlockPos(doorX, 0, rowZ)).getY();
        p.door = new BlockPos(doorX, y, rowZ);
        if (east) { p.facing = 3; p.origin = new BlockPos(doorX, y, rowZ - half); }  // looking east: right is south
        else { p.facing = 1; p.origin = new BlockPos(doorX, y, rowZ + half); }       // looking west: right is north
        return p;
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
        active = n.getBoolean("active"); dim = n.getInteger("dim"); center = BlockPos.fromLong(n.getLong("center"));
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
        n.setBoolean("active", active); n.setInteger("dim", dim); n.setLong("center", center.toLong());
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
