package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.nav.Navigator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntitySkeleton;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Fighting, running away, hunting, eating. */
public final class Combat {
    private Combat() {}

    /** Fight one creature (or player) until it's dead, gone, or this bot has to run. */
    public static final class Fight extends Task {
        final Entity target;
        public Fight(Entity target) { this.target = target; }
        @Override public String describe() { return "fighting " + target.getName(); }
        @Override protected Status run(Bot b) {
            if (!target.isEntityAlive()) { b.onKilled(target); return Status.DONE; }
            double d = b.entity.getDistance(target);
            if (d > 32 || age > 1200) return fail("lost it");
            if (b.entity.getHealth() < 5 + (1 - b.personality.bravery) * 4) return fail("too hurt to fight");
            b.body.holdBestWeapon();
            // creepers about to go off: back away
            if (target instanceof EntityCreeper && ((EntityCreeper) target).getCreeperState() > 0 && d < 4) {
                b.nav.stop();
                Vec3d away = b.entity.getPositionVector().subtract(target.getPositionVector()).normalize().scale(6);
                b.nav.moveTo(new BlockPos(b.entity.getPositionVector().add(away)), 1.5, false);
                return Status.RUNNING;
            }
            if (d > 2.6) {
                Navigator.Status s = b.nav.moveToEntity(target, 1.8, false);
                if (s == Navigator.Status.FAILED && age > 100) {
                    b.missedCombatPath(target);
                    return fail("can't get to it");
                }
                if (s == Navigator.Status.ARRIVED) {
                    // next to its block but not in swing range (a step lower, or across a corner): the navigator counts
                    // that as there and stands still, so walk straight at it, and swing once it's in a player's reach
                    b.body.lookAt(target);
                    b.keys.forward = 1f;
                    if (b.entity.collidedHorizontally && b.entity.onGround) b.keys.jump = true;
                    if (d <= 3.0 && b.body.attackReady()) b.body.attack(target);
                    return Status.RUNNING;
                }
                if (target instanceof EntitySkeleton && d < 8) b.keys.strafe = (age / 20) % 2 == 0 ? 0.5f : -0.5f; // don't be an easy target
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(target);
            b.keys.forward = d > 1.8 ? 0.4f : 0;
            if (b.body.attackReady()) b.body.attack(target);
            return Status.RUNNING;
        }
    }

    /** Get away from something: a point well away, out of its reach. */
    public static final class Flee extends Task {
        final Entity from; BlockPos to; int fails, pillared;
        public Flee(Entity from) { this.from = from; }
        @Override public String describe() { return "running from " + from.getName(); }
        @Override protected Status run(Bot b) {
            if (!from.isEntityAlive() || b.entity.getDistance(from) > 20 || age > 400) return Status.DONE;
            if (to == null || age % 60 == 0) {
                Vec3d away = b.entity.getPositionVector().subtract(from.getPositionVector());
                if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
                away = away.normalize().scale(16);
                BlockPos t = new BlockPos(b.entity.getPositionVector().add(away));
                // a teammate close by is safest, then home, then just away (never toward what it's running from)
                BlockPos home = b.home();
                net.minecraft.entity.player.EntityPlayer mate = null; double md = 48 * 48;
                for (net.minecraft.entity.player.EntityPlayer p : b.entity.world.playerEntities) {
                    if (p == b.entity || p.isDead) continue;
                    if (!com.mrmcclean.tekkitbots.faction.Factions.get().sameSide(p.getUniqueID(), b.uuid) && !p.getUniqueID().equals(b.leader)) continue;
                    double d = p.getDistanceSq(b.entity);
                    if (d < md && p.getDistanceSq(from) > d) { md = d; mate = p; }
                }
                if (mate != null) t = mate.getPosition();
                else if (home != null && home.distanceSq(b.body.feet()) < 96 * 96 && home.distanceSq(from.getPosition()) > home.distanceSq(b.body.feet())) t = home;
                to = new BlockPos(t.getX(), b.surfaceY(t.getX(), t.getZ()), t.getZ());
            }
            // cornered (nowhere to run twice): pillar up out of reach
            if (fails >= 2 && b.body.throwawayCount() > 0 && pillared < 3) {
                b.nav.stop();
                b.body.lookAt(b.entity.posX, b.entity.posY - 1, b.entity.posZ);
                if (b.entity.onGround) b.keys.jump = true;
                else if (b.entity.posY - Math.floor(b.entity.posY) > 0.4 && b.body.place(b.body.feet().down(), com.mrmcclean.tekkitbots.Body::throwaway)) pillared++;
                return Status.RUNNING;
            }
            Navigator.Status s = b.nav.moveTo(to, 2, false);
            if (s == Navigator.Status.ARRIVED) return Status.DONE;
            if (s == Navigator.Status.FAILED) { to = null; fails++; }
            return Status.RUNNING;
        }
    }

