package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.faction.Rollback;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

import java.lang.reflect.Field;
import java.util.*;

/**
 * Safe, tree-verified timber for Tekkit bots. When enabled (BotConfig.timber and, if TreeCapitator is installed,
 * TreeCapitator's own enabled flag), chopping the bottom of a verified natural tree fells the rest of its trunk
 * and clears orphaned leaves. Verifies natural soil base, leaf canopy on top, zero adjacent built blocks, and
 * protection rules so houses, cabins, log walls, and player builds are never touched.
 */
public final class BotTimber {
    private BotTimber() {}

    private static final int MAX_LOGS = 128;
    private static final ThreadLocal<Boolean> FELLING = ThreadLocal.withInitial(() -> false);
    private static boolean tcChecked;
    private static Field tcEnabledField, tcNeedItemField;

    private static void initTreeCapitator() {
        if (tcChecked) return;
        tcChecked = true;
        try {
            Class<?> c = Class.forName("bspkrs.treecapitator.config.TCSettings");
            tcEnabledField = c.getField("enabled");
            tcNeedItemField = c.getField("needItem");
        } catch (Throwable ignored) {}
    }

    /** True if timber is allowed for bots right now (respects BotConfig.timber and TreeCapitator's global switch). */
    public static boolean enabled() {
        if (!BotConfig.timber) return false;
        initTreeCapitator();
        if (tcEnabledField != null) {
            try { if (!tcEnabledField.getBoolean(null)) return false; } catch (Throwable ignored) {}
        }
        return true;
    }

    private static boolean needsAxe() {
        initTreeCapitator();
        if (tcNeedItemField != null) {
            try { return tcNeedItemField.getBoolean(null); } catch (Throwable ignored) {}
        }
        return false;
    }

    private static boolean hasAxe(EntityPlayerMP p, IBlockState logState) {
        ItemStack held = p.getHeldItemMainhand();
        if (held.isEmpty()) return false;
        if (held.getItem() instanceof ItemAxe) return true;
        try {
            if (held.getItem().getToolClasses(held).contains("axe")) return true;
            return held.getDestroySpeed(logState) > 1.5f;
        } catch (Throwable ignored) { return false; }
    }

