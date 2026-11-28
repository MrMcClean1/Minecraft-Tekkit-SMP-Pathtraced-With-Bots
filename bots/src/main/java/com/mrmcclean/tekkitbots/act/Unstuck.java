package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Gets a bot moving again: opens nearby doors/gates, clears head blocks, pillars out of 1-block pits,
 * walks to a free spot near it, and as a last resort (unstuckTeleport) nudges it to the nearest safe spot.
 */
public final class Unstuck extends Task {
    int tries, dug, breakAge;
    BlockPos spot, start, breaking;

    @Override public String describe() { return "getting unstuck"; }

    @Override protected Status run(Bot b) {
        World w = b.entity.world;
        BlockPos feet = b.body.feet();
        if (start == null) { start = feet; b.nav.clearAvoid(); }
        if (feet.distanceSq(start) > 4 * 4 && b.entity.onGround && !b.entity.isInWater()) {
            b.nav.clearAvoid();
            return Status.DONE;
        }
        if (age > 20 * 15) {
            if (!BotConfig.unstuckTeleport) return fail("I'm properly stuck, can someone dig me out?");
            BlockPos safe = safeSpot(b, 8);
            if (safe == null) safe = safeSpot(b, 16);
            if (safe == null) safe = safeSpot(b, 32);
            if (safe == null) return fail("I'm stuck and there's nowhere safe nearby");
            b.entity.connection.setPlayerLocation(safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5, b.entity.rotationYaw, 0);
            b.nav.clearAvoid();
            return Status.DONE;
        }
        // open any closed wooden door or fence gate right next to us
        if (age % 10 == 1) {
            for (BlockPos c : BlockPos.getAllInBox(feet.add(-1, 0, -1), feet.add(1, 1, 1))) {
                IBlockState s = w.getBlockState(c);
                if ((s.getBlock() instanceof BlockDoor || s.getBlock() instanceof BlockFenceGate) && s.getMaterial() == Material.WOOD) {
                    boolean open = s.getBlock() instanceof BlockDoor ? s.getActualState(w, c).getValue(BlockDoor.OPEN) : s.getValue(BlockFenceGate.OPEN);
                    if (!open && b.body.canReach(c)) { b.body.use(c, b.body.faceToward(c)); break; }
                }
            }
        }
        // head in a block (sand, gravel, overhanging leaves): break it cleanly to completion
        BlockPos head = feet.up();
        if (!Terrain.passable(w, head) && dug < 4 && Protection.canBotBreak(b, head)) {
            if (!head.equals(breaking)) {
                breaking = head; breakAge = 0; dug++;
                b.body.lookAt(head);
                b.body.startBreaking(head);
            }
            if (++breakAge % 5 == 0) b.entity.swingArm(EnumHand.MAIN_HAND);
            if (breakAge > 80) { b.body.cancelBreaking(); breaking = null; }
            return Status.RUNNING;
        }
        if (breaking != null) { b.body.cancelBreaking(); breaking = null; }
        // trapped in a 1x1 pit (all four sides solid at feet): pillar straight up if we have blocks and headroom
        if (!b.entity.isInWater() && b.body.throwawayCount() > 0 && Terrain.passable(w, feet.up(2))) {
            boolean boxed = true;
            for (EnumFacing f : EnumFacing.HORIZONTALS) if (Terrain.passable(w, feet.offset(f))) { boxed = false; break; }
            if (boxed) {
                b.keys.jump = true;
                if (!b.entity.onGround && b.entity.posY > feet.getY() + 0.85) b.body.place(feet, Body::throwaway);
                return Status.RUNNING;
            }
        }
        if (spot == null || age % 80 == 0) {
            spot = freeSpot(b, 2 + tries * 2);
            tries++;
            b.keys.clear();
        }
        if (spot == null) { // nowhere to walk: try to climb out (assist water-bank climb too)
            b.keys.jump = true;
            b.keys.forward = 1;
            b.keys.strafe = (age / 15) % 2 == 0 ? 0.6f : -0.6f;
            if (b.entity.isInWater() && b.entity.collidedHorizontally && b.entity.motionY < 0.25) b.entity.motionY = 0.30;
            BlockPos up = feet.up(2);
            if (!Terrain.passable(w, up) && Protection.canBotBreak(b, up) && !up.equals(breaking)) {
                breaking = up; breakAge = 0; b.body.startBreaking(up);
            }
            return Status.RUNNING;
        }
        Navigator.Status s = b.nav.moveTo(spot, 0.8, true);
        if (s == Navigator.Status.ARRIVED && !b.entity.isInWater()) { b.nav.clearAvoid(); return Status.DONE; }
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