    /** Hunt a kind of mob for what it drops. */
    public static final class Hunt extends Task {
        final String entityId; final java.util.function.Predicate<ItemStack> want; final int count; Entity prey;
        public Hunt(String entityId, java.util.function.Predicate<ItemStack> want, int count) { this.entityId = entityId; this.want = want; this.count = count; }
        @Override public String describe() { return "hunting " + entityId.replace("minecraft:", ""); }
        @Override protected Status run(Bot b) {
            if (b.body.count(want) >= count) return Status.DONE;
            if (age > 20 * 60 * 6) return fail("no luck hunting");
            if (prey == null || !prey.isEntityAlive()) {
                prey = null;
                List<EntityLivingBase> l = b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(48, 16, 48),
                        e -> e != null && e.isEntityAlive() && entityId.equals(String.valueOf(EntityList.getKey(e))) && !b.isTamedByOthers(e));
                double best = Double.MAX_VALUE;
                for (EntityLivingBase e : l) { double d = e.getDistanceSq(b.entity); if (d < best) { best = d; prey = e; } }
                if (prey == null) return start(new Explore(64));
            }
            return start(new Fight(prey));
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (s instanceof Fight && st == Status.DONE) { sub = new Basic.CollectDrops(new BlockPos(prey), 6, 100); prey = null; return Status.RUNNING; }
            prey = null;
            return null;
        }
    }

    /** Eat something (the best food it has that isn't bad for it). */
    public static final class Eat extends Task {
        int started = -1; int count;
        @Override public String describe() { return "eating"; }
        @Override protected Status run(Bot b) {
            b.nav.stop();
            if (started < 0) {
                ItemStack best = null;
                for (ItemStack s : b.entity.inventory.mainInventory)
                    if (!s.isEmpty() && b.body.isFood(s) && (best == null || ((net.minecraft.item.ItemFood) s.getItem()).getHealAmount(s) > ((net.minecraft.item.ItemFood) best.getItem()).getHealAmount(best))) best = s;
                if (best == null) return fail("no food");
                final ItemStack want = best;
                b.body.hold(x -> x == want);
                count = b.body.count(x -> x.getItem() == want.getItem());
                started = age;
                b.body.useHeld();
                return Status.RUNNING;
            }
            int now = b.body.count(x -> x.getItem() == b.entity.getHeldItemMainhand().getItem() || x.isEmpty());
            if (!b.entity.isHandActive() && age - started > 3) return Status.DONE;
            if (age - started > 60) { b.entity.stopActiveHand(); return Status.DONE; }
            return Status.RUNNING;
        }
    }

    /** Pick up everything worth having nearby. */
    public static boolean itemsAround(Bot b, double r) {
        return !b.entity.world.getEntitiesWithinAABB(EntityItem.class, new AxisAlignedBB(b.body.feet()).grow(r), e -> e.isEntityAlive() && !b.isJunk(e.getItem())).isEmpty();
    }
}
