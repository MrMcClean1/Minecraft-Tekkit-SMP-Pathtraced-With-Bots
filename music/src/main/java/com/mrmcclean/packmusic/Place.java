package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;

import java.util.Locale;

/**
 * Where you are, for the music: each has its own playlist. The defaults mix classic Minecraft and Aether music:
 * the title screen plays the menu tracks and the calm overworld ones, the overworld plays Minecraft's game tracks
 * and the Aether's, the Aether plays its own and Minecraft's calm ones, and so on.
 */
public enum Place {
    TITLE("Title screen"), OVERWORLD("Overworld"), CREATIVE("Creative"), UNDERWATER("Underwater"),
    NETHER("Nether"), END("The End"), AETHER("Aether"), TWILIGHT("Twilight Forest"), OTHER("Other dimensions"), CREDITS("Credits");

    public final String label;
    Place(String l) { label = l; }

    public static Place now(Minecraft mc) {
        if (mc.world == null || mc.player == null) return TITLE;
        if (mc.currentScreen instanceof net.minecraft.client.gui.GuiWinGame) return CREDITS;
        EntityPlayer p = mc.player;
        String dim;
        try { dim = mc.world.provider.getDimensionType().getName().toLowerCase(Locale.ROOT); } catch (Throwable e) { dim = ""; }
        int id = mc.world.provider.getDimension();
        if (id == -1) return NETHER;
        if (id == 1) return END;
        if (dim.contains("aether")) return AETHER;
        if (dim.contains("twilight")) return TWILIGHT;
        if (id != 0 && !mc.world.provider.isSurfaceWorld()) return OTHER;
        if (p.isInWater() && p.isInsideOfMaterial(net.minecraft.block.material.Material.WATER)) return UNDERWATER;
        if (p.capabilities.isCreativeMode) return CREATIVE;
        return OVERWORLD;
    }

    /** Does this track play here unless switched off? */
    public boolean suits(Track t) {
        String g = t.group.toLowerCase(Locale.ROOT), id = t.id.toLowerCase(Locale.ROOT);
        boolean mcGame = g.equals("minecraft:music.game"), mcMenu = g.equals("minecraft:music.menu");
        boolean classic = mcGame && (id.contains("calm") || id.contains("hal") || id.contains("nuance") || id.contains("piano"));
        boolean aether = id.startsWith("aether_legacy:") || id.startsWith("aether:");
        boolean aetherGame = aether && id.contains("music/aether");
        boolean aetherMenu = aether && id.contains("music/menu");
        switch (this) {
            case TITLE: return mcMenu || classic || aetherMenu;
            case OVERWORLD: return mcGame || aetherGame;
            case CREATIVE: return g.equals("minecraft:music.creative") || mcGame || aetherGame;
            case UNDERWATER: return mcGame || aetherGame;
            case NETHER: return g.equals("minecraft:music.nether");
            case END: return g.equals("minecraft:music.end") || g.equals("minecraft:music.dragon");
            case AETHER: return aetherGame || classic;
            case TWILIGHT: return id.startsWith("twilightforest:") || classic;
            case CREDITS: return g.equals("minecraft:music.credits");
            default: return mcGame;
        }
    }
}
