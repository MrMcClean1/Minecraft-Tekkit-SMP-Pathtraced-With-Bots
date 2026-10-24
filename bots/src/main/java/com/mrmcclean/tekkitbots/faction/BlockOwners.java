package com.mrmcclean.tekkitbots.faction;

import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;

import java.util.*;

/**
 * Who put each block there, for blocks placed by players and bots (natural blocks have no owner). Bots never break
 * or take from what someone outside their faction built. One map per dimension, saved with the world. Owners are
 * kept as small numbers into a list of UUIDs.
 */
public final class BlockOwners extends WorldSavedData {
    public static final String NAME = "tekkitbots_owners";

    private final List<UUID> people = new ArrayList<>();
    private final Map<UUID, Integer> index = new HashMap<>();
    /** dim -> (pos -> owner index) */
    private final Map<Integer, Map<Long, Integer>> owners = new HashMap<>();

    public BlockOwners(String name) { super(name); }

    public static BlockOwners get() {
        World w = BotManager.INSTANCE.server().getWorld(0);
        BlockOwners b = (BlockOwners) w.getMapStorage().getOrLoadData(BlockOwners.class, NAME);
        if (b == null) { b = new BlockOwners(NAME); w.getMapStorage().setData(NAME, b); }
        return b;
    }

    public void set(int dim, BlockPos p, UUID owner) {
        Integer i = index.get(owner);
        if (i == null) { i = people.size(); people.add(owner); index.put(owner, i); }
        owners.computeIfAbsent(dim, k -> new HashMap<>()).put(p.toLong(), i);
        markDirty();
    }

    public void clear(int dim, BlockPos p) {
        Map<Long, Integer> m = owners.get(dim);
        if (m != null && m.remove(p.toLong()) != null) markDirty();
    }

    public UUID owner(int dim, BlockPos p) {
        Map<Long, Integer> m = owners.get(dim);
        if (m == null) return null;
        Integer i = m.get(p.toLong());
        return i == null ? null : people.get(i);
    }

    public int count() { int n = 0; for (Map<Long, Integer> m : owners.values()) n += m.size(); return n; }

    @Override public void readFromNBT(NBTTagCompound nbt) {
        people.clear(); index.clear(); owners.clear();
        NBTTagList pl = nbt.getTagList("people", 8);
        for (int i = 0; i < pl.tagCount(); i++) { UUID u = UUID.fromString(pl.getStringTagAt(i)); people.add(u); index.put(u, i); }
        NBTTagCompound d = nbt.getCompoundTag("dims");
        for (String k : d.getKeySet()) {
            NBTTagCompound t = d.getCompoundTag(k);
            long[] pos = longs(t.getIntArray("pos"));
            int[] who = t.getIntArray("who");
            Map<Long, Integer> m = new HashMap<>();
            for (int i = 0; i < Math.min(pos.length, who.length); i++) m.put(pos[i], who[i]);
            owners.put(Integer.parseInt(k), m);
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        NBTTagList pl = new NBTTagList();
        for (UUID u : people) pl.appendTag(new net.minecraft.nbt.NBTTagString(u.toString()));
        nbt.setTag("people", pl);
        NBTTagCompound d = new NBTTagCompound();
        for (Map.Entry<Integer, Map<Long, Integer>> e : owners.entrySet()) {
            NBTTagCompound t = new NBTTagCompound();
            long[] pos = new long[e.getValue().size()];
            int[] who = new int[pos.length];
            int i = 0;
            for (Map.Entry<Long, Integer> x : e.getValue().entrySet()) { pos[i] = x.getKey(); who[i++] = x.getValue(); }
            t.setIntArray("pos", ints(pos));
            t.setIntArray("who", who);
            d.setTag(String.valueOf(e.getKey()), t);
        }
        nbt.setTag("dims", d);
        return nbt;
    }

    private static long[] longs(int[] a) {
        long[] r = new long[a.length / 2];
        for (int i = 0; i < r.length; i++) r[i] = (long) a[2 * i] << 32 | (a[2 * i + 1] & 0xFFFFFFFFL);
        return r;
    }

    private static int[] ints(long[] a) {
        int[] r = new int[a.length * 2];
        for (int i = 0; i < a.length; i++) { r[2 * i] = (int) (a[i] >>> 32); r[2 * i + 1] = (int) a[i]; }
        return r;
    }
}
