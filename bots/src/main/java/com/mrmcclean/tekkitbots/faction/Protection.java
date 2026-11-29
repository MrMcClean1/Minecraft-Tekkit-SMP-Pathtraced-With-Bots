package com.mrmcclean.tekkitbots.faction;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IEntityOwnable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.UUID;

/**
 * The rules about whose blocks are whose, for players and bots: inside a faction's claim only its members (and
 * allies) build, break and open things; bots also never break or take from blocks someone outside their faction
 * placed anywhere, and never attack players unless PvP is on and it's an enemy. Every bot block change is logged
 * for /bot rollback.
 */
public final class Protection {
    public static final Protection EVENTS = new Protection();
    private Protection() {}

    // ------------------------------------------------------------------ bots

    public static boolean canBotBreak(Bot b, BlockPos p) {
        if (!BotConfig.allowBreak || !b.perm("break")) return false;
        World w = b.entity.world;
        if (w.getBlockState(p).getBlock() == Blocks.BEDROCK) return false;
        if (com.mrmcclean.tekkitbots.town.Town.protects(w, p)) { b.lastDenied = "it's part of the town"; return false; }
        if (!claimAllows(b.uuid, w.provider.getDimension(), p)) {
            Factions.Faction f = Factions.get().claimAt(w.provider.getDimension(), p.getX() >> 4, p.getZ() >> 4);
            b.lastDenied = "it's in " + (f == null ? "a claim" : f.name + "'s claim");
            return false;
        }
        if (BotConfig.protectPlayerBuilds && !BotConfig.allowGrief) {
            UUID o = BlockOwners.get().owner(w.provider.getDimension(), p);
            if (o != null && !Factions.get().sameSide(o, b.uuid)) { b.lastDenied = Factions.nameOf(o) + " placed it"; return false; }
        }
        // never dig out from under a real player
        for (EntityPlayer pl : w.playerEntities)
            if (!BotManager.INSTANCE.isBot(pl) && pl.getPosition().down().equals(p)) return false;
        return true;
    }

    public static boolean canBotPlace(Bot b, BlockPos p) {
        if (!BotConfig.allowPlace || !b.perm("place")) return false;
        World w = b.entity.world;
        return claimAllows(b.uuid, w.provider.getDimension(), p);
    }

    public static boolean canBotOpen(Bot b, BlockPos p) {
        if (!BotConfig.useContainers || !b.perm("containers")) return false;
        World w = b.entity.world;
        if (!claimAllows(b.uuid, w.provider.getDimension(), p)) return false;
        UUID o = BlockOwners.get().owner(w.provider.getDimension(), p);
        if (o == null || o.equals(b.uuid)) return true;
        if (BotManager.INSTANCE.isBot(o)) return Factions.get().sameSide(o, b.uuid) || BotConfig.allowGrief;
        net.minecraft.tileentity.TileEntity te = w.getTileEntity(p);
        boolean machine = te != null && !(te instanceof net.minecraft.tileentity.TileEntityChest) && !String.valueOf(net.minecraft.tileentity.TileEntity.getKey(te.getClass())).contains("chest");
        String mode = BotConfig.allowGrief ? "anyone" : machine ? BotConfig.othersMachines : BotConfig.othersChests;
        if (mode.equals("never")) return false;
        if (mode.equals("anyone")) return true;
        Factions fs = Factions.get();
        return fs.sameSide(o, b.uuid) || fs.allied(fs.of(o), fs.of(b.uuid)) || o.equals(b.leader);
    }

