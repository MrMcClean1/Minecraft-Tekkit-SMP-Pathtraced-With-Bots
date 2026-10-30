package com.mrmcclean.tekkitbots;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;

import java.util.*;

/**
 * Keeps BuildCraft's machines working when nobody is near them (on by default, single player and servers): pumps,
 * quarries, mining wells and the like keep their chunks loaded, in any dimension, so a Nether lava pump feeding an
 * Ender Tank keeps pumping while you're in the Overworld. BuildCraft's own chunk loading only covers the quarry, and the
 * pack ships with it off. Machines are found when their chunk is loaded once (placed, or visited), remembered with
 * the world, and dropped when the block is gone. Config: machines in tekkitbots.cfg.
 */
public final class MachineLoader {
    public static final MachineLoader INSTANCE = new MachineLoader();
    private MachineLoader() {}

    private final Map<Integer, List<ForgeChunkManager.Ticket>> tickets = new HashMap<>();
    private Set<ResourceLocation> ids;
    private int ticks;
    private int loadedChunks;

    /** Saved with the world: dimension and position of each machine kept loaded. */
    public static final class Saved extends WorldSavedData {
        public final Map<Long, Integer> machines = new LinkedHashMap<>(); // pos.toLong() -> dimension (positions are per dimension: key mixes both)
        final Map<Long, BlockPos> pos = new HashMap<>();
        final Map<Long, Integer> radius = new HashMap<>();
        public Saved() { super("tekkitbots_machines"); }
        public Saved(String n) { super(n); }
        static long key(int dim, BlockPos p) { return p.toLong() * 31 + dim; }
        void put(int dim, BlockPos p) { long k = key(dim, p); if (!machines.containsKey(k)) { machines.put(k, dim); pos.put(k, p.toImmutable()); markDirty(); } }
        void remove(long k) { if (machines.remove(k) != null) { pos.remove(k); markDirty(); } }
        @Override public void readFromNBT(NBTTagCompound nbt) {
            machines.clear(); pos.clear();
            NBTTagList l = nbt.getTagList("m", 10);
            for (int i = 0; i < l.tagCount(); i++) { NBTTagCompound t = l.getCompoundTagAt(i); BlockPos p = BlockPos.fromLong(t.getLong("p")); int d = t.getInteger("d"); long k = key(d, p); machines.put(k, d); pos.put(k, p); }
        }
        @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
            NBTTagList l = new NBTTagList();
            for (Map.Entry<Long, Integer> e : machines.entrySet()) { NBTTagCompound t = new NBTTagCompound(); t.setLong("p", pos.get(e.getKey()).toLong()); t.setInteger("d", e.getValue()); l.appendTag(t); }
            nbt.setTag("m", l);
            return nbt;
        }
    }

    private Saved saved(WorldServer overworld) {
        Saved s = (Saved) overworld.getMapStorage().getOrLoadData(Saved.class, "tekkitbots_machines");
        if (s == null) { s = new Saved(); overworld.getMapStorage().setData("tekkitbots_machines", s); }
        return s;
    }

    // ---- which tile entities count, and how far around each is kept loaded ----
    private static final class Rule { final java.util.regex.Pattern p; final int radius; final boolean exclude; Rule(String glob, int r, boolean ex) { p = java.util.regex.Pattern.compile(glob.replace(".", "\\.").replace("*", ".*")); radius = r; exclude = ex; } }
    private List<Rule> rules;
    private final Map<ResourceLocation, Integer> radiusCache = new HashMap<>();

    private List<Rule> rules() {
        if (rules != null) return rules;
        List<String> lines = new ArrayList<>(Arrays.asList(BotConfig.loadedMachines)); // the player's own entries first
        if (BotConfig.loadBuildCraft) lines.addAll(Arrays.asList("buildcraftfactory:pump=1", "buildcraftbuilders:quarry=2", "buildcraftfactory:mining_well=0", "buildcraftfactory:flood_gate=0", "buildcraftfactory:distiller=0", "buildcraftfactory:heat_exchange=0", "buildcraftbuilders:filler=1", "buildcraftbuilders:builder=1"));
        if (BotConfig.loadIC2) lines.addAll(Arrays.asList("!ic2:cable*", "!ic2:*pipe*", "!ic2:*fence*", "ic2:*miner*=1", "ic2:*pump*=1", "ic2:*=0"));
        if (BotConfig.loadForestry) lines.addAll(Arrays.asList("forestry:*engine*=0", "forestry:electrical=0", "forestry:*farm*=1", "forestry:*apiary*=0", "forestry:*alveary*=0"));
        List<Rule> out = new ArrayList<>();
        for (String l : lines) {
            l = l.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            boolean ex = l.startsWith("!");
            if (ex) l = l.substring(1);
            int r = BotConfig.machineChunkRadius;
            int eq = l.lastIndexOf('=');
            if (eq > 0) { try { r = Math.max(0, Math.min(3, Integer.parseInt(l.substring(eq + 1).trim()))); } catch (NumberFormatException ignored) {} l = l.substring(0, eq).trim(); }
            out.add(new Rule(l.toLowerCase(Locale.ROOT), r, ex));
        }
        rules = out;
        return out;
    }

    /** How many chunks around this machine stay loaded, or -1 if it isn't one. The first rule that matches wins. */
    public int radius(ResourceLocation id) {
        if (id == null) return -1;
        Integer c = radiusCache.get(id);
        if (c != null) return c;
        int r = -1;
        String n = id.toString().toLowerCase(Locale.ROOT);
        for (Rule ru : rules()) if (ru.p.matcher(n).matches()) { r = ru.exclude ? -1 : ru.radius; break; }
        radiusCache.put(id, r);
        return r;
    }

    /** Every 5 seconds: note machines in loaded chunks, check the remembered ones, and keep their chunks loaded. */
    public void tick(net.minecraft.server.MinecraftServer server) {
        if (++ticks % 100 != 1) return;
        if (!BotConfig.keepMachinesLoaded) { releaseAll(); return; }
        WorldServer over = server.getWorld(0);
        if (over == null) return;
        Saved s = saved(over);
        // 1. new machines in whatever is loaded now
        for (WorldServer w : server.worlds) {
            int dim = w.provider.getDimension();
            for (TileEntity te : new ArrayList<>(w.loadedTileEntityList)) {
                ResourceLocation id = TileEntity.getKey(te.getClass());
                if (radius(id) >= 0 && s.machines.size() < BotConfig.maxLoadedMachines) s.put(dim, te.getPos());
            }
        }
        // 2. which chunks each dimension needs, dropping machines that aren't there any more. Every machine's own
        // chunk first, then the squares around them, until the chunk budget runs out (and shared chunks count once).
        Map<Integer, Set<ChunkPos>> want = new HashMap<>();
        List<Object[]> around = new ArrayList<>();
        int budget = BotConfig.maxLoadedChunks;
        for (Long k : new ArrayList<>(s.machines.keySet())) {
            int dim = s.machines.get(k);
            BlockPos p = s.pos.get(k);
            WorldServer w = DimensionManager.getWorld(dim);
            if (w == null) { if (!DimensionManager.isDimensionRegistered(dim)) { s.remove(k); continue; } DimensionManager.initDimension(dim); w = DimensionManager.getWorld(dim); if (w == null) continue; }
            int r;
            if (w.isBlockLoaded(p)) {
                TileEntity te = w.getTileEntity(p);
                r = radius(te == null ? null : TileEntity.getKey(te.getClass()));
                if (r < 0) { s.remove(k); continue; }
                s.radius.put(k, r);
            } else r = s.radius.getOrDefault(k, 0);
            Set<ChunkPos> set = want.computeIfAbsent(dim, d -> new HashSet<>());
            if (budget > 0 && set.add(new ChunkPos(p))) budget--;
            if (r > 0) around.add(new Object[]{set, p, r});
        }
        for (Object[] a : around) {
            @SuppressWarnings("unchecked") Set<ChunkPos> set = (Set<ChunkPos>) a[0];
            BlockPos p = (BlockPos) a[1]; int r = (Integer) a[2], cx = p.getX() >> 4, cz = p.getZ() >> 4;
            for (int x = -r; x <= r && budget > 0; x++) for (int z = -r; z <= r && budget > 0; z++) if (set.add(new ChunkPos(cx + x, cz + z))) budget--;
        }
        loadedChunks = BotConfig.maxLoadedChunks - budget;
        // 3. tickets to match
        for (Integer dim : new ArrayList<>(tickets.keySet())) if (!want.containsKey(dim)) release(dim);
        for (Map.Entry<Integer, Set<ChunkPos>> e : want.entrySet()) apply(DimensionManager.getWorld(e.getKey()), e.getValue());
    }

    private void apply(World w, Set<ChunkPos> want) {
        if (w == null) return;
        int dim = w.provider.getDimension();
        List<ForgeChunkManager.Ticket> ts = tickets.computeIfAbsent(dim, d -> new ArrayList<>());
        // what's forced now
        Set<ChunkPos> have = new HashSet<>();
        for (ForgeChunkManager.Ticket t : ts) {
            for (ChunkPos c : new ArrayList<>(t.getChunkList())) { if (!want.contains(c)) ForgeChunkManager.unforceChunk(t, c); else have.add(c); }
        }
        for (ChunkPos c : want) {
            if (have.contains(c)) continue;
            ForgeChunkManager.Ticket room = null;
            for (ForgeChunkManager.Ticket t : ts) if (t.getChunkList().size() < t.getChunkListDepth()) { room = t; break; }
            if (room == null) {
                room = ForgeChunkManager.requestTicket(TekkitBots.INSTANCE, w, ForgeChunkManager.Type.NORMAL);
                if (room == null) { TekkitBots.LOG.warn("Out of chunk-loading tickets for machines (forgeChunkLoading.cfg)"); return; }
                ts.add(room);
            }
            ForgeChunkManager.forceChunk(room, c);
        }
    }

    private void release(int dim) {
        List<ForgeChunkManager.Ticket> ts = tickets.remove(dim);
        if (ts != null) for (ForgeChunkManager.Ticket t : ts) try { ForgeChunkManager.releaseTicket(t); } catch (Throwable ignored) {}
    }

    /** The server stopped: its tickets go with it. */
    public void forget() { tickets.clear(); rules = null; radiusCache.clear(); }

    public void releaseAll() { for (Integer d : new ArrayList<>(tickets.keySet())) release(d); }

    /** How many machines are kept loaded, for /bot machines. */
    public String describe(net.minecraft.server.MinecraftServer server) {
        WorldServer over = server.getWorld(0);
        if (over == null) return "no world";
        Saved s = saved(over);
        StringBuilder b = new StringBuilder(s.machines.size() + " machines kept loaded in " + loadedChunks + " chunks (budget " + BotConfig.maxLoadedChunks + ")" + (BotConfig.keepMachinesLoaded ? "" : " (off in the config)") + ":");
        for (Long k : s.machines.keySet()) { BlockPos p = s.pos.get(k); b.append(" [dim ").append(s.machines.get(k)).append(" ").append(p.getX()).append(" ").append(p.getY()).append(" ").append(p.getZ()).append("]"); }
        return b.toString();
    }
}
