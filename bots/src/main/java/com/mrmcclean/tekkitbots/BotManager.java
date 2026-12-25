package com.mrmcclean.tekkitbots;

import com.mrmcclean.tekkitbots.net.BotNetHandler;
import com.mrmcclean.tekkitbots.net.BotNetworkManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.PlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.fml.common.FMLCommonHandler;

import java.util.*;

/**
 * Bots join the server as players: a real EntityPlayerMP with a connection that goes nowhere (net/). Everything in
 * the game treats them as players (mods' permissions, teams, machines, containers), and they're saved like players
 * (playerdata/). This keeps the roster (which bots exist and what they remember), logs them in and out, ticks them
 * (a real player is ticked by its connection), respawns them, and keeps a few chunks loaded around each one.
 */
public final class BotManager {
    public static final BotManager INSTANCE = new BotManager();
    private BotManager() {}

    private final Map<UUID, Bot> bots = new LinkedHashMap<>();
    private final Map<UUID, ForgeChunkManager.Ticket> tickets = new HashMap<>();
    private final Map<UUID, ChunkPos> ticketCentre = new HashMap<>();
    private MinecraftServer server;
    private int rr; // round-robin start, so a slow tick doesn't always starve the same bot
    public long ticks;
    /** Time spent in bots per server tick (nanoseconds, a running average) and the worst seen, for the test. */
    public double avgTickNanos;
    private long excludedNanos;
    /** Time each kind of task has taken (for the test report and /bot status). */
    public final Map<String, Long> timeSpent = new HashMap<>();
    public String busiest(int n) {
        List<Map.Entry<String, Long>> l = new ArrayList<>(timeSpent.entrySet());
        l.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, l.size()); i++) sb.append(i == 0 ? "" : ", ").append(l.get(i).getKey()).append(' ').append(l.get(i).getValue() / 1_000_000).append(" ms");
        return sb.toString();
    }
    public long worstTickNanos;

    public MinecraftServer server() { return server; }
    public Collection<Bot> all() { return Collections.unmodifiableCollection(bots.values()); }
    public Bot get(UUID id) { return bots.get(id); }

    public Bot byName(String name) {
        for (Bot b : bots.values()) if (b.name.equalsIgnoreCase(name)) return b;
        return null;
    }

    /** True for a bot's player entity (whichever instance it is now). */
    public boolean isBot(EntityPlayer p) { return p instanceof EntityPlayerMP && ((EntityPlayerMP) p).connection instanceof BotNetHandler; }
    public boolean isBot(UUID id) { return bots.containsKey(id); }
    public Bot botOf(EntityPlayer p) { return p == null ? null : bots.get(p.getUniqueID()); }

    // ------------------------------------------------------------------ start / stop

    public void serverStarted(MinecraftServer s) {
        server = s;
        bots.clear();
        tickets.clear();
        ticketCentre.clear();
        ticks = 0;
        if (!BotConfig.enabled) return;
        Roster r = roster();
        for (NBTTagCompound t : r.saved) {
            try {
                Bot b = Bot.read(t);
                login(b, null);
            } catch (Throwable e) {
                TekkitBots.LOG.error("A bot could not join", e);
            }
        }
        // the path tracer's test world is a creative gallery, not somewhere to live
        int want = s.getFolderName().startsWith("TekkitPTTest") ? 0 : Math.min(BotConfig.autoSpawn, BotConfig.maxBots);
        while (bots.size() < want) {
            if (spawn(null, null) == null) break;
        }
    }

    /**
     * /bot on|off: the whole bot system on or off without a restart, saved. Off: every bot leaves (kept in the save,
     * so on brings the same bots back, as at start-up). Towns, the guide and the rest go with them.
     */
    public void setEnabled(boolean on) {
        BotConfig.enabled = on;
        if (BotConfig.cfg != null) { BotConfig.cfg.get("general", "enabled", on).set(on); BotConfig.cfg.save(); }
        if (server == null) return;
        if (!on) { for (Bot b : new ArrayList<>(bots.values())) remove(b, false); return; }
        if (!bots.isEmpty()) return;
        MinecraftServer s = server;
        serverStarted(s);
    }

    public void serverStopping() {
        saveRoster();
        bots.clear();
        tickets.clear();
        ticketCentre.clear();
        server = null;
    }

    /** Releases chunk tickets bound to an unloading dimension so world references cannot leak across dim switches. */
    public void onDimensionUnload(World unloaded) {
        if (unloaded == null) return;
        Iterator<Map.Entry<UUID, ForgeChunkManager.Ticket>> it = tickets.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ForgeChunkManager.Ticket> en = it.next();
            ForgeChunkManager.Ticket t = en.getValue();
            if (t != null && t.world == unloaded) {
                try { ForgeChunkManager.releaseTicket(t); } catch (Throwable ignored) {}
                ticketCentre.remove(en.getKey());
                it.remove();
            }
        }
    }

    // ------------------------------------------------------------------ spawning

    /** A new bot near pos (the world's spawn if null). Its name is the next free one if none is given. */
    public Bot spawn(String name, BlockPos near) {
        if (server == null || bots.size() >= BotConfig.maxBots) return null;
        if (name == null) name = nextName();
        if (name == null || byName(name) != null) return null;
        if (server.getPlayerList().getPlayerByUsername(name) != null) return null; // a real player has that name
        Bot b = new Bot(name, EntityPlayer.getOfflineUUID(name));
        b.personality = Personality.random(new Random(name.hashCode() * 31L + System.nanoTime()));
        login(b, near);
        return b;
    }

    private String nextName() {
        for (String n : BotConfig.names) if (byName(n) == null && server.getPlayerList().getPlayerByUsername(n) == null) return n;
        for (int i = 1; i < 1000; i++) if (byName("Bot" + i) == null) return "Bot" + i;
        return null;
    }

    private void login(Bot b, BlockPos near) {
        GameProfile profile = new GameProfile(b.uuid, b.name);
        WorldServer w = server.getWorld(0);
        EntityPlayerMP p = new EntityPlayerMP(server, w, profile, new PlayerInteractionManager(w));
        if (near != null) p.setLocationAndAngles(near.getX() + 0.5, near.getY(), near.getZ() + 0.5, 0, 0);
        BotNetworkManager nm = new BotNetworkManager();
        nm.setConnectionState(EnumConnectionState.PLAY);
        BotNetHandler nh = new BotNetHandler(server, nm, p);
        bots.put(b.uuid, b);
        server.getPlayerList().initializeConnectionToPlayer(nm, p, nh);
        EntityPlayerMP now = entity(b);
        if (now == null) { bots.remove(b.uuid); return; }
        now.setGameType(GameType.SURVIVAL);
        b.attach(now);
        loadChunksFor(b, now);
    }

    /** Takes a bot out of the game (kept in the roster unless forget). */
    public void remove(Bot b, boolean forget) {
        EntityPlayerMP p = entity(b);
        if (p != null) {
            b.save(); // its memory, before the entity goes
            p.connection.onDisconnect(new TextComponentString("Bot removed"));
        }
        releaseTicket(b.uuid);
        bots.remove(b.uuid);
        if (!forget) roster().put(b);
        else roster().forget(b.uuid);
    }

    /** NetHandler.disconnect on a bot (a kick, or the server closing). */
    public void kicked(EntityPlayerMP p, ITextComponent reason) {
        Bot b = bots.get(p.getUniqueID());
        if (server == null || !server.isServerRunning() || b == null) return; // shutting down: the world saves them
        server.addScheduledTask(() -> {
            if (bots.containsKey(b.uuid)) {
                TekkitBots.LOG.info("Bot {} was kicked: {}", b.name, reason.getUnformattedText());
                remove(b, false);
            }
        });
    }

    /** The bot's player entity right now (a respawn makes a new one), or null if it isn't in the game. */
    public EntityPlayerMP entity(Bot b) {
        if (server == null) return null;
        EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(b.uuid);
        return p != null && p.connection instanceof BotNetHandler ? p : null;
    }

    // ------------------------------------------------------------------ ticking

    /** Server tick end: each bot's player tick (what its connection would do), respawns, then their thinking. */
    public void tick() {
        if (server == null || bots.isEmpty()) return;
        long t0 = System.nanoTime();
        excludedNanos = 0;
        try { tickInner(); }
        finally {
            // a trip to another dimension loads (or makes) that world: the game's work, not the bots'
            long dt = Math.max(0, System.nanoTime() - t0 - excludedNanos);
            avgTickNanos = avgTickNanos * 0.99 + dt * 0.01;
            if (ticks > 200) worstTickNanos = Math.max(worstTickNanos, dt);
        }
    }

    /** Where each real player was last tick, so followers can go after them through a portal. */
    private final Map<UUID, double[]> lastSeen = new HashMap<>();

    private void tickInner() {
        ticks++;
        // towns found themselves (towns on, the default): checked every half a minute after the first minute
        if (ticks > 1200 && ticks % 600 == 0 && !com.mrmcclean.tekkitbots.test.BotTest.running())
            try { if (com.mrmcclean.tekkitbots.town.Town.autoFound()) TekkitBots.LOG.info("The bots founded a town by themselves"); } catch (Throwable t) { TekkitBots.LOG.warn("town not founded", t); }
        for (EntityPlayerMP h : humans()) lastSeen.put(h.getUniqueID(), new double[]{h.dimension, h.posX, h.posY, h.posZ});
        List<Bot> list = new ArrayList<>(bots.values());
        for (Bot b : list) {
            EntityPlayerMP p = entity(b);
            if (p == null) continue;
            if (p.isDead || p.getHealth() <= 0) {
                if (++b.deadTicks > 40) respawn(b, p);
                continue;
            }
            b.deadTicks = 0;
            if (b.entity != p) b.attach(p);
            if (BotConfig.idleWhenAlone && !realPlayerIn(p.world)) continue;
            try {
                b.control();   // movement keys for this tick (the brain's current action)
                int d0 = p.dimension;
                long u0 = System.nanoTime();
                p.onUpdateEntity();
                if (p.dimension != d0 || entity(b) != p) excludedNanos += System.nanoTime() - u0;
            } catch (Throwable e) {
                b.error("tick", e);
            }
            moveTicket(b, p);
        }
        // thinking, within the budget; whoever doesn't get a turn this tick goes first next time
        long start = System.nanoTime(), budget = BotConfig.tickBudgetMicros * 1000L;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            Bot b = list.get((rr + i) % n);
            if (System.nanoTime() - start > budget) { rr = (rr + i) % n; return; }
            EntityPlayerMP p = b.entity;
            if (p == null || p.isDead) continue;
            if (BotConfig.idleWhenAlone && !realPlayerIn(p.world)) continue;
            try { b.think(ticks); } catch (Throwable e) { b.error("think", e); }
        }
        rr = (rr + 1) % Math.max(1, n);
    }

    private void respawn(Bot b, EntityPlayerMP p) {
        b.deadTicks = 0;
        BotNetHandler nh = (BotNetHandler) p.connection;
        EntityPlayerMP fresh = server.getPlayerList().recreatePlayerEntity(p, 0, false);
        nh.player = fresh;
        fresh.setGameType(GameType.SURVIVAL);
        fresh.clearInvulnerableDimensionChange();
        b.attach(fresh);
        b.onRespawn();
        releaseTicket(b.uuid);
        loadChunksFor(b, fresh);
    }

    public boolean realPlayerIn(World w) {
        for (EntityPlayer p : w.playerEntities) if (!isBot(p) && !p.isSpectator()) return true;
        return false;
    }

    /** Real players on the server. */
    public List<EntityPlayerMP> humans() {
        List<EntityPlayerMP> out = new ArrayList<>();
        if (server == null) return out;
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) if (!isBot(p)) out.add(p);
        return out;
    }

    // ------------------------------------------------------------------ chunk loading

    /**
     * A real player loads every chunk within the view distance (625 at 12). A bot keeps only (2r+1)^2 loaded with a
     * Forge ticket and is taken out of the player chunk map, so three bots exploring cost 75 chunks, not 1,900.
     */
    private void loadChunksFor(Bot b, EntityPlayerMP p) {
        if (BotConfig.chunkRadius <= 0) return;
        try { p.getServerWorld().getPlayerChunkMap().removePlayer(p); } catch (Throwable ignored) {}
        ticketCentre.remove(b.uuid);
        moveTicket(b, p);
    }

    /**
     * A real player went through a portal: bots following them (and close by when they went) go too, arriving
     * where the player arrived (no portal of their own, so mods' dimensions with their own portals work as well).
     */
    public void playerChangedDimension(EntityPlayerMP p, int from, int to) {
        double[] was = lastSeen.get(p.getUniqueID());
        for (Bot b : new ArrayList<>(bots.values())) {
            EntityPlayerMP e = entity(b);
            if (e == null || !p.getUniqueID().equals(b.leader) || e.dimension != from) continue;
            boolean following = false;
            for (Bot.Order o : b.orders) if (o.kind == Bot.Order.Kind.FOLLOW || o.kind == Bot.Order.Kind.HELP) following = true;
            if (!following && !(b.task instanceof com.mrmcclean.tekkitbots.act.Basic.Follow)) continue;
            if (was != null && (int) was[0] == from && e.getDistanceSq(was[1], was[2], was[3]) > 24 * 24) continue;
            if (!com.mrmcclean.tekkitbots.travel.Dimensions.allowed(to)) {
                b.say("I can't follow you into " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(to) + ", bots aren't allowed there. I'll wait here.");
                continue;
            }
            final double x = p.posX, y = p.posY, z = p.posZ;
            server.getPlayerList().transferPlayerToDimension(e, to, new net.minecraftforge.common.util.ITeleporter() {
                @Override public void placeEntity(World world, net.minecraft.entity.Entity entity, float yaw) {
                    entity.setLocationAndAngles(x + 1, y, z, yaw, 0);
                    entity.motionX = entity.motionY = entity.motionZ = 0;
                }
                @Override public boolean isVanilla() { return false; }
            });
            b.say(com.mrmcclean.tekkitbots.social.Chat.pick(b, "Right behind you.", "Wait for me!", "Coming through."));
        }
    }

    /** After a dimension change or respawn the game puts the bot back into the chunk map. */
    public void dimensionChanged(EntityPlayerMP p) {
        Bot b = bots.get(p.getUniqueID());
        if (b == null) return;
        // a real client clears this when it confirms where it landed; bots have no client, and while it's set a
        // player can't be hurt and portals never cool down
        p.clearInvulnerableDimensionChange();
        b.attach(p);
        releaseTicket(b.uuid);
        loadChunksFor(b, p);
        b.onDimensionChange();
    }

    private void moveTicket(Bot b, EntityPlayerMP p) {
        if (BotConfig.chunkRadius <= 0) return;
        ChunkPos c = new ChunkPos(p.getPosition());
        ChunkPos was = ticketCentre.get(b.uuid);
        ForgeChunkManager.Ticket t = tickets.get(b.uuid);
        if (t != null && c.equals(was) && t.world == p.world) return;
        if (t != null && t.world != p.world) { releaseTicket(b.uuid); t = null; }
        if (t == null) {
            t = ForgeChunkManager.requestPlayerTicket(TekkitBots.INSTANCE, b.name, p.world, ForgeChunkManager.Type.NORMAL);
            if (t == null) return;
            t.getModData().setString("bot", b.uuid.toString());
            tickets.put(b.uuid, t);
        }
        int r = BotConfig.chunkRadius;
        Set<ChunkPos> want = new HashSet<>();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) want.add(new ChunkPos(c.x + dx, c.z + dz));
        for (ChunkPos old : new ArrayList<>(t.getChunkList())) if (!want.contains(old)) ForgeChunkManager.unforceChunk(t, old);
        for (ChunkPos w : want) if (!t.getChunkList().contains(w)) ForgeChunkManager.forceChunk(t, w);
        ticketCentre.put(b.uuid, c);
    }

    private void releaseTicket(UUID id) {
        ForgeChunkManager.Ticket t = tickets.remove(id);
        ticketCentre.remove(id);
        if (t != null) try { ForgeChunkManager.releaseTicket(t); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ the roster (world save)

    public Roster roster() {
        World w = server.getWorld(0);
        Roster r = (Roster) w.getMapStorage().getOrLoadData(Roster.class, Roster.NAME);
        if (r == null) {
            r = new Roster(Roster.NAME);
            w.getMapStorage().setData(Roster.NAME, r);
        }
        return r;
    }

    public void saveRoster() {
        if (server == null) return;
        Roster r = roster();
        for (Bot b : bots.values()) { b.save(); r.put(b); }
    }

    /** Bots in the world save: who they are and what they remember (their inventories are in playerdata/). */
    public static class Roster extends WorldSavedData {
        public static final String NAME = "tekkitbots_roster";
        final List<NBTTagCompound> saved = new ArrayList<>();

        public Roster(String name) { super(name); }

        void put(Bot b) {
            forget(b.uuid);
            saved.add(b.write());
            markDirty();
        }

        void forget(UUID id) {
            saved.removeIf(t -> id.toString().equals(t.getString("uuid")));
            markDirty();
        }

        @Override public void readFromNBT(NBTTagCompound nbt) {
            saved.clear();
            NBTTagList l = nbt.getTagList("bots", 10);
            for (int i = 0; i < l.tagCount(); i++) saved.add(l.getCompoundTagAt(i));
            com.mrmcclean.tekkitbots.social.Talk.readPhrases(nbt.getCompoundTag("phrases"));
        }

        @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
            // the bots in the game now, as they are now; then any that are out of it
            Set<String> live = new HashSet<>();
            NBTTagList l = new NBTTagList();
            for (Bot b : INSTANCE.bots.values()) { l.appendTag(b.write()); live.add(b.uuid.toString()); }
            for (NBTTagCompound t : saved) if (!live.contains(t.getString("uuid"))) l.appendTag(t);
            nbt.setTag("bots", l);
            nbt.setTag("phrases", com.mrmcclean.tekkitbots.social.Talk.writePhrases());
            return nbt;
        }

        @Override public boolean isDirty() { return true; }
    }

    static boolean onServerThread() { return FMLCommonHandler.instance().getMinecraftServerInstance().isCallingFromMinecraftThread(); }
}
