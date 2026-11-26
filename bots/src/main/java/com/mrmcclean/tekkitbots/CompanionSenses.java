package com.mrmcclean.tekkitbots;

import com.mrmcclean.tekkitbots.act.Task;
import com.mrmcclean.tekkitbots.nav.Navigator;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Team;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Game-side observations. Memory is a direction at the time of sight, never a hidden entity handle. */
public final class CompanionSenses {
    public Vec3d lastDirection;
    public long lastSeen;

    public static boolean visible(Bot b, EntityLivingBase target, double range) {
        if (target == null || !target.isEntityAlive()) return false;
        if (target.isInvisible() && !b.entity.isSpectator()) {
            Team team = target.getTeam();
            // The abstract Team accessor is stripped on a dedicated server.
            if (!(team instanceof ScorePlayerTeam) || team != b.entity.getTeam()
                    || !((ScorePlayerTeam) team).getSeeFriendlyInvisiblesEnabled()) return false;
        }
        Vec3d eye = b.entity.getPositionEyes(1);
        Vec3d point = target.getPositionEyes(1);
        Vec3d delta = point.subtract(eye);
        if (delta.lengthSquared() > range*range || b.entity.getLookVec().dotProduct(delta.normalize()) < Math.cos(Math.toRadians(50))) return false;
        return b.entity.world.rayTraceBlocks(eye, point, false, true, false) == null;
    }

    public boolean observe(Bot b, long now) {
        EntityCreeper closest = null;
        double best = 100;
        for (EntityCreeper c : b.entity.world.getEntitiesWithinAABB(EntityCreeper.class,b.entity.getEntityBoundingBox().grow(10))) {
            double d = c.getDistanceSq(b.entity);
            if (d <= best && visible(b,c,10)) { closest = c; best = d; }
        }
        if (closest == null) {
            if (now - lastSeen > BotConfig.sightMemoryTicks) lastDirection = null;
            return false;
        }
        lastDirection = closest.getPositionVector().subtract(b.entity.getPositionVector()).normalize();
        lastSeen = now;
        return best <= 49;
    }

    public static final class Retreat extends Task {
        private final BlockPos goal;
        public Retreat(Bot b, Vec3d towards) {
            Vec3d away = new Vec3d(-towards.x,0,-towards.z).normalize().scale(6);
            goal = new BlockPos(b.entity.getPositionVector().add(away));
        }
        public String describe() { return "backing away from creeper"; }
        protected Status run(Bot b) {
            if (age > 40 || b.senses.lastDirection == null) return Status.DONE;
            Navigator.Status result = b.nav.moveTo(goal,1.2,false);
            return result == Navigator.Status.ARRIVED || result == Navigator.Status.FAILED ? Status.DONE : Status.RUNNING;
        }
    }
}
