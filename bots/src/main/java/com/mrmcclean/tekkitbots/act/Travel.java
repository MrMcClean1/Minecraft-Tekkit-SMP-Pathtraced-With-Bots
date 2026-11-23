package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.travel.Dimensions;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;

/**
 * Gets to another dimension the way a player would: through a portal it knows or can see, else one it builds
 * (Nether, Aether, Twilight Forest), going by way of the Overworld when it's somewhere else. The bot steps into
 * the portal and waits for it to take it.
 */
public final class Travel extends Task {
    public final int dim; final String why;
    BlockPos portal; boolean built, reached; int near, inside, navFails, lookedAt = -1;

    public Travel(int dim, String why) { this.dim = dim; this.why = why; }

    String phase = "";
    @Override public String describe() { return "heading to " + Dimensions.displayName(dim) + (why.isEmpty() ? "" : " (" + why + ")") + (phase.isEmpty() ? "" : " [" + phase + "]"); }

    @Override public boolean crossesDimensions() { return true; }

    @Override protected Status run(Bot b) {
        int here = b.dim();
        if (here == dim) { b.travelling = null; return Status.DONE; }
        if (age > 20 * 60 * 25) return fail("it took too long to get to " + Dimensions.displayName(dim));
        if (!Dimensions.allowed(dim)) return fail(Dimensions.displayName(dim) + " is off limits for bots on this server");
        // everywhere connects through the Overworld
        if (here != 0 && dim != 0) return start(new Travel(0, "on the way to " + Dimensions.displayName(dim)));
        b.travelling = dim;
        // Galacticraft: by rocket, there and back (travel.Rockets)
        if (com.mrmcclean.tekkitbots.travel.Rockets.isRocketDim(dim) || com.mrmcclean.tekkitbots.travel.Rockets.isRocketDim(here)) {
            java.util.List<com.mrmcclean.tekkitbots.plan.Want> need = com.mrmcclean.tekkitbots.travel.Rockets.missing(b, dim);
            if (!need.isEmpty()) { phase = "getting " + need.get(0).name() + " for the rocket"; return start(new Obtain(need.get(0), com.mrmcclean.tekkitbots.travel.Rockets.amount(need.get(0)))); }
            phase = "launching";
            return start(new com.mrmcclean.tekkitbots.travel.RocketFlight(dim)); // the pad, the rocket on it, fuel, aboard, the flight, the lander
        }
        if (portal == null || leadsTo(b, portal) == null) {
            if (portal == null && lookedAt >= 0 && age - lookedAt < 40 && built) return Status.RUNNING; // a proper look every two seconds, not every tick
            lookedAt = age;
            portal = find(b, dim);
            if (portal == null) {
                if (built) return fail("the portal didn't work");
                if (!BotConfig.buildPortals) return fail("there's no portal to " + Dimensions.displayName(dim) + " that I know of");
                Task build = Portals.builder(b, here, dim);
                if (build == null) return fail("I don't know a way into " + Dimensions.displayName(dim) + " from here");
                built = true;
                return start(build);
            }
            near = 0; inside = 0; reached = false;
        }
        if (standingIn(b)) {
            // just came through: a portal won't take you back until you've stepped out of it for a moment
            if (b.entity.timeUntilPortal > 0 && inside < 20 * 3) { phase = "stepping out of the portal"; stepOut(b); return Status.RUNNING; }
            phase = "in the portal " + inside / 20 + " s";
            // stand still and let it take us (four seconds for a Nether portal)
            b.nav.stop();
            b.keys.clear();
            if (++inside > 20 * 25) { b.memory.unplace("portal>" + dim, here); portal = null; return fail("the portal didn't take me"); }
            return Status.RUNNING;
        }
        if (b.entity.timeUntilPortal > 0) {
            // let the portal cool down: well clear of it (touching one keeps the timer full)
            phase = "portal cooling " + b.entity.timeUntilPortal;
            if (touchingPortal(b)) stepOut(b); else { b.nav.stop(); b.keys.clear(); }
            return Status.RUNNING;
        }
        double dx = b.entity.posX - (portal.getX() + 0.5), dz = b.entity.posZ - (portal.getZ() + 0.5);
        double dy = b.entity.posY - portal.getY();
        if ((dx * dx + dz * dz > 2.5 * 2.5 || Math.abs(dy) > 2) && !(b.nav.target() == null && reached)) {
            phase = "to the portal at " + portal.getX() + " " + portal.getY() + " " + portal.getZ() + " (" + b.nav.lastFailure + ")";
            Navigator.Status s = b.nav.moveNear(portal, true);
            if (s == Navigator.Status.ARRIVED) { reached = true; return Status.RUNNING; } // in reach of it: the last steps from here
            if (DEBUG && age % 100 == 0) com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] travel: {} -> {} d2 {} dy {} nav {} {}", b.name, b.body.feet(), portal, (int) (dx * dx + dz * dz), (int) dy, s, b.nav.describe());
            if (s == Navigator.Status.FAILED && dx * dx + dz * dz < 7 * 7 && Math.abs(dy) < 4) {
                // close, but no path that stops right by it (a pool portal in the ground, flowers round it): the last few steps
                b.entity.connection.setPlayerLocation(portal.getX() + 0.5, portal.getY(), portal.getZ() + 0.5, b.entity.rotationYaw, 0);
                return Status.RUNNING;
            }
            if (s == Navigator.Status.FAILED && ++navFails > 4) {
                b.memory.unplace("portal>" + dim, here);
                portal = null;
                if (navFails > 12) return fail("I can't get to the portal");
            }
            return Status.RUNNING;
        }
        // right by it: step in
        phase = "stepping in";
        b.nav.stop();
        b.body.lookAt(portal.getX() + 0.5, portal.getY() + 0.5, portal.getZ() + 0.5);
        b.keys.forward = 0.5f;
        if (portal.getY() > Math.floor(b.entity.posY) && b.entity.onGround) b.keys.jump = true;
        // the last half step: a ledge or the frame's edge can stop the walk, so it hops in
        if (near > 40 && near % 40 == 1) b.entity.connection.setPlayerLocation(portal.getX() + 0.5, portal.getY(), portal.getZ() + 0.5, b.entity.rotationYaw, 0);
        if (++near > 200) { near = 0; portal = null; navFails++; }
        return Status.RUNNING;
    }

    @Override protected Status subFinished(Bot b, Task s, Status st) {
        if (s instanceof Travel && st == Status.DONE) return null;
        if (st == Status.FAILED) { failure = s.failure; b.travelling = null; return Status.FAILED; }
        portal = null; // a portal was just built: look for it
        return null;
    }

    @Override public void stop(Bot b) { super.stop(b); b.travelling = null; }

    /** Walk off the portal to the nearest spot next to it. */
    private void stepOut(Bot b) {
        BlockPos f = b.body.feet();
        for (int r = 2; r <= 4; r++)
            for (net.minecraft.util.EnumFacing d : net.minecraft.util.EnumFacing.HORIZONTALS) {
                BlockPos c = f.offset(d, r);
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos q = c.up(dy);
                    if (com.mrmcclean.tekkitbots.nav.Terrain.standable(b.entity.world, q) && !portalAround(b, q)) {
                        b.nav.moveTo(q, 0.5, false);
                        return;
                    }
                }
            }
        b.keys.forward = 1; b.keys.jump = true;
    }

    private static boolean portalAround(Bot b, BlockPos q) {
        for (BlockPos p : BlockPos.getAllInBox(q.add(-1, -1, -1), q.add(1, 2, 1))) if (leadsTo(b, p) != null) return true;
        return false;
    }

    private static boolean touchingPortal(Bot b) {
        net.minecraft.util.math.AxisAlignedBB bb = b.entity.getEntityBoundingBox().grow(0.3);
        for (BlockPos p : BlockPos.getAllInBox(new BlockPos(bb.minX, bb.minY, bb.minZ), new BlockPos(bb.maxX, bb.maxY, bb.maxZ))) if (leadsTo(b, p) != null) return true;
        return false;
    }

    private boolean standingIn(Bot b) {
        BlockPos f = new BlockPos(b.entity.posX, b.entity.posY + 0.2, b.entity.posZ);
        for (BlockPos p : new BlockPos[]{f, f.up(), f.down()}) {
            Integer to = leadsTo(b, p);
            if (to != null && to == dim) return b.entity.getEntityBoundingBox().intersects(new net.minecraft.util.math.AxisAlignedBB(p));
        }
        return false;
    }

    static Integer leadsTo(Bot b, BlockPos p) {
        if (!b.entity.world.isBlockLoaded(p)) return null;
        return Dimensions.portalLeadsTo(b.entity.world.getBlockState(p), b.dim());
    }

    /** A portal from here to dim it remembers or can see. */
    public static BlockPos find(Bot b, int dim) {
        BlockPos p = b.memory.place("portal>" + dim, b.dim());
        if (p != null && b.entity.world.isBlockLoaded(p)) {
            Integer to = leadsTo(b, p);
            if (to != null && to == dim) return p;
            b.memory.unplace("portal>" + dim, b.dim());
            p = null;
        }
        if (p != null) return p; // far away and not loaded: trust it until we get there
        final int here = b.dim();
        BlockPos seen = b.scanFor((IBlockState s) -> { Integer to = Dimensions.portalLeadsTo(s, here); return to != null && to == dim; }, 24, false);
        if (seen == null) return null;
        // the bottom block of it: where you step in
        while (seen.getY() > 1) { Integer to = leadsTo(b, seen.down()); if (to == null || to != dim) break; seen = seen.down(); }
        b.memory.place("portal>" + dim, here, seen);
        return seen;
    }
}
