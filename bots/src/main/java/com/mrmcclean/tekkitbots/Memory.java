package com.mrmcclean.tekkitbots;

import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.*;

/**
 * What a bot knows about the world: blocks it has seen that it might want (by block state), its places (home,
 * bed, its chests and machines), the chunks it has been to, and roughly how deep each ore turned up. Positions
 * are checked again before use; the world changes.
 */
public final class Memory {
    private static final int PER_KIND = 96, KINDS = 512;

    /** state id (Block.getStateId) -> positions, newest last; per dimension. */
    private final Map<Integer, Map<Integer, LinkedHashSet<Long>>> seen = new HashMap<>();
    public final Map<String, Long> places = new HashMap<>();      // "home", "bed", "table", "furnace", "chest:N"... -> pos (dim in key suffix)
    public final Set<Long> visitedChunks = new HashSet<>();
    public final Map<Integer, int[]> depthOf = new HashMap<>();   // block id -> {sum of y, count}
    public final Map<String, Integer> learned = new HashMap<>();  // "machine|input" -> output item id (machines it tried)

    public void saw(int dim, IBlockState s, BlockPos p) {
        int id = net.minecraft.block.Block.getStateId(s);
        Map<Integer, LinkedHashSet<Long>> d = seen.computeIfAbsent(dim, k -> new HashMap<>());
        LinkedHashSet<Long> set = d.get(id);
        if (set == null) {
            if (d.size() >= KINDS) return;
            set = new LinkedHashSet<>();
            d.put(id, set);
        }
        long k = p.toLong();
        if (set.remove(k)) { set.add(k); return; }
        set.add(k);
        if (set.size() > PER_KIND) { Iterator<Long> it = set.iterator(); it.next(); it.remove(); }
        int bid = net.minecraft.block.Block.getIdFromBlock(s.getBlock());
        int[] dep = depthOf.computeIfAbsent(bid, k2 -> new int[2]);
        if (dep[1] < 10000) { dep[0] += p.getY(); dep[1]++; }
    }

    public void forget(int dim, IBlockState s, BlockPos p) {
        Map<Integer, LinkedHashSet<Long>> d = seen.get(dim);
        if (d == null) return;
        LinkedHashSet<Long> set = d.get(net.minecraft.block.Block.getStateId(s));
        if (set != null) set.remove(p.toLong());
    }

    public void forgetAt(int dim, BlockPos p) {
        Map<Integer, LinkedHashSet<Long>> d = seen.get(dim);
        if (d == null) return;
        long k = p.toLong();
        for (LinkedHashSet<Long> set : d.values()) set.remove(k);
    }

    /** The nearest remembered block whose state matches, or null. */
    public BlockPos nearest(int dim, java.util.function.Predicate<IBlockState> what, BlockPos from, double maxDist) {
        Map<Integer, LinkedHashSet<Long>> d = seen.get(dim);
        if (d == null) return null;
        BlockPos best = null;
        double bd = maxDist * maxDist;
        for (Map.Entry<Integer, LinkedHashSet<Long>> e : d.entrySet()) {
            IBlockState s = net.minecraft.block.Block.getStateById(e.getKey());
            if (!what.test(s)) continue;
            for (long k : e.getValue()) {
                BlockPos p = BlockPos.fromLong(k);
                double dd = p.distanceSq(from);
                if (dd < bd) { bd = dd; best = p; }
            }
        }
        return best;
    }

    public int averageDepth(int blockId, int fallback) {
        int[] d = depthOf.get(blockId);
        return d == null || d[1] < 3 ? fallback : d[0] / d[1];
    }

    public void place(String name, int dim, BlockPos p) { places.put(name + "@" + dim, p.toLong()); }
    public BlockPos place(String name, int dim) { Long l = places.get(name + "@" + dim); return l == null ? null : BlockPos.fromLong(l); }
    public void unplace(String name, int dim) { places.remove(name + "@" + dim); }

