package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import net.minecraft.util.math.BlockPos;

/**
 * Gets a bot moving again: walks to a free spot near it, digs its head clear or a step up out of a hole, and as a
 * last resort (unstuckTeleport) moves it to the nearest safe spot, the way /bot tp would.
 */
public final class Unstuck extends Task {
    int tries, dug; BlockPos spot, start;

    @Override public String describe() { return "getting unstuck"; }

    @Override protected Status run(Bot b) {
        if (start == null) start = b.body.feet();
        if (b.body.feet().distanceSq(start) > 4 * 4 && b.entity.onGround && !b.entity.isInWater()) return Status.DONE;
        if (age > 20 * 25) {
            if (!BotConfig.unstuckTeleport) return fail("I'm properly stuck, can someone dig me out?");
            BlockPos safe = safeSpot(b, 16);
            if (safe == null) safe = safeSpot(b, 32);
            if (safe == null) return fail("I'm stuck and there's nowhere safe nearby");
            b.entity.connection.setPlayerLocation(safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5, b.entity.rotationYaw, 0);
            return Status.DONE;
        }
        // head in a block (sand, gravel, a door): clear it
        BlockPos head = b.body.feet().up();
        if (!Terrain.passable(b.entity.world, head) && dug < 3 && Protection.canBotBreak(b, head)) {
            if (age % 20 == 1) { b.body.startBreaking(head); dug++; }
            return Status.RUNNING;
        }
        if (spot == null || age % 100 == 0) {
            spot = freeSpot(b, 2 + tries * 2);
            tries++;
            b.keys.clear();
        }
        if (spot == null) { // nowhere to walk: try to climb out
            b.keys.jump = true;
            b.keys.forward = 1;
            BlockPos up = b.body.feet().up(2);
            if (!Terrain.passable(b.entity.world, up) && Protection.canBotBreak(b, up) && age % 20 == 1) b.body.startBreaking(up);
            return Status.RUNNING;
        }
        Navigator.Status s = b.nav.moveTo(spot, 0.8, true);
        if (s == Navigator.Status.ARRIVED && !b.entity.isInWater()) return Status.DONE;
        if (s == Navigator.Status.FAILED || s == Navigator.Status.ARRIVED) spot = null;
        return Status.RUNNING;
    }

    /** A dry standable spot r blocks or so away, other than where it is. */
    static BlockPos freeSpot(Bot b, int r) {
        BlockPos f = b.body.feet();
        for (int d = Math.max(2, r - 1); d <= r + 1; d++)
            for (int i = 0; i < 16; i++) {
                double a = (i + b.rand.nextDouble()) * Math.PI / 8;
                BlockPos c = f.add(Math.round(Math.cos(a) * d), 0, Math.round(Math.sin(a) * d));
                for (int dy = -2; dy <= 3; dy++) {
                    BlockPos p = c.up(dy);
                    if (Terrain.standable(b.entity.world, p) && !Terrain.liquid(b.entity.world.getBlockState(p)) && Terrain.floor(b.entity.world, p.down())) return p;
                }
            }
        return null;
    }

    /** The nearest dry place with solid ground under it, room to stand and no liquid/lava, out to r. */
    public static BlockPos safeSpot(Bot b, int r) {
        BlockPos f = b.body.feet();
        BlockPos best = null; double bd = Double.MAX_VALUE;
        BlockPos fallback = null; double fbd = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.getAllInBox(f.add(-r, -4, -r), f.add(r, 12, r))) {
            if (!b.entity.world.isBlockLoaded(p)) continue;
            if (!Terrain.standable(b.entity.world, p) || Terrain.liquid(b.entity.world.getBlockState(p)) || !Terrain.floor(b.entity.world, p.down())) continue;
            double dd = p.distanceSq(f);
            if (dd <= 2) continue;
            if (b.entity.world.canSeeSky(p) || p.getY() >= f.getY()) {
                if (dd < bd) { bd = dd; best = p.toImmutable(); }
            } else if (dd < fbd) {
                fbd = dd; fallback = p.toImmutable();
            }
        }
        if (best != null) return best;
        if (fallback != null) return fallback;
        // last resort: check dry surface straight above (escaping underwater overhangs / caves)
        BlockPos top = b.entity.world.getTopSolidOrLiquidBlock(f);
        if (Terrain.standable(b.entity.world, top) && !Terrain.liquid(b.entity.world.getBlockState(top)) && Terrain.floor(b.entity.world, top.down()))
            return top;
        return null;
    }
}
