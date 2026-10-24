package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Gets count of an item by breaking blocks that drop it: the nearest one it remembers or can see, otherwise it
 * looks around (surface blocks: explore; ores: dig down to their usual depth and tunnel).
 */
public final class Gather extends Task {
    final Want want; final int count; final Set<IBlockState> from;
    final Set<Long> gaveUp = new HashSet<>();
    int searching, mined, lastScan = -1000;
    public Gather(Want want, int count, List<IBlockState> from) { this.want = want; this.count = count; this.from = new HashSet<>(from); }
    @Override public String describe() { return "gathering " + want.name() + " (" + countOf() + ")"; }
    private int have = -1;
    private String countOf() { return Math.max(0, have) + "/" + count; }

    @Override protected Status run(Bot b) {
        have = b.body.count(want);
        if (have >= count) return Status.DONE;
        if (b.body.freeSlots() == 0) return fail("my inventory is full");
        if (age > 20 * 60 * 10) return fail("gave up looking for " + want.name());
        boolean ore = false;
        for (IBlockState s : from) if (Knowledge.isOre(s)) { ore = true; break; }
        BlockPos at = b.body.feet();
        BlockPos target = b.memory.nearest(b.dim(), s -> from.contains(s), at, 96);
        while (target != null && (!from.contains(b.entity.world.getBlockState(target)) || gaveUp.contains(target.toLong()) || !Protection.canBotBreak(b, target))) {
            b.memory.forgetAt(b.dim(), target);
            target = b.memory.nearest(b.dim(), s -> from.contains(s), at, 96);
        }
        if (target == null && age - lastScan >= 100) {
            // a proper look around (a few hundred thousand blocks: not every tick)
            lastScan = age;
            target = b.scanFor(st -> from.contains(st), ore ? 20 : 32, true);
            if (target != null && gaveUp.contains(target.toLong())) target = null;
        }
        if (target == null && lastScan != age && searching == 0 && mined > 0) return Status.RUNNING; // just mined the last one seen: look again shortly
        if (target != null) {
            searching = 0;
            final BlockPos t = target;
            Task m = new Basic.Mine(t);
            sub = m;
            lastTarget = t;
            return Status.RUNNING;
        }
        // nothing in sight
        searching++;
        boolean rock = false;
        for (IBlockState s : from) if (s.getMaterial() == net.minecraft.block.material.Material.ROCK) { rock = true; break; }
        if (ore) {
            IBlockState any = from.iterator().next();
            int depth = b.memory.averageDepth(net.minecraft.block.Block.getIdFromBlock(any.getBlock()), Knowledge.oreDepth(any));
            return start(new BranchMine(depth, from, 600));
        }
        if (rock) {
            // stone and the like: it's under the dirt, a few blocks down
            return start(new BranchMine(Math.max(8, b.body.feet().getY() - 6), from, 400));
        }
        return start(new Explore(80));
    }

    private BlockPos lastTarget;

    @Override protected Status subFinished(Bot b, Task s, Status st) {
        if (s instanceof Basic.Mine) {
            if (st == Status.FAILED && lastTarget != null) gaveUp.add(lastTarget.toLong());
            else mined++;
            return null;
        }
        if (st == Status.FAILED && (s instanceof Explore || s instanceof BranchMine) && ++fails > 4) return fail("couldn't find any " + want.name());
        return null;
    }
    private int fails;

    /**
     * Digs a staircase down to a depth, then a straight tunnel, until it sees something it wants (or time's up).
     */
    public static final class BranchMine extends Task {
        final int y; final Set<IBlockState> lookFor; final int maxTicks; EnumFacing dir; BlockPos goal; int legs;
        public BranchMine(int y, Set<IBlockState> lookFor, int maxTicks) { this.y = Math.max(6, y); this.lookFor = lookFor; this.maxTicks = maxTicks; }
        @Override public String describe() { return "mining a tunnel at y " + y; }
        @Override protected Status run(Bot b) {
            if (age > maxTicks) return Status.DONE;
            if (age % 20 == 0 && b.scanFor(lookFor::contains, 8, true) != null) return Status.DONE;
            BlockPos feet = b.body.feet();
            if (dir == null) dir = EnumFacing.HORIZONTALS[b.rand.nextInt(4)];
            if (goal == null) {
                if (Math.abs(feet.getY() - y) > 2) {
                    // down a staircase: one forward, one down at a time
                    int steps = Math.min(16, Math.abs(feet.getY() - y));
                    goal = feet.offset(dir, steps).down(feet.getY() > y ? steps : -steps);
                } else {
                    goal = feet.offset(dir, 24);
                    if (++legs % 2 == 0) dir = dir.rotateY();
                }
            }
            b.placeTorchIfDark();
            Navigator.Status s = b.nav.moveTo(goal, 1.2, true);
            if (s == Navigator.Status.ARRIVED) { goal = null; return Status.RUNNING; }
            if (s == Navigator.Status.FAILED) {
                goal = null;
                dir = dir.rotateY();
                if (++fails > 6) return fail("the rock won't let me through (" + b.nav.lastFailure + ")");
            }
            return Status.RUNNING;
        }
        int fails;
    }
}
