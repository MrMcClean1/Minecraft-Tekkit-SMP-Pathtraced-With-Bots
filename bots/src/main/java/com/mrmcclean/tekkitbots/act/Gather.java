package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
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
        if (target == null) {
            // shared team knowledge: a teammate saw some (and it's still there)
            BlockPos t = b.teamKnows(st -> from.contains(st), at, 96);
            if (t != null && !gaveUp.contains(t.toLong()) && Protection.canBotBreak(b, t)) { target = t; b.memory.saw(b.dim(), b.entity.world.getBlockState(t), t); }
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
        for (IBlockState s : from) if (s.getBlock() == net.minecraft.init.Blocks.OBSIDIAN) return start(new CastObsidian(count));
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
     * Makes obsidian the way players do: water poured into a lava pool turns the lava next to it into obsidian, then
     * the water goes back in the bucket and the obsidian gets mined (diamond pickaxe).
     */
    public static final class CastObsidian extends Task {
        final int want; BlockPos lava, poured; int pours;
        final java.util.LinkedHashSet<BlockPos> made = new java.util.LinkedHashSet<>();
        public CastObsidian(int want) { this.want = want; }
        @Override public String describe() { return "making obsidian from lava"; }
        @Override protected Status run(Bot b) {
            net.minecraft.world.World w = b.entity.world;
            Want obs = Want.of(new net.minecraft.item.ItemStack(net.minecraft.init.Blocks.OBSIDIAN));
            if (b.body.count(obs) >= want) return Status.DONE;
            if (age > 20 * 60 * 12) return fail("couldn't make enough obsidian");
            // what it made: mine it
            made.removeIf(p -> w.isBlockLoaded(p) && w.getBlockState(p).getBlock() != net.minecraft.init.Blocks.OBSIDIAN);
            if (!made.isEmpty()) {
                if (!b.body.canHarvestWithInventory(net.minecraft.init.Blocks.OBSIDIAN.getDefaultState()))
                    return start(new Obtain(Want.of(Knowledge.toolsFor("pickaxe", 3).isEmpty() ? new net.minecraft.item.ItemStack(net.minecraft.init.Items.DIAMOND_PICKAXE) : Knowledge.toolsFor("pickaxe", 3).get(0)), 1));
                return start(new Basic.Mine(made.iterator().next()));
            }
            if (b.body.count(Want.of(net.minecraft.init.Items.WATER_BUCKET)) == 0) {
                if (poured != null && w.getBlockState(poured).getMaterial() == net.minecraft.block.material.Material.WATER && b.body.count(Want.of(net.minecraft.init.Items.BUCKET)) > 0 && b.body.canReach(poured)) {
                    b.body.scoopWater(poured);
                    poured = null;
                    return Status.RUNNING;
                }
                return start(new Obtain(Want.of(net.minecraft.init.Items.WATER_BUCKET), 1));
            }
            if (pours > 10) return fail("the lava ran out");
            if (lava == null || !lavaSource(w, lava)) {
                lava = b.scanFor(st -> st.getMaterial() == net.minecraft.block.material.Material.LAVA && st.getBlock() instanceof net.minecraft.block.BlockLiquid
                        && st.getValue(net.minecraft.block.BlockLiquid.LEVEL) == 0, 24, false);
                if (lava != null && !(lavaSource(w, lava) && Terrain.floor(w, lava.down()) || lavaSource(w, lava) && lavaSource(w, lava.down()))) lava = null;
                if (lava == null) {
                    java.util.Set<IBlockState> l = new HashSet<>();
                    l.add(net.minecraft.init.Blocks.LAVA.getDefaultState());
                    return start(new BranchMine(11, l, 900));
                }
            }
            if (!b.body.canReach(lava)) {
                Navigator.Status s = b.nav.moveNear(lava, true);
                if (s == Navigator.Status.FAILED) { lava = null; pours++; }
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.pourWater(lava);
            pours++;
            if (w.getBlockState(lava).getMaterial() == net.minecraft.block.material.Material.WATER) {
                poured = lava;
                for (EnumFacing f : EnumFacing.values()) {
                    BlockPos n = lava.offset(f);
                    if (w.getBlockState(n).getBlock() == net.minecraft.init.Blocks.OBSIDIAN) made.add(n);
                }
                lava = null;
            }
            return Status.RUNNING;
        }
        private static boolean lavaSource(net.minecraft.world.World w, BlockPos p) {
            IBlockState s = w.getBlockState(p);
            return s.getMaterial() == net.minecraft.block.material.Material.LAVA && s.getBlock() instanceof net.minecraft.block.BlockLiquid && s.getValue(net.minecraft.block.BlockLiquid.LEVEL) == 0;
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.FAILED && s instanceof Basic.Mine) { made.remove(((Basic.Mine) s).at); return null; }
            if (st == Status.FAILED && s instanceof BranchMine) return fail("couldn't find any lava");
            return super.subFinished(b, s, st);
        }
    }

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
