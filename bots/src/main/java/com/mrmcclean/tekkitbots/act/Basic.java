package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.CompanionSenses;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** The small tasks the others are made of: walking, following, breaking a block, picking things up, waiting. */
public final class Basic {
    private Basic() {}

    /** Walk to within r of a place. */
    public static final class GoTo extends Task {
        final BlockPos to; final double r; final boolean dig; final int timeout;
        public GoTo(BlockPos to, double r, boolean dig, int timeout) { this.to = to; this.r = r; this.dig = dig; this.timeout = timeout; }
        public GoTo(BlockPos to, double r) { this(to, r, true, 2400); }
        @Override public String describe() { return "going to " + to.getX() + " " + to.getY() + " " + to.getZ(); }
        @Override protected Status run(Bot b) {
            if (age > timeout) return fail("took too long to get to " + to);
            Navigator.Status s = b.nav.moveTo(to, r, dig);
            if (s == Navigator.Status.ARRIVED) return Status.DONE;
            if (s == Navigator.Status.FAILED) return fail("couldn't get to " + to.getX() + " " + to.getY() + " " + to.getZ() + " (" + b.nav.lastFailure + ")");
            return Status.RUNNING;
        }
    }

    /** Stay near someone (a player or another bot) until told otherwise. */
    public static final class Follow extends Task {
        public final UUID who; final double dist; final int forTicks; int stuck;
        private BlockPos lastSeen;
        private int seenAge;
        public Follow(UUID who, double dist, int forTicks) { this.who = who; this.dist = dist; this.forTicks = forTicks; }
        @Override public String describe() { return "following " + b2name(who); }
        @Override protected Status run(Bot b) {
            if (forTicks > 0 && age > forTicks) return Status.DONE;
            EntityPlayer t = b.entity.world.getPlayerEntityByUUID(who);
            if (forTicks == 0) {
                if (!CompanionSenses.visible(b,t,32)) {
                    if (lastSeen != null && age - seenAge <= BotConfig.sightMemoryTicks &&
                            b.body.feet().distanceSq(lastSeen) > 4) b.nav.moveTo(lastSeen, 1.5, false);
                    else {
                        b.nav.stop();
                        b.entity.rotationYaw = net.minecraft.util.math.MathHelper.wrapDegrees(b.entity.rotationYaw + 8);
                        b.entity.rotationYawHead = b.entity.rotationYaw;
                        b.entity.rotationPitch = 0;
                    }
                    return Status.RUNNING;
                }
                lastSeen = t.getPosition();
                seenAge = age;
            }
            if (t == null) { b.keys.clear(); return age > 200 ? fail("lost them") : Status.RUNNING; }
            double d = b.entity.getDistance(t);
            double dist = this.dist + (Math.abs(b.uuid.hashCode()) % 3) * 0.9; // several followers spread out instead of piling onto you
            if (d > 48) {
                // too far to walk: a player would ask for a teleport; bots only walk, so go as far as the path goes
            }
            if (d <= dist) { b.nav.stop(); b.body.lookAt(t); return Status.RUNNING; }
            // no walking way to them: dig and build a way (they're up a tree, down a hole)
            if (b.nav.moveToEntity(t, dist - 0.5, stuck > 1) == com.mrmcclean.tekkitbots.nav.Navigator.Status.FAILED) stuck++;
            return Status.RUNNING;
        }
    }

    static String b2name(UUID id) {
        net.minecraft.server.MinecraftServer s = com.mrmcclean.tekkitbots.BotManager.INSTANCE.server();
        if (s == null) return "someone";
        EntityPlayerMP p = s.getPlayerList().getPlayerByUUID(id);
        return p == null ? "someone" : p.getName();
    }

