package com.mrmcclean.tekkitbots.nav;

import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * What a block means to someone walking: can you stand in it, on it, is it dangerous, how long to break it. Reads
 * only loaded chunks (an unloaded block counts as solid and unbreakable, so paths stay inside what's loaded).
 */
public final class Terrain {
    private Terrain() {}

    public static IBlockState state(World w, BlockPos p) {
        if (p.getY() < 0 || p.getY() > 255) return Blocks.AIR.getDefaultState();
        if (!w.isBlockLoaded(p)) return Blocks.BEDROCK.getDefaultState();
        return w.getBlockState(p);
    }

    public static boolean loaded(World w, BlockPos p) { return w.isBlockLoaded(p); }

    /** Lava, fire, cactus, magma, sweet berry style hazards: never stand in or on them. */
    public static boolean dangerous(IBlockState s) {
        Block b = s.getBlock();
        Material m = s.getMaterial();
        return m == Material.LAVA || m == Material.FIRE || b instanceof BlockCactus || b == Blocks.MAGMA
                || b instanceof BlockWeb || b == Blocks.PORTAL || b == Blocks.END_PORTAL;
    }

    public static boolean water(IBlockState s) { return s.getMaterial() == Material.WATER; }
    public static boolean liquid(IBlockState s) { return s.getMaterial().isLiquid(); }

    /** Open doors and gates count, closed wooden ones too (the bot opens them). */
    public static boolean door(IBlockState s) {
        Block b = s.getBlock();
        return (b instanceof BlockDoor && s.getMaterial() == Material.WOOD) || b instanceof BlockFenceGate || b instanceof BlockTrapDoor && s.getMaterial() == Material.WOOD;
    }

    /** A body can be in this block (air, plants, water, an open or wooden door, a torch...). */
    public static boolean passable(World w, BlockPos p) {
        IBlockState s = state(w, p);
        if (s.getMaterial() == Material.AIR) return true;
        if (dangerous(s)) return false;
        if (water(s)) return true;
        if (s.getBlock() instanceof BlockDoor) return s.getMaterial() == Material.WOOD;
        if (s.getBlock() instanceof BlockFenceGate) return true;
        if (s.getBlock() instanceof BlockTrapDoor) return false; // can block the head either way
        try {
            AxisAlignedBB bb = s.getCollisionBoundingBox(w, p);
            return bb == null || bb == Block.NULL_AABB || (bb.maxY - bb.minY) < 0.2 && bb.maxY <= 0.2; // carpet, snow layer
        } catch (Throwable e) {
            return false;
        }
    }

    /** Something to stand on: the top of this block's collision box is high enough up. */
    public static boolean floor(World w, BlockPos p) {
        IBlockState s = state(w, p);
        if (s.getMaterial() == Material.AIR || liquid(s) || dangerous(s)) return false;
        if (s.getBlock() instanceof BlockFence || s.getBlock() instanceof BlockWall || s.getBlock() instanceof BlockFenceGate) return false; // 1.5 high
        try {
            AxisAlignedBB bb = s.getCollisionBoundingBox(w, p);
            return bb != null && bb != Block.NULL_AABB && bb.maxY >= 0.5;
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean ladder(World w, BlockPos p) {
        IBlockState s = state(w, p);
        try { return s.getBlock().isLadder(s, w, p, null); } catch (Throwable e) { return false; }
    }

    /** Somewhere the bot could stand with its feet at p. */
    public static boolean standable(World w, BlockPos p) {
        if (!passable(w, p) || !passable(w, p.up())) return false;
        IBlockState below = state(w, p.down());
        if (dangerous(below)) return false;
        return floor(w, p.down()) || water(state(w, p)) || ladder(w, p);
    }

    /** Ticks a block takes to break with the best of what's to hand, or -1 if it can't (bedrock, liquids, unloaded). */
    public static float breakTicks(World w, BlockPos p, IBlockState s, float relativeHardness) {
        if (s.getMaterial() == Material.AIR) return 0;
        if (liquid(s) || !loaded(w, p)) return -1;
        float h;
        try { h = s.getBlockHardness(w, p); } catch (Throwable e) { return -1; }
        if (h < 0) return -1;
        if (relativeHardness <= 0) return -1;
        return Math.min(2000f, 1f / relativeHardness);
    }

    /** Breaking this would let lava or water in, or drop sand on us. */
    public static boolean riskyToBreak(World w, BlockPos p) {
        for (net.minecraft.util.EnumFacing f : net.minecraft.util.EnumFacing.values()) {
            if (f == net.minecraft.util.EnumFacing.DOWN) continue;
            IBlockState n = state(w, p.offset(f));
            if (n.getMaterial() == Material.LAVA) return true;
            if (f == net.minecraft.util.EnumFacing.UP && n.getBlock() instanceof BlockFalling) return true;
        }
        return false;
    }
}