    public boolean visited(ChunkPos c) { return visitedChunks.contains(ChunkPos.asLong(c.x, c.z)); }
    public void visit(ChunkPos c) { if (visitedChunks.size() < 20000) visitedChunks.add(ChunkPos.asLong(c.x, c.z)); }

    public NBTTagCompound write() {
        NBTTagCompound t = new NBTTagCompound();
        NBTTagCompound pl = new NBTTagCompound();
        for (Map.Entry<String, Long> e : places.entrySet()) pl.setLong(e.getKey(), e.getValue());
        t.setTag("places", pl);
        NBTTagCompound sn = new NBTTagCompound();
        for (Map.Entry<Integer, Map<Integer, LinkedHashSet<Long>>> d : seen.entrySet()) {
            NBTTagCompound dt = new NBTTagCompound();
            for (Map.Entry<Integer, LinkedHashSet<Long>> e : d.getValue().entrySet()) {
                long[] arr = new long[e.getValue().size()];
                int i = 0;
                for (long l : e.getValue()) arr[i++] = l;
                NBTTagList l = new NBTTagList();
                for (long v : arr) l.appendTag(new NBTTagLong(v));
                dt.setTag(String.valueOf(e.getKey()), l);
            }
            sn.setTag(String.valueOf(d.getKey()), dt);
        }
        t.setTag("seen", sn);
        NBTTagList vc = new NBTTagList();
        for (long l : visitedChunks) vc.appendTag(new NBTTagLong(l));
        t.setTag("visited", vc);
        NBTTagCompound dep = new NBTTagCompound();
        for (Map.Entry<Integer, int[]> e : depthOf.entrySet()) dep.setIntArray(String.valueOf(e.getKey()), e.getValue());
        t.setTag("depth", dep);
        NBTTagCompound le = new NBTTagCompound();
        for (Map.Entry<String, Integer> e : learned.entrySet()) le.setInteger(e.getKey(), e.getValue());
        t.setTag("learned", le);
        return t;
    }

    public void read(NBTTagCompound t) {
        NBTTagCompound pl = t.getCompoundTag("places");
        for (String k : pl.getKeySet()) places.put(k, pl.getLong(k));
        NBTTagCompound sn = t.getCompoundTag("seen");
        for (String dk : sn.getKeySet()) {
            Map<Integer, LinkedHashSet<Long>> d = new HashMap<>();
            NBTTagCompound dt = sn.getCompoundTag(dk);
            for (String k : dt.getKeySet()) {
                NBTTagList l = dt.getTagList(k, 4);
                LinkedHashSet<Long> set = new LinkedHashSet<>();
                for (int i = 0; i < l.tagCount(); i++) set.add(((NBTTagLong) l.get(i)).getLong());
                try { d.put(Integer.parseInt(k), set); } catch (NumberFormatException ignored) {}
            }
            try { seen.put(Integer.parseInt(dk), d); } catch (NumberFormatException ignored) {}
        }
        NBTTagList vc = t.getTagList("visited", 4);
        for (int i = 0; i < vc.tagCount(); i++) visitedChunks.add(((NBTTagLong) vc.get(i)).getLong());
        NBTTagCompound dep = t.getCompoundTag("depth");
        for (String k : dep.getKeySet()) try { depthOf.put(Integer.parseInt(k), dep.getIntArray(k)); } catch (NumberFormatException ignored) {}
        NBTTagCompound le = t.getCompoundTag("learned");
        for (String k : le.getKeySet()) learned.put(k, le.getInteger(k));
    }

    // biomes it has been in (for picking somewhere new to explore)
    private final java.util.Set<String> biomes = new java.util.HashSet<>();
    public boolean seenBiome(String name) { return biomes.contains(name.toLowerCase(java.util.Locale.ROOT)); }
    public void seeBiome(String name) { if (name != null && biomes.size() < 512) biomes.add(name.toLowerCase(java.util.Locale.ROOT)); }
}
