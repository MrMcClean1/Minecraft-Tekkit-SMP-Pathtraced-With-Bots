package com.mrmcclean.tekkitbots;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * How a bot learns from what happens to it, without any training run: plain counts kept in its save.
 *
 *  - Methods: how each way of getting things went (mining a kind of block, a recipe, smelting, hunting a mob):
 *    successes, failures and time taken. The planner prices its options with these, so a bot that keeps failing
 *    to find sand stops trying that and one that's quick at mining iron leans on it.
 *  - Danger: where it died or got badly hurt. Paths keep away from those spots for a while.
 *  - People: what each player keeps asking for. A bot teamed with you starts bringing it unasked.
 *  - Character: dying makes it more careful, winning fights braver, trading a better trader, thanks more helpful.
 *  - Its team: ores and useful blocks one bot sees, its teammates know about too (Memory, shared in Bot.look).
 */
public final class Experience {
    private static final class Stat { int ok, failed; long ticks; }
    private final Map<String, Stat> methods = new HashMap<>();
    private final List<long[]> dangers = new ArrayList<>(); // {dim, pos, weight, worldTime}
    public final Map<UUID, Map<String, Integer>> asked = new HashMap<>(); // player -> item spec -> times asked

    // ------------------------------------------------------------------ methods

    public void result(String method, boolean ok, long ticks) {
        Stat s = methods.computeIfAbsent(method, k -> new Stat());
        if (ok) { s.ok++; s.ticks += ticks; } else s.failed++;
    }

    /**
     * How much dearer (or cheaper) this method has turned out for this bot than the planner's estimate: 1 with no
     * experience; failures push it up, quick successes down. Between 0.5 and 8.
     */
    public double factor(String method, double estimatedTicks) {
        Stat s = methods.get(method);
        if (s == null) return 1;
        double f = 1 + s.failed * 0.75 / (1 + s.ok);
        if (s.ok >= 2 && estimatedTicks > 0) {
            double avg = (double) s.ticks / s.ok;
            f *= Math.max(0.5, Math.min(3, avg / estimatedTicks));
        }
        // a little optimism for ways it has hardly tried, so one bad try doesn't rule a way out for good (a bandit's
        // exploration bonus: fades as the tries add up)
        int n = s.ok + s.failed;
        f *= 1 - 0.25 / Math.sqrt(1 + n);
        return Math.max(0.5, Math.min(8, f));
    }

    public String summary() {
        int ok = 0, failed = 0;
        for (Stat s : methods.values()) { ok += s.ok; failed += s.failed; }
        return methods.size() + " ways of doing things tried (" + ok + " worked, " + failed + " didn't), " + dangers.size() + " dangerous spots remembered";
    }

    // ------------------------------------------------------------------ danger

    public void danger(int dim, BlockPos p, int weight, long time) {
        for (long[] d : dangers) if (d[0] == dim && BlockPos.fromLong(d[1]).distanceSq(p) < 16) { d[2] = Math.min(200, d[2] + weight); d[3] = time; return; }
        dangers.add(new long[]{dim, p.toLong(), weight, time});
        if (dangers.size() > 64) dangers.remove(0);
    }

    /** Extra path cost near places that hurt it (fading over about three in-game days). */
    public double dangerCost(int dim, BlockPos p, long now) {
        double c = 0;
        for (long[] d : dangers) {
            if (d[0] != dim) continue;
            double age = Math.max(0, now - d[3]) / 72000.0;
            if (age > 1) continue;
            double dist2 = BlockPos.fromLong(d[1]).distanceSq(p);
            if (dist2 < 25) c += d[2] * (1 - age) * (1 - dist2 / 25.0);
        }
        return c;
    }

    public boolean hasDangers() { return !dangers.isEmpty(); }

    // ------------------------------------------------------------------ people

    public void wasAsked(UUID player, String itemSpec) {
        asked.computeIfAbsent(player, k -> new HashMap<>()).merge(itemSpec, 1, Integer::sum);
    }

    /** What this player asks for most (asked at least 3 times), or null. */
    public String favourite(UUID player) {
        Map<String, Integer> m = asked.get(player);
        if (m == null) return null;
        String best = null;
        int n = 2;
        for (Map.Entry<String, Integer> e : m.entrySet()) if (e.getValue() > n) { n = e.getValue(); best = e.getKey(); }
        return best;
    }

    // ------------------------------------------------------------------ character

    public static void nudge(Personality p, String what, float by) {
        switch (what) {
            case "bravery": p.bravery = clamp(p.bravery + by); break;
            case "helping": p.helping = clamp(p.helping + by); break;
            case "trading": p.trading = clamp(p.trading + by); break;
            case "greed": p.greed = clamp(p.greed + by); break;
            case "exploring": p.exploring = clamp(p.exploring + by); break;
            case "chatty": p.chatty = clamp(p.chatty + by); break;
            default: break;
        }
    }

    private static float clamp(float v) { return Math.max(0.05f, Math.min(1f, v)); }

    // ------------------------------------------------------------------ saving

    public NBTTagCompound write() {
        NBTTagCompound t = new NBTTagCompound();
        NBTTagCompound m = new NBTTagCompound();
        for (Map.Entry<String, Stat> e : methods.entrySet()) m.setIntArray(e.getKey(), new int[]{e.getValue().ok, e.getValue().failed, (int) Math.min(Integer.MAX_VALUE, e.getValue().ticks)});
        t.setTag("methods", m);
        NBTTagList d = new NBTTagList();
        for (long[] x : dangers) {
            NBTTagCompound c = new NBTTagCompound();
            c.setInteger("dim", (int) x[0]); c.setLong("pos", x[1]); c.setInteger("w", (int) x[2]); c.setLong("t", x[3]);
            d.appendTag(c);
        }
        t.setTag("dangers", d);
        NBTTagCompound a = new NBTTagCompound();
        for (Map.Entry<UUID, Map<String, Integer>> e : asked.entrySet()) {
            NBTTagCompound c = new NBTTagCompound();
            for (Map.Entry<String, Integer> x : e.getValue().entrySet()) c.setInteger(x.getKey(), x.getValue());
            a.setTag(e.getKey().toString(), c);
        }
        t.setTag("asked", a);
        return t;
    }

    public void read(NBTTagCompound t) {
        NBTTagCompound m = t.getCompoundTag("methods");
        for (String k : m.getKeySet()) {
            int[] v = m.getIntArray(k);
            if (v.length < 3) continue;
            Stat s = new Stat(); s.ok = v[0]; s.failed = v[1]; s.ticks = v[2];
            methods.put(k, s);
        }
        NBTTagList d = t.getTagList("dangers", 10);
        for (int i = 0; i < d.tagCount(); i++) {
            NBTTagCompound c = d.getCompoundTagAt(i);
            dangers.add(new long[]{c.getInteger("dim"), c.getLong("pos"), c.getInteger("w"), c.getLong("t")});
        }
        NBTTagCompound a = t.getCompoundTag("asked");
        for (String k : a.getKeySet()) {
            Map<String, Integer> mm = new HashMap<>();
            NBTTagCompound c = a.getCompoundTag(k);
            for (String x : c.getKeySet()) mm.put(x, c.getInteger(x));
            try { asked.put(UUID.fromString(k), mm); } catch (Exception ignored) {}
        }
    }
}