    /** Break one block from where it can be reached (walking there first), then pick up what drops. */
    public static final class Mine extends Task {
        public final BlockPos at; int breaking = -1; int after;
        public Mine(BlockPos at) { this.at = at; }
        @Override public String describe() { return "mining " + Bot.blockName(at) + " at " + at.getX() + " " + at.getY() + " " + at.getZ(); }
        @Override protected Status run(Bot b) {
            Body body = b.body;
            if (b.entity.world.isAirBlock(at) || Terrain.liquid(b.entity.world.getBlockState(at))) {
                if (breaking >= 0) {
                    if (after == 0) b.stats.merge("mined", 1, Integer::sum);
                    if (after++ == 0) return start(new CollectDrops(at, 5, 80));
                    return Status.DONE;
                }
                return Status.DONE;
            }
            if (!body.canReach(at)) {
                if (age > 2400) return fail("couldn't reach it");
                Navigator.Status s = b.nav.moveNear(at, true);
                if (s == Navigator.Status.FAILED) {
                    // stand next to it on any side
                    return fail("no way to " + Bot.blockName(at));
                }
                return Status.RUNNING;
            }
            b.nav.stop();
            if (breaking < 0) {
                if (!body.startBreaking(at)) return fail("may not break that");
                breaking = 0;
            }
            breaking++;
            body.lookAt(at);
            if (breaking % 5 == 0) b.entity.swingArm(EnumHand.MAIN_HAND);
            float expect = body.breakTicks(at, b.entity.world.getBlockState(at));
            if (expect < 0) return fail("can't break " + Bot.blockName(at));
            if (breaking > expect * 2 + 60) { body.cancelBreaking(); return fail("it wouldn't break"); }
            return Status.RUNNING;
        }
        @Override public void stop(Bot b) { super.stop(b); if (breaking >= 0) b.body.cancelBreaking(); }
    }

    /** Pick up items lying around a place. */
    public static final class CollectDrops extends Task {
        final BlockPos around; final double r; final int max; final Predicate<ItemStack> want;
        public CollectDrops(BlockPos around, double r, int maxTicks) { this(around, r, maxTicks, s -> true); }
        public CollectDrops(BlockPos around, double r, int maxTicks, Predicate<ItemStack> want) { this.around = around; this.r = r; this.max = maxTicks; this.want = want; }
        @Override public String describe() { return "picking things up"; }
        @Override protected Status run(Bot b) {
            if (age > max || b.body.freeSlots() == 0) return Status.DONE;
            List<EntityItem> items = b.entity.world.getEntitiesWithinAABB(EntityItem.class, new AxisAlignedBB(around).grow(r),
                    e -> e.isEntityAlive() && want.test(e.getItem()));
            EntityItem near = null;
            double nd = Double.MAX_VALUE;
            for (EntityItem e : items) { double d = e.getDistanceSq(b.entity); if (d < nd) { nd = d; near = e; } }
            if (near == null) return age > 10 ? Status.DONE : Status.RUNNING;
            double dx = near.posX - b.entity.posX, dz = near.posZ - b.entity.posZ, dy = near.posY - b.entity.posY;
            if (dx * dx + dz * dz < 1.0 && dy > -0.4 && dy < 1.6) { b.keys.clear(); return Status.RUNNING; } // the game picks it up on touch
            // in a hole it dug: it may have to dig its way down to it
            b.nav.moveToEntity(near, 0.8, dy < -0.5);
            return Status.RUNNING;
        }
    }

    /** Do nothing for a while (look around a little). */
    public static final class Wait extends Task {
        final int ticks; final String why;
        public Wait(int ticks, String why) { this.ticks = ticks; this.why = why; }
        @Override public String describe() { return why; }
        @Override protected Status run(Bot b) {
            b.keys.clear();
            if (age % 40 == 0) {
                Entity look = b.entity.world.getClosestPlayerToEntity(b.entity, 8);
                if (look != null && look != b.entity) b.body.lookAt(look);
            }
            return age >= ticks ? Status.DONE : Status.RUNNING;
        }
    }
}