    /** May this bot attack this entity? (Hostile mobs always; animals unless someone's pet; players only by the PvP rules.) */
    public static boolean canBotAttack(Bot b, Entity e) {
        if (e instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer) e;
            if (!b.perm("pvp")) return false;
            if (p.capabilities.isCreativeMode || p.isSpectator()) return false;
            if (p instanceof net.minecraft.entity.player.EntityPlayerMP && BotConfig.invulnerableFor((net.minecraft.entity.player.EntityPlayerMP) p)) return false;
            Factions f = Factions.get();
            if (f.sameSide(p.getUniqueID(), b.uuid)) return false;
            if ("all".equals(BotConfig.pvpMode)) return true;
            if ("bots".equals(BotConfig.pvpMode) && BotManager.INSTANCE.isBot(p)) return true;
            if (!BotConfig.pvp) return false;
            if (f.enemies(f.of(b.uuid), f.of(p.getUniqueID()))) return true;
            return BotConfig.selfDefense && b.attackedBy(p.getUniqueID());
        }
        if (e instanceof IEntityOwnable && ((IEntityOwnable) e).getOwnerId() != null) {
            UUID o = ((IEntityOwnable) e).getOwnerId();
            return Factions.get().enemies(Factions.get().of(b.uuid), Factions.get().of(o)) && BotConfig.pvp;
        }
        return e instanceof EntityLivingBase;
    }

    public static void botPlaced(Bot b, World w, BlockPos p) {
        BlockOwners.get().set(w.provider.getDimension(), p, b.uuid);
    }

    // ------------------------------------------------------------------ claims, for everyone

    /** True if this player (or bot) may change blocks here as far as claims go. */
    public static boolean claimAllows(UUID who, int dim, BlockPos p) {
        if (!BotConfig.protectClaims) return true;
        Factions fs = Factions.get();
        Factions.Faction owner = fs.claimAt(dim, p.getX() >> 4, p.getZ() >> 4);
        if (owner == null) return true;
        Factions.Faction mine = fs.of(who);
        return mine == owner || fs.allied(mine, owner);
    }

    private static boolean exempt(EntityPlayer p) {
        // operators and creative players aren't held back by claims (they can always fix things)
        return p.capabilities.isCreativeMode && p.canUseCommand(2, "") || p.world.getMinecraftServer() != null && p.world.getMinecraftServer().getPlayerList().canSendCommands(p.getGameProfile()) && p.capabilities.isCreativeMode;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBreak(BlockEvent.BreakEvent e) {
        EntityPlayer p = e.getPlayer();
        if (p == null || p.world.isRemote || exempt(p)) return;
        if (!claimAllows(p.getUniqueID(), p.world.provider.getDimension(), e.getPos())) {
            e.setCanceled(true);
            deny(p, "This land belongs to " + claimName(p.world, e.getPos()) + ".");
            return;
        }
        if (BotConfig.playerGriefProtection && !BotConfig.allowGrief && !BotManager.INSTANCE.isBot(p)) {
            UUID o = BlockOwners.get().owner(p.world.provider.getDimension(), e.getPos());
            Factions fs = Factions.get();
            if (o != null && !o.equals(p.getUniqueID()) && !fs.sameSide(o, p.getUniqueID()) && !fs.allied(fs.of(o), fs.of(p.getUniqueID()))) {
                e.setCanceled(true);
                deny(p, Factions.nameOf(o) + " placed that.");
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlace(BlockEvent.PlaceEvent e) {
        EntityPlayer p = e.getPlayer();
        if (p == null || p.world.isRemote || exempt(p)) return;
        if (!claimAllows(p.getUniqueID(), p.world.provider.getDimension(), e.getPos())) {
            e.setCanceled(true);
            deny(p, "This land belongs to " + claimName(p.world, e.getPos()) + ".");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent.RightClickBlock e) {
        EntityPlayer p = e.getEntityPlayer();
        if (p == null || p.world.isRemote || exempt(p)) return;
        if (p.world.getTileEntity(e.getPos()) == null) return; // doors, levers and the like stay usable
        if (!claimAllows(p.getUniqueID(), p.world.provider.getDimension(), e.getPos())) {
            e.setCanceled(true);
            deny(p, "That belongs to " + claimName(p.world, e.getPos()) + ".");
        }
    }

    /** Who placed what: the anti-grief rules for bots read this. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void placed(BlockEvent.PlaceEvent e) {
        if (e.isCanceled() || e.getPlayer() == null || e.getWorld().isRemote) return;
        BlockOwners.get().set(e.getWorld().provider.getDimension(), e.getPos(), e.getPlayer().getUniqueID());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void broken(BlockEvent.BreakEvent e) {
        if (e.isCanceled() || e.getWorld().isRemote) return;
        BlockOwners.get().clear(e.getWorld().provider.getDimension(), e.getPos());
    }

    @SubscribeEvent
    public void onExplosion(ExplosionEvent.Detonate e) {
        if (!BotConfig.protectClaims || e.getWorld().isRemote) return;
        int dim = e.getWorld().provider.getDimension();
        Factions fs = Factions.get();
        e.getAffectedBlocks().removeIf(p -> fs.claimAt(dim, p.getX() >> 4, p.getZ() >> 4) != null);
    }

    private static String claimName(World w, BlockPos p) {
        Factions.Faction f = Factions.get().claimAt(w.provider.getDimension(), p.getX() >> 4, p.getZ() >> 4);
        return f == null ? "someone" : f.name;
    }

    private static void deny(EntityPlayer p, String msg) {
        if (BotManager.INSTANCE.isBot(p)) return;
        p.sendStatusMessage(new TextComponentString(TextFormatting.RED + msg), true);
    }
}