    public static boolean isLog(World w, BlockPos pos, IBlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.AIR || b instanceof BlockPlanks) return false;
        if (b instanceof BlockLog || b.isWood(w, pos)) return true;
        try {
            ItemStack st = new ItemStack(b, 1, b.damageDropped(s));
            if (!st.isEmpty()) {
                for (int id : OreDictionary.getOreIDs(st)) {
                    String n = OreDictionary.getOreName(id);
                    if (n.equals("logWood") || n.equals("woodRubber")) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isLeaves(World w, BlockPos pos, IBlockState s) {
        Block b = s.getBlock();
        return s.getMaterial() == Material.LEAVES || b instanceof BlockLeaves || b.isLeaves(s, w, pos);
    }

    private static boolean isSoil(IBlockState s) {
        Block b = s.getBlock();
        Material m = s.getMaterial();
        if (b == Blocks.DIRT || b == Blocks.GRASS || b == Blocks.MYCELIUM || b == Blocks.FARMLAND || b == Blocks.SAND || b == Blocks.GRAVEL || b == Blocks.SOUL_SAND) return true;
        if (m == Material.GRASS || m == Material.GROUND) return true;
        String name = b.getRegistryName() == null ? "" : b.getRegistryName().getPath().toLowerCase(Locale.ROOT);
        return name.contains("dirt") || name.contains("grass") || name.contains("soil") || name.contains("moss") || name.contains("podzol");
    }

    private static boolean isBuiltBlock(World w, BlockPos pos, IBlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.AIR || b == Blocks.SNOW_LAYER || isLeaves(w, pos, s) || isLog(w, pos, s)) return false;
        if (b instanceof BlockPlanks || b instanceof BlockDoor || b instanceof BlockTorch || b instanceof BlockChest
                || b instanceof BlockFurnace || b instanceof BlockGlass || b instanceof BlockStainedGlass
                || b instanceof BlockFence || b instanceof BlockFenceGate || b instanceof BlockWall
                || b instanceof BlockStairs || b instanceof BlockSlab || b instanceof BlockBed
                || b instanceof BlockWorkbench || b instanceof BlockTrapDoor || b instanceof BlockLadder
                || b instanceof BlockSign || b instanceof BlockPane
                || b == Blocks.COBBLESTONE || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.BRICK_BLOCK
                || b == Blocks.STONEBRICK || b == Blocks.WOOL || b == Blocks.BOOKSHELF) return true;
        return w.getTileEntity(pos) != null;
    }

    /** Called after a bot breaks a block. Fells the rest of a verified natural tree if timber is enabled. */
    public static void afterBreak(Bot bot, World w, BlockPos start, IBlockState brokenState) {
        if (FELLING.get() || w.isRemote || !enabled() || !BotConfig.allowBreak) return;
        if (!isLog(w, start, brokenState)) return;
        EntityPlayerMP p = bot.entity;
        if (p == null) return;
        if (needsAxe() && !hasAxe(p, brokenState)) return;

        Block logBlock = brokenState.getBlock();
        // Rule 1: trunk base must rest on natural tree soil (not planks, cobble, or house foundations)
        BlockPos base = start;
        for (int i = 0; i < 4; i++) {
            BlockPos down = base.down();
            if (w.getBlockState(down).getBlock() == logBlock) base = down;
            else break;
        }
        if (!isSoil(w.getBlockState(base.down()))) return;

        // Rule 2: BFS connected logs of the same block upward from start, checking bounds, protection, built blocks, and leaves
        List<BlockPos> logs = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start.toLong());
        int leafCount = 0;
        int maxLogY = start.getY();
        int maxLeafY = Integer.MIN_VALUE;

        while (!queue.isEmpty()) {
            BlockPos c = queue.poll();
            // check 6 cardinal neighbours for built blocks (houses/cabins/walls)
            for (EnumFacing f : EnumFacing.values()) {
                BlockPos nb = c.offset(f);
                IBlockState ns = w.getBlockState(nb);
                if (isBuiltBlock(w, nb, ns)) return; // touching a structure: not a natural tree
            }
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = 0; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = c.add(dx, dy, dz);
                        if (n.getY() < start.getY() || n.getY() > start.getY() + 32 || Math.abs(n.getX() - start.getX()) > 8 || Math.abs(n.getZ() - start.getZ()) > 8) continue;
                        if (!seen.add(n.toLong())) continue;
                        IBlockState ns = w.getBlockState(n);
                        if (ns.getBlock() == logBlock) {
                            if (logs.size() >= MAX_LOGS || !Protection.canBotBreak(bot, n)) return;
                            logs.add(n);
                            queue.add(n);
                            if (n.getY() > maxLogY) maxLogY = n.getY();
                        } else if (isLeaves(w, n, ns)) {
                            leafCount++;
                            if (n.getY() > maxLeafY) maxLeafY = n.getY();
                        }
                    }
        }
        // Rule 3: real tree must have a leaf canopy (>= 6 leaves and at least one at or above the top log)
        if (logs.isEmpty() || leafCount < 6 || maxLeafY < maxLogY) return;

        FELLING.set(true);
        try {
            for (BlockPos lp : logs) {
                if (needsAxe() && !hasAxe(p, brokenState)) break;
                IBlockState ls = w.getBlockState(lp);
                if (ls.getBlock() != logBlock || !Protection.canBotBreak(bot, lp)) continue;
                Rollback.get().record(bot, w, lp);
                ItemStack held = p.getHeldItemMainhand();
                w.setBlockToAir(lp);
                ls.getBlock().harvestBlock(w, p, lp, ls, null, held.copy());
                if (!held.isEmpty() && held.isItemStackDamageable()) {
                    held.damageItem(1, p);
                }
            }
            dropOrphanLeaves(w, logs);
        } finally {
            FELLING.set(false);
        }
    }

    private static void dropOrphanLeaves(World w, List<BlockPos> logs) {
        Set<Long> checked = new HashSet<>();
        for (BlockPos l : logs) {
            for (int dx = -4; dx <= 4; dx++) for (int dy = -2; dy <= 4; dy++) for (int dz = -4; dz <= 4; dz++) {
                BlockPos p = l.add(dx, dy, dz);
                if (p.getY() < 1 || p.getY() > 254 || !checked.add(p.toLong())) continue;
                IBlockState s = w.getBlockState(p);
                if (!isLeaves(w, p, s) || logNear(w, p)) continue;
                w.setBlockToAir(p);
                s.getBlock().dropBlockAsItem(w, p, s, 0);
            }
        }
    }

    private static boolean logNear(World w, BlockPos p) {
        for (int dx = -4; dx <= 4; dx++) for (int dy = -4; dy <= 4; dy++) for (int dz = -4; dz <= 4; dz++) {
            BlockPos c = p.add(dx, dy, dz);
            if (isLog(w, c, w.getBlockState(c))) return true;
        }
        return false;
    }
}
