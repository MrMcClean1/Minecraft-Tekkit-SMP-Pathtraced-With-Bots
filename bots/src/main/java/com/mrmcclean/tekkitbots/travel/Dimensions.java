package com.mrmcclean.tekkitbots.travel;

import com.mrmcclean.tekkitbots.BotConfig;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.world.DimensionType;
import net.minecraftforge.common.DimensionManager;

import java.util.Locale;

/**
 * Which dimension is which (by its registered name, so a changed ID in a mod's config still works), whether bots
 * may go there, and which portal blocks lead where.
 */
public final class Dimensions {
    private Dimensions() {}

    public enum Kind { OVERWORLD, NETHER, END, AETHER, TWILIGHT, OTHER }

    public static Kind kind(int dim) {
        if (dim == 0) return Kind.OVERWORLD;
        if (dim == -1) return Kind.NETHER;
        if (dim == 1) return Kind.END;
        String n = name(dim);
        if (n.contains("aether")) return Kind.AETHER;
        if (n.contains("twilight")) return Kind.TWILIGHT;
        return Kind.OTHER;
    }

    public static String name(int dim) {
        try {
            DimensionType t = DimensionManager.getProviderType(dim);
            return t == null ? "" : t.getName().toLowerCase(Locale.ROOT);
        } catch (Throwable e) { return ""; }
    }

    /** The ID of the first registered dimension of a kind, or null if the pack doesn't have one. */
    public static Integer find(Kind k) {
        switch (k) {
            case OVERWORLD: return 0;
            case NETHER: return -1;
            case END: return 1;
            default:
        }
        try {
            for (int id : DimensionManager.getStaticDimensionIDs()) if (kind(id) == k) return id;
        } catch (Throwable ignored) {}
        return null;
    }

    /** May bots be in this dimension at all (following or on their own)? */
    public static boolean allowed(int dim) {
        switch (kind(dim)) {
            case OVERWORLD: return true;
            case NETHER: return BotConfig.allowNether;
            case END: return BotConfig.allowEnd;
            case AETHER: return BotConfig.allowAether;
            case TWILIGHT: return BotConfig.allowTwilightForest;
            default: return BotConfig.allowOtherDimensions;
        }
    }

    /** May bots go there on their own (quests, materials), not just behind a player? */
    public static boolean canTravelTo(int dim) {
        if (!allowed(dim) || !BotConfig.travelOnOwn) return false;
        Kind k = kind(dim);
        if (k == Kind.OTHER && Rockets.isRocketDim(dim)) return true; // Galacticraft: by rocket (travel.Rockets), once it has one
        return k != Kind.OTHER; // anything else: only behind a player
    }

    public static String displayName(int dim) {
        switch (kind(dim)) {
            case OVERWORLD: return "the Overworld";
            case NETHER: return "the Nether";
            case END: return "the End";
            case AETHER: return "the Aether";
            case TWILIGHT: return "the Twilight Forest";
            default:
                String n = name(dim);
                return n.isEmpty() ? "dimension " + dim : n.replace('_', ' ');
        }
    }

    /** Where a portal block takes you from this dimension, or null if it isn't a portal. */
    public static Integer portalLeadsTo(IBlockState s, int fromDim) {
        Block b = s.getBlock();
        Kind here = kind(fromDim);
        if (b == Blocks.PORTAL) return here == Kind.NETHER ? 0 : here == Kind.OVERWORLD ? -1 : null;
        if (b == Blocks.END_PORTAL) return here == Kind.END ? 0 : here == Kind.OVERWORLD ? 1 : null;
        String id = String.valueOf(b.getRegistryName());
        if (id.equals("aether_legacy:aether_portal")) return here == Kind.AETHER ? 0 : here == Kind.OVERWORLD ? find(Kind.AETHER) : null;
        if (id.equals("twilightforest:twilight_portal")) return here == Kind.TWILIGHT ? 0 : here == Kind.OVERWORLD ? find(Kind.TWILIGHT) : null;
        return null;
    }

    /** The first registered dimension whose name has this word (Galacticraft's planets), or null. */
    public static Integer byName(String part) {
        try { for (int id : DimensionManager.getStaticDimensionIDs()) if (name(id).contains(part)) return id; } catch (Throwable ignored) {}
        return null;
    }

    /** The dimension a mod's natural blocks are found in, when it's not the Overworld (for gathering). */
    public static Integer homeOf(IBlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.NETHERRACK || b == Blocks.SOUL_SAND || b == Blocks.GLOWSTONE || b == Blocks.QUARTZ_ORE || b == Blocks.MAGMA || b == Blocks.NETHER_WART) return -1;
        if (b == Blocks.END_STONE || b == Blocks.CHORUS_PLANT || b == Blocks.CHORUS_FLOWER) return 1;
        String ns = b.getRegistryName() == null ? "" : b.getRegistryName().getNamespace();
        if (ns.equals("aether_legacy")) return find(Kind.AETHER);
        if (ns.equals("twilightforest")) return find(Kind.TWILIGHT);
        // Galacticraft: the Moon's and Mars's own blocks (meteoric iron, desh...), reached by rocket
        String path = b.getRegistryName() == null ? "" : b.getRegistryName().getPath();
        if (ns.equals("galacticraftcore") && path.contains("moon")) return byName("moon");
        if (ns.equals("galacticraftplanets") && path.startsWith("mars")) return byName("mars");
        if (ns.equals("galacticraftplanets") && path.contains("asteroid")) return byName("asteroid");
        if (ns.equals("galacticraftplanets") && path.contains("venus")) return byName("venus");
        return null;
    }
}
