package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Blueprint;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.function.Predicate;

/** Building from the shared plans (classicbots/core/Blueprint: the same hut, house, tower, wall and castle as the Beta and Alpha bots) and farming. */
public final class Construct {
    private Construct() {}

    static Predicate<ItemStack> material(int id) {
        switch (id) {
            case Blueprint.STONE: return s -> s.getItem() == net.minecraft.item.Item.getItemFromBlock(Blocks.COBBLESTONE);
            case Blueprint.PLANKS: return s -> Body.hasOre(s, "plankWood");
            default: return s -> Body.hasOre(s, "logWood");
        }
    }

    static Want want(int id) {
        switch (id) {
            case Blueprint.STONE: return Want.of(new ItemStack(Blocks.COBBLESTONE));
            case Blueprint.PLANKS: return Want.ore("plankWood");
            default: return Want.ore("logWood");
        }
    }

    static boolean is(IBlockState s, int id) {
        Block b = s.getBlock();
        switch (id) {
            case Blueprint.STONE: return b == Blocks.COBBLESTONE;
            case Blueprint.PLANKS: return b instanceof BlockPlanks;
            default: return b instanceof BlockLog;
        }
    }

    /** One of the plans, in front of whoever asked (origin = front-left corner, facing as Minecraft numbers it). */
    public static final class BuildPlan extends Task {
        final Blueprint plan; final BlockPos origin; final int facing;
        int index, placed, shortOf, blockStall, navFails; final java.util.Set<Integer> retried = new java.util.HashSet<>();
        public BuildPlan(Blueprint plan, BlockPos origin, int facing) { this.plan = plan; this.origin = origin; this.facing = facing; }
        @Override public String describe() { return "building a " + plan.name + " (" + index * 100 / Math.max(1, plan.blocks.size()) + "% done)"; }

        BlockPos at(int[] pb) { int[] w = Blueprint.place(pb, origin.getX(), origin.getY(), origin.getZ(), facing); return new BlockPos(w[0], w[1], w[2]); }

        int left(int id) { int n = 0; for (int i = index; i < plan.blocks.size(); i++) if (plan.blocks.get(i)[3] == id) n++; return n; }

        private void skipOrDefer() {
            navFails = 0; blockStall = 0;
            if (retried.add(index)) plan.blocks.add(plan.blocks.remove(index));
            else index++;
        }

        @Override protected Status run(Bot b) {
            World w = b.entity.world;
            while (index < plan.blocks.size()) {
                int[] pb = plan.blocks.get(index);
                IBlockState s = w.getBlockState(at(pb));
                boolean done = pb[3] == 0 ? s.getBlock().isReplaceable(w, at(pb)) || Terrain.liquid(s) || !Protection.canBotBreak(b, at(pb)) : is(s, pb[3]);
                if (!done) break;
                index++; navFails = 0; blockStall = 0;
            }
            if (index >= plan.blocks.size()) {
                // Light the front corners of the finished build if carrying torches
                if (b.body.count(s -> s.getItem() == net.minecraft.item.Item.getItemFromBlock(Blocks.TORCH)) > 0) {
                    int[][] corners = {{0, 1, -1}, {plan.width - 1, 1, -1}};
                    for (int[] c : corners) {
                        BlockPos tp = at(new int[]{c[0], c[1], c[2], 0});
                        if (w.isAirBlock(tp) && w.getBlockState(tp.down()).isFullCube() && Protection.canBotPlace(b, tp)) {
                            b.body.place(tp, s -> s.getItem() == net.minecraft.item.Item.getItemFromBlock(Blocks.TORCH));
                        }
                    }
                }
                return Status.DONE;
            }
            int[] pb = plan.blocks.get(index);
            BlockPos pos = at(pb);
            IBlockState there = w.getBlockState(pos);
            if (pb[3] == 0 || !(there.getBlock().isReplaceable(w, pos) || Terrain.liquid(there))) {
                // clear it first (what may be broken only: never someone's build)
                if (!Protection.canBotBreak(b, pos)) { index++; navFails = 0; blockStall = 0; return Status.RUNNING; }
                return start(new Basic.Mine(pos));
            }
            Predicate<ItemStack> mat = material(pb[3]);
            if (b.body.count(mat) == 0) {
                if (++shortOf > 4) return fail("I keep running short of " + want(pb[3]).name());
                int need = Math.min(left(pb[3]), 192);
                return start(new Obtain(want(pb[3]), b.body.count(want(pb[3])) + need));
            }
            // reach: 6 blocks out and up to 9 above its feet, the same as the Beta and Alpha bots
            double dx = pos.getX() + 0.5 - b.entity.posX, dz = pos.getZ() + 0.5 - b.entity.posZ, up = pos.getY() + 0.5 - b.entity.posY;
            BlockPos feet = b.body.feet();
            if (pos.getX() == feet.getX() && pos.getZ() == feet.getZ() && (pos.getY() == feet.getY() || pos.getY() == feet.getY() + 1)) {
                blockStall++;
                if (blockStall <= 60) {
                    BlockPos mid = at(new int[]{plan.width / 2, 0, plan.depth / 2, 0});
                    int sx = Integer.signum(mid.getX() - feet.getX()), sz = Integer.signum(mid.getZ() - feet.getZ());
                    BlockPos step = (sx != 0 || sz != 0) ? feet.add(sx * 2, 0, sz * 2) : feet.east();
                    if (b.nav.moveTo(step, 0.5, false) == Navigator.Status.FAILED) blockStall = 61;
                }
                if (blockStall > 60) {
                    BlockPos alt = null;
                    for (EnumFacing f : EnumFacing.HORIZONTALS) {
                        BlockPos p2 = feet.offset(f);
                        if (Terrain.standable(w, p2) && !Terrain.liquid(w.getBlockState(p2))) { alt = p2; break; }
                    }
                    if (alt == null || b.nav.moveTo(alt, 0.4, false) == Navigator.Status.FAILED || blockStall > 140) skipOrDefer();
                }
                return Status.RUNNING;
            }
            if (Math.sqrt(dx * dx + dz * dz) > 6.5 || up > 9.5 || up < -3) {
                Navigator.Status s = b.nav.moveTo(new BlockPos(pos.getX(), Math.min(feet.getY(), pos.getY()), pos.getZ()), 3, true);
                if (s == Navigator.Status.FAILED || s == Navigator.Status.ARRIVED) {
                    if (++navFails >= 3) {
                        if (dx * dx + dz * dz > 24 * 24) return fail("couldn't get back to the build site");
                        skipOrDefer();
                    }
                } else if (++blockStall > 20 * 60) {
                    if (dx * dx + dz * dz > 24 * 24) return fail("took too long getting back to the build site");
                    skipOrDefer();
                }
                return Status.RUNNING;
            }
            b.nav.stop();
            if (age % 3 != 0) return Status.RUNNING;
            if (b.body.place(pos, mat)) { placed++; shortOf = 0; navFails = 0; blockStall = 0; index++; }
            else skipOrDefer();
            return Status.RUNNING;
        }
    }

