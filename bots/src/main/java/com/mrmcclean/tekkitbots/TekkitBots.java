package com.mrmcclean.tekkitbots;

import com.mrmcclean.tekkitbots.cmd.CommandBot;
import com.mrmcclean.tekkitbots.cmd.CommandFaction;
import com.mrmcclean.tekkitbots.cmd.CommandQuests;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.social.Chat;
import com.mrmcclean.tekkitbots.social.LocalModel;
import com.mrmcclean.tekkitbots.test.BotTest;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.*;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.util.List;

/**
 * Tekkit Bots: AI players for Tekkit SMP (2025). Server side only (in single player, the game's own server), so
 * on a dedicated server the players don't need it installed.
 */
@Mod(modid = TekkitBots.MODID, name = "Tekkit Bots", version = "2.1.2", acceptableRemoteVersions = "*")
public class TekkitBots {
    public static final String MODID = "tekkitbots";
    public static final Logger LOG = LogManager.getLogger("TekkitBots");

    @Mod.Instance(MODID)
    public static TekkitBots INSTANCE;

    private File configDir;
    /** Set in single player: closes the game (after a test run from the start-up flag). */
    public static Runnable clientQuit;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        configDir = e.getModConfigurationDirectory();
        BotConfig.load(new File(configDir, "tekkitbots.cfg"));
        com.mrmcclean.tekkitbots.quest.QuestNet.init();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(Protection.EVENTS);
        if (e.getSide().isClient()) ClientOnly.install();
        // bots keep chunks loaded with tickets of their own; old ones from a saved world aren't needed
        ForgeChunkManager.setForcedChunkLoadingCallback(this, (ForgeChunkManager.LoadingCallback) (tickets, world) -> {
            for (ForgeChunkManager.Ticket t : tickets) ForgeChunkManager.releaseTicket(t);
        });
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent e) {
        e.registerServerCommand(new CommandBot());
        e.registerServerCommand(new CommandFaction());
        e.registerServerCommand(new CommandQuests());
        e.registerServerCommand(new com.mrmcclean.tekkitbots.cmd.CommandCraft());
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent e) {
        net.minecraft.server.MinecraftServer s = net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        try { Knowledge.build(s.getWorld(0)); } catch (Throwable t) { LOG.error("Bots couldn't read the recipes", t); }
        QuestBook.load(configDir);
        BotManager.INSTANCE.serverStarted(s);
        LocalModel.start();
        BotTest.armIfAsked(s);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent e) {
        BotManager.INSTANCE.serverStopping();
        MachineLoader.INSTANCE.forget();
    }

    /** 112-03: Release per-dimension cached chunk references on dimension unload to prevent memory leaks. */
    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload e) {
        if (e.getWorld() == null || e.getWorld().isRemote) return;
        try {
            BotManager.INSTANCE.onDimensionUnload(e.getWorld());
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ events

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        BotManager.INSTANCE.tick();
        if (BotManager.INSTANCE.server() != null) MachineLoader.INSTANCE.tick(BotManager.INSTANCE.server());
        QuestBook.tick(BotManager.INSTANCE.ticks);
        BotTest.tick();
    }

    /** Night passes when every real player is asleep, bots or no bots (they can't always get to a bed). */
    @SubscribeEvent
    public void onWorldTick(TickEvent.WorldTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.world.isRemote || !BotConfig.skipNightWithoutBots) return;
        if (!(e.world instanceof WorldServer) || BotManager.INSTANCE.all().isEmpty()) return;
        WorldServer w = (WorldServer) e.world;
        List<EntityPlayer> ps = w.playerEntities;
        boolean anyHuman = false, botAwake = false;
        for (EntityPlayer p : ps) {
            if (p.isSpectator()) continue;
            if (BotManager.INSTANCE.isBot(p)) { if (!p.isPlayerFullyAsleep()) botAwake = true; continue; }
            anyHuman = true;
            if (!p.isPlayerFullyAsleep()) return;
        }
        if (!anyHuman || !botAwake) return; // vanilla handles it (or nobody's asleep)
        if (w.getGameRules().getBoolean("doDaylightCycle")) {
            long t = w.getWorldTime() + 24000L;
            w.setWorldTime(t - t % 24000L);
        }
        for (EntityPlayer p : ps) if (p.isPlayerSleeping()) p.wakeUpPlayer(false, false, true);
        if (w.getGameRules().getBoolean("doWeatherCycle")) w.provider.resetRainAndThunder();
    }

    @SubscribeEvent
    public void onChat(ServerChatEvent e) { Chat.onChat(e); }

    /**
     * Real players take no harm while a bot test runs (a player died mid-run and the steps after it failed), and with
     * invulnerable on (the default) in play: every hurt is turned away (mobs, bots, falls, lava, fire, drowning, the
     * void, starving, explosions), and a death that gets through anyway is undone.
     */
    @SubscribeEvent
    public void onAttack(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayerMP && safe((EntityPlayerMP) e.getEntityLiving())) e.setCanceled(true);
    }

    static boolean safe(EntityPlayerMP p) {
        return com.mrmcclean.tekkitbots.test.BotTest.running() && !com.mrmcclean.tekkitbots.test.BotTest.REAL && !BotManager.INSTANCE.isBot(p) || BotConfig.invulnerableFor(p);
    }

    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.HIGHEST)
    public void onPlayerDeath(net.minecraftforge.event.entity.living.LivingDeathEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayerMP && safe((EntityPlayerMP) e.getEntityLiving())) { e.setCanceled(true); e.getEntityLiving().setHealth(e.getEntityLiving().getMaxHealth()); }
    }

    /** Each tick for an invulnerable player: health and air back to full, fire out, not starving, and out of the void (back to the world's spawn). */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP p = (EntityPlayerMP) e.player;
        if (!BotConfig.invulnerableFor(p) || p.isDead) return;
        if (p.getHealth() < p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        if (p.isBurning()) p.extinguish();
        p.setAir(300);
        if (p.getFoodStats().getFoodLevel() < 6) p.getFoodStats().setFoodLevel(6);
        if (p.posY < -32) {
            net.minecraft.util.math.BlockPos sp = p.world.getTopSolidOrLiquidBlock(p.world.getSpawnPoint());
            p.connection.setPlayerLocation(sp.getX() + 0.5, sp.getY() + 1, sp.getZ() + 0.5, p.rotationYaw, p.rotationPitch);
            p.fallDistance = 0;
        }
    }

    /** sounds=false in tekkitbots.cfg: the sounds a bot makes as a player (steps, placing, getting hurt) aren't played. */
    @SubscribeEvent
    public void onBotSound(net.minecraftforge.event.entity.PlaySoundAtEntityEvent e) {
        if (!BotConfig.sounds && e.getEntity() instanceof EntityPlayerMP && BotManager.INSTANCE.botOf((EntityPlayerMP) e.getEntity()) != null) e.setCanceled(true);
    }

    @SubscribeEvent
    public void onHurt(LivingHurtEvent e) {
        if (!(e.getEntityLiving() instanceof EntityPlayerMP)) return;
        Bot b = BotManager.INSTANCE.botOf((EntityPlayerMP) e.getEntityLiving());
        if (b == null) return;
        b.hurtAt(e.getAmount());
        if (e.getSource().getTrueSource() != null) b.hurtBy(e.getSource().getTrueSource());
    }

    @SubscribeEvent
    public void onDeath(LivingDeathEvent e) {
        if (e.getEntityLiving().world.isRemote) return;
        if (e.getEntityLiving() instanceof EntityPlayerMP) {
            Bot b = BotManager.INSTANCE.botOf((EntityPlayerMP) e.getEntityLiving());
            if (b != null) b.died(e.getEntityLiving().getPosition(), e.getSource().getDamageType());
        }
        if (e.getSource().getTrueSource() instanceof EntityPlayer) QuestBook.killed((EntityPlayer) e.getSource().getTrueSource(), e.getEntityLiving());
    }

    @SubscribeEvent
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.player instanceof EntityPlayerMP) || BotManager.INSTANCE.isBot(e.player) || BotTest.running()) return;
        EntityPlayerMP p = (EntityPlayerMP) e.player;
        net.minecraft.nbt.NBTTagCompound data = p.getEntityData();
        net.minecraft.nbt.NBTTagCompound persisted = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (persisted.getBoolean("tta_ch5_handbook")) return;
        net.minecraft.item.ItemStack book = BotRoster.makeHandbook();
        if (book.isEmpty()) return;
        persisted.setBoolean("tta_ch5_handbook", true);
        data.setTag(EntityPlayer.PERSISTED_NBT_TAG, persisted);
        if (!p.inventory.addItemStackToInventory(book)) p.dropItem(book, false);
    }

    @SubscribeEvent
    public void onCrafted(PlayerEvent.ItemCraftedEvent e) { QuestBook.crafted(e.player, e.crafting); }

    @SubscribeEvent
    public void onSmelted(PlayerEvent.ItemSmeltedEvent e) { QuestBook.smelted(e.player, e.smelting); }

    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.HIGHEST)
    public void onBreakBefore(BlockEvent.BreakEvent e) {
        if (e.isCanceled() || e.getWorld().isRemote || BotConfig.timber || !(e.getPlayer() instanceof EntityPlayerMP)) return;
        if (BotManager.INSTANCE.isBot(e.getPlayer()) && com.mrmcclean.tekkitbots.act.BotTimber.isLog(e.getWorld(), e.getPos(), e.getState())) {
            e.getPlayer().setSneaking(true); // tells TreeCapitator (sneakAction=disable) to skip this bot
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.LOW)
    public void onBreak(BlockEvent.BreakEvent e) {
        if (e.isCanceled() || e.getWorld().isRemote || !(e.getPlayer() instanceof EntityPlayerMP)) return;
        Bot b = BotManager.INSTANCE.botOf((EntityPlayerMP) e.getPlayer());
        if (b == null) return;
        com.mrmcclean.tekkitbots.act.BotTimber.afterBreak(b, e.getWorld(), e.getPos(), e.getState());
    }

    @SubscribeEvent
    public void onPlaced(BlockEvent.PlaceEvent e) {
        if (e.isCanceled() || e.getPlayer() == null) return;
        net.minecraft.item.ItemStack held = e.getPlayer().getHeldItem(e.getHand());
        net.minecraft.item.ItemStack as = held.isEmpty() ? new net.minecraft.item.ItemStack(e.getPlacedBlock().getBlock(), 1, e.getPlacedBlock().getBlock().damageDropped(e.getPlacedBlock())) : held;
        QuestBook.placed(e.getPlayer(), as);
    }

    /** Portals only take a bot that means to go there, and only where bots are allowed. */
    @SubscribeEvent
    public void onTravel(net.minecraftforge.event.entity.EntityTravelToDimensionEvent e) {
        if (!(e.getEntity() instanceof EntityPlayerMP) || e.getEntity().world.isRemote) return;
        Bot b = BotManager.INSTANCE.botOf((EntityPlayerMP) e.getEntity());
        if (b == null) return;
        int to = e.getDimension();
        if (!com.mrmcclean.tekkitbots.travel.Dimensions.allowed(to) || b.travelling == null || b.travelling != to) e.setCanceled(true);
    }

    @SubscribeEvent
    public void onDimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (!(e.player instanceof EntityPlayerMP)) return;
        if (BotManager.INSTANCE.isBot(e.player)) BotManager.INSTANCE.dimensionChanged((EntityPlayerMP) e.player);
        else BotManager.INSTANCE.playerChangedDimension((EntityPlayerMP) e.player, e.fromDim, e.toDim);
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        com.mrmcclean.tekkitbots.cmd.CommandBot.restoreOnLogout(e.player);
        com.mrmcclean.tekkitbots.quest.QuestNet.loggedOut(e.player);
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.player instanceof EntityPlayerMP) || BotManager.INSTANCE.isBot(e.player)) return;
        // bots say hello; the player hears how to talk to them
        EntityPlayerMP p = (EntityPlayerMP) e.player;
        if (BotManager.INSTANCE.all().isEmpty()) return;
        p.sendMessage(new net.minecraft.util.text.TextComponentString(net.minecraft.util.text.TextFormatting.GRAY
                + "Bots on this world: talk to them in chat (\"follow me\", \"bring me 16 iron\", \"join my team\"). H for the bot menu (hold for quick orders), J or /quests for quests, /bot help, /f help."
                + (LocalModel.wanted() ? " Local model: " + LocalModel.status + "." : "")));
        if (BotConfig.announceJoin) for (Bot b : BotManager.INSTANCE.all()) {
            if (b.entity != null && b.rand.nextInt(100) < 40 + BotConfig.chattiness / 2) b.voice.reply(p, "hi");
        }
    }
}
