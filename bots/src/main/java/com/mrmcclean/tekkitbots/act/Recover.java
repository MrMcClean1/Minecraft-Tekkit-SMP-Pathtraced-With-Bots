package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Items;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.Loader;

import java.util.List;
import java.util.Locale;

/**
 * After dying: back to where it happened for its things, from the death chest (Corail Tombstone's grave) or off the
 * ground. Gears up a little first, waits for daylight or friends when something dangerous killed it, crosses
 * dimensions if it has to, and gives up when the items are gone.
 */
public final class Recover extends Task {
    /** What a bot remembers about its last death. */
    public static final class Death {
        public final BlockPos at; public final int dim; public final long when; public final String cause; public final int items;
        public Death(BlockPos at, int dim, long when, String cause, int items) { this.at = at; this.dim = dim; this.when = when; this.cause = cause; this.items = items; }
    }

    final Death d;
    boolean geared, waitedForDay, askedHelp, sneakTry;
    int navFails, nearTicks, uses, startCount = -1;

    public Recover(Death d) { this.d = d; }

    @Override public String describe() { return "getting my things back from where I died (" + d.cause + ")"; }
    @Override public boolean crossesDimensions() { return true; }

    public static boolean graves() { return Loader.isModLoaded("tombstone"); }

    static boolean isGrave(Block bl) {
        if (bl.getRegistryName() == null) return false;
        String id = bl.getRegistryName().toString().toLowerCase(Locale.ROOT);
        return id.startsWith("tombstone:") && !id.contains("decorative") && !id.contains("dust") && (id.contains("grave") || id.equals("tombstone:tombstone"));
    }

    @Override protected Status run(Bot b) {
        long now = b.entity.world.getTotalWorldTime();
        // dropped items last five minutes; a grave lasts
        if (!graves() && now - d.when > 20 * 60 * 5) return done(b, "my things will have despawned by now");
        if (age > 20 * 60 * 12) return giveUp(b, "couldn't get my things back");
        if (b.dim() != d.dim) return start(new Travel(d.dim, "to get my things back"));
        if (startCount < 0) startCount = b.body.count(s -> true);
        // a pickaxe to dig a way back, a sword for whatever killed it
        if (!geared) {
            geared = true;
            if (b.body.count(Want.of(Items.STONE_PICKAXE)) + b.body.count(Want.of(Items.IRON_PICKAXE)) + b.body.count(Want.of(Items.WOODEN_PICKAXE)) + b.body.count(Want.of(Items.DIAMOND_PICKAXE)) == 0)
                return start(new Obtain(Want.of(Items.STONE_PICKAXE), 1));
        }
        String c = d.cause.toLowerCase(Locale.ROOT);
        boolean mobs = c.contains("mob") || c.contains("arrow") || c.contains("explosion") || c.contains("zombie") || c.contains("skeleton");
        boolean danger = c.contains("player") || Boss.near(b, 48) != null;
        double dist2 = b.entity.getDistanceSq(d.at);
        // killed by mobs on the surface at night: wait for daylight (a grave keeps)
        if (mobs && graves() && !b.entity.world.isDaytime() && b.entity.world.provider.isSurfaceWorld() && dist2 > 32 * 32 && !waitedForDay) {
            if (age % 400 == 1) b.say("I'll go back for my things when it's light.");
            b.nav.stop();
            if (age > 20 * 60 * 6) waitedForDay = true;
            return Status.RUNNING;
        }
        // a boss or a player: not alone
        if (danger && !askedHelp) {
            askedHelp = true;
            int asked = 0;
            for (Bot o : BotManager.INSTANCE.all())
                if (o != b && o.entity != null && o.dim() == b.dim() && Factions.get().sameSide(o.uuid, b.uuid) && o.orders.size() < 2 && asked < 2) {
                    o.orders.addLast(new Bot.Order(Bot.Order.Kind.HELP, b.uuid)); asked++;
                }
            b.say(asked > 0 ? "Going back for my things, come with me." : "Going back for my things. Wish me luck.");
        }
        if (dist2 > 5 * 5) {
            Navigator.Status s = b.nav.moveNear(d.at, true);
            if (s == Navigator.Status.FAILED && ++navFails > 8) return giveUp(b, "I can't get back to where I died");
            return Status.RUNNING;
        }
        nearTicks++;
        // the grave
        BlockPos grave = null;
        for (BlockPos p : BlockPos.getAllInBox(d.at.add(-8, -6, -8), d.at.add(8, 6, 8)))
            if (b.entity.world.isBlockLoaded(p) && isGrave(b.entity.world.getBlockState(p).getBlock())) { grave = p.toImmutable(); break; }
        if (grave != null) {
            if (!b.body.canReach(grave)) { b.nav.moveNear(grave, true); return Status.RUNNING; }
            b.nav.stop();
            b.body.lookAt(grave);
            if (age % 10 == 0) {
                b.entity.setSneaking(sneakTry);
                b.body.use(grave, EnumFacing.UP);
                b.entity.setSneaking(false);
                if (++uses % 3 == 0) sneakTry = !sneakTry;
                if (uses > 12) return done(b, "the grave won't open for me");
            }
            return Status.RUNNING;
        }
        // items on the ground
        List<EntityItem> items = b.entity.world.getEntitiesWithinAABB(EntityItem.class, b.entity.getEntityBoundingBox().grow(10, 4, 10));
        if (!items.isEmpty()) {
            EntityItem it = items.get(0);
            b.nav.moveTo(new BlockPos(it), 0.8, false);
            return Status.RUNNING;
        }
        if (nearTicks > 60) return done(b, null);
        return Status.RUNNING;
    }

    /** Failing for good: forget the death, or the bot would start over at once and never do anything else. */
    private Status giveUp(Bot b, String why) { b.lastDeath = null; return fail(why); }

    private Status done(Bot b, String why) {
        b.body.wearBestArmour();
        b.body.holdBestWeapon();
        int got = b.body.count(s -> true) - Math.max(0, startCount);
        if (why != null) b.say("Couldn't get my things back: " + why + ".");
        else if (got > 0) { b.say(com.mrmcclean.tekkitbots.social.Chat.pick(b, "Got my things back.", "Phew, everything's back.", "Back in business.")); b.talk.diary("got my things back after dying (" + d.cause + ")"); }
        b.lastDeath = null;
        return Status.DONE;
    }

    @Override protected Status subFinished(Bot b, Task s, Status st) {
        if (s instanceof Travel && st == Status.FAILED) return giveUp(b, s.failure);
        return null; // gear up failing is fine: go anyway
    }
}