    /** A 9 x 9 field around a spot: till it, plant wheat, harvest it when ripe and plant again, for as long as it's told to. */
    public static final class Farm extends Task {
        final BlockPos center; int cursor, harvested, planted, tileTicks, useTries;
        public Farm(BlockPos center) { this.center = center; }
        @Override public String describe() { return "farming (" + harvested + " wheat so far)"; }

        BlockPos soil(World w, int x, int z) {
            for (int y = center.getY() + 1; y >= center.getY() - 3; y--) {
                BlockPos p = new BlockPos(x, y, z);
                Block bl = w.getBlockState(p).getBlock();
                if (bl == Blocks.GRASS || bl == Blocks.DIRT || bl == Blocks.FARMLAND) return p;
                if (!w.getBlockState(p).getBlock().isReplaceable(w, p) && !(bl instanceof BlockCrops)) return null;
            }
            return null;
        }

        @Override protected Status run(Bot b) {
            World w = b.entity.world;
            if (b.body.count(s -> s.getItem() instanceof ItemHoe) == 0) return start(new Obtain(Want.of(Items.WOODEN_HOE), 1));
            for (int k = 0; k < 81; k++) {
                int i = (cursor + k) % 81, x = center.getX() - 4 + i % 9, z = center.getZ() - 4 + i / 9;
                BlockPos soil = soil(w, x, z);
                if (soil == null || !Protection.canBotBreak(b, soil)) continue;
                BlockPos above = soil.up();
                IBlockState a = w.getBlockState(above);
                Block sb = w.getBlockState(soil).getBlock();
                int what;
                if (a.getBlock() instanceof BlockCrops) { if (!((BlockCrops) a.getBlock()).isMaxAge(a)) continue; what = 4; }
                else if (!w.isAirBlock(above)) { if (!a.getBlock().isReplaceable(w, above)) continue; what = 1; }
                else if (sb == Blocks.GRASS || sb == Blocks.DIRT) what = 2;
                else if (sb == Blocks.FARMLAND && b.body.count(s -> s.getItem() == Items.WHEAT_SEEDS) > 0) what = 3;
                else continue;
                if (cursor != i) { cursor = i; tileTicks = 0; useTries = 0; }
                if (what == 1 || what == 4) { tileTicks = 0; useTries = 0; if (what == 4) harvested++; return start(new Basic.Mine(above)); }
                if (!b.body.canReach(soil)) {
                    Navigator.Status s = b.nav.moveNear(soil, false);
                    if (s == Navigator.Status.FAILED || ++tileTicks > 120) { cursor = (i + 1) % 81; tileTicks = 0; useTries = 0; }
                    return Status.RUNNING;
                }
                b.nav.stop();
                if (age % 4 != 0) return Status.RUNNING;
                if (what == 2) { b.body.hold(s -> s.getItem() instanceof ItemHoe); b.body.use(soil, EnumFacing.UP); }
                else { b.body.hold(s -> s.getItem() == Items.WHEAT_SEEDS); b.body.use(soil, EnumFacing.UP); planted++; }
                if (++useTries > 8) { cursor = (i + 1) % 81; tileTicks = 0; useTries = 0; }
                return Status.RUNNING;
            }
            // nothing to do just now: look again in half a minute (tall grass nearby gives seeds if it has none)
            if (b.body.count(s -> s.getItem() == Items.WHEAT_SEEDS) == 0) {
                BlockPos grass = null;
                for (BlockPos q : BlockPos.getAllInBoxMutable(center.add(-12, -3, -12), center.add(12, 3, 12)))
                    if (w.getBlockState(q).getBlock() == Blocks.TALLGRASS) { grass = q.toImmutable(); break; }
                if (grass != null) return start(new Basic.Mine(grass));
            }
            return start(new Basic.Wait(600, "waiting for the wheat to grow"));
        }
    }
}
