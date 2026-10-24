package com.mrmcclean.tekkitbots.faction;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.UUID;

/**
 * Every block a bot breaks or places, with what was there before, so an admin can undo a bot's work
 * (/bot rollback name minutes). The newest entries are kept (rollbackEntries), saved with the world.
 */
public final class Rollback extends WorldSavedData {
    public static final String NAME = "tekkitbots_rollback";

    private static final class Entry { long time; int dim; long pos; int before; UUID who; }
    private final ArrayDeque<Entry> log = new ArrayDeque<>();

    public Rollback(String name) { super(name); }

    public static Rollback get() {
        World w = BotManager.INSTANCE.server().getWorld(0);
        Rollback r = (Rollback) w.getMapStorage().getOrLoadData(Rollback.class, NAME);
        if (r == null) { r = new Rollback(NAME); w.getMapStorage().setData(NAME, r); }
        return r;
    }

    /** Called just before a bot changes this block. */
    public void record(Bot b, World w, BlockPos p) {
        Entry e = new Entry();
        e.time = w.getTotalWorldTime();
        e.dim = w.provider.getDimension();
        e.pos = p.toLong();
        e.before = Block.getStateId(w.getBlockState(p));
        e.who = b.uuid;
        log.addLast(e);
        while (log.size() > BotConfig.rollbackEntries) log.removeFirst();
        markDirty();
    }

    /** Puts back what this bot changed in the last 'ticks' ticks (newest first). How many blocks it restored. */
    public int undo(UUID who, long ticks) {
        long now = BotManager.INSTANCE.server().getWorld(0).getTotalWorldTime();
        int n = 0;
        Iterator<Entry> it = log.descendingIterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (now - e.time > ticks) break;
            if (!e.who.equals(who)) continue;
            WorldServer w = BotManager.INSTANCE.server().getWorld(e.dim);
            if (w == null) continue;
            BlockPos p = BlockPos.fromLong(e.pos);
            IBlockState before = Block.getStateById(e.before);
            w.setBlockState(p, before, 3);
            BlockOwners.get().clear(e.dim, p);
            it.remove();
            n++;
        }
        markDirty();
        return n;
    }

    public int size() { return log.size(); }

    @Override public void readFromNBT(NBTTagCompound nbt) {
        log.clear();
        int[] d = nbt.getIntArray("log");
        String[] who = nbt.getString("who").split(",");
        for (int i = 0; i + 6 < d.length; i += 7) {
            Entry e = new Entry();
            e.time = (long) d[i] << 32 | (d[i + 1] & 0xFFFFFFFFL);
            e.dim = d[i + 2];
            e.pos = (long) d[i + 3] << 32 | (d[i + 4] & 0xFFFFFFFFL);
            e.before = d[i + 5];
            int wi = d[i + 6];
            try { e.who = UUID.fromString(who[wi]); } catch (Exception ex) { continue; }
            log.add(e);
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        java.util.List<String> people = new java.util.ArrayList<>();
        int[] d = new int[log.size() * 7];
        int i = 0;
        for (Entry e : log) {
            int wi = people.indexOf(e.who.toString());
            if (wi < 0) { wi = people.size(); people.add(e.who.toString()); }
            d[i++] = (int) (e.time >>> 32); d[i++] = (int) e.time; d[i++] = e.dim;
            d[i++] = (int) (e.pos >>> 32); d[i++] = (int) e.pos; d[i++] = e.before; d[i++] = wi;
        }
        nbt.setIntArray("log", d);
        nbt.setString("who", String.join(",", people));
        return nbt;
    }
}
