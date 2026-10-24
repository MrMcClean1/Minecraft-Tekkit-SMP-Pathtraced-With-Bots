package com.mrmcclean.betapt.test;

import com.mrmcclean.betapt.BetaPT;
import com.mrmcclean.betapt.render.PathTracer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * -Dtekkitpt.test=true: makes a flat test world, builds a row of blocks, and saves the same view traced and with
 * Minecraft's own renderer (.minecraft/screenshots/tekkitpt-traced.png, -vanilla.png), then quits.
 */
public final class QuickTest {
    public static final boolean ON = Boolean.getBoolean("tekkitpt.test");
    private int state, ticks;

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        if (state == 0 && mc.currentScreen != null && (mc.currentScreen.getClass().getSimpleName().contains("MainMenu") || mc.currentScreen.getClass().getName().contains("custommainmenu"))) {
            state = 1;
            WorldSettings s = new WorldSettings(4242L, GameType.CREATIVE, false, false, WorldType.FLAT);
            mc.launchIntegratedServer("tekkitpt-test", "tekkitpt-test", s);
        } else if (state == 1 && mc.player != null && mc.world != null) {
            if (++ticks < 40) return;
            state = 2; ticks = 0;
            MinecraftServer sv = mc.getIntegratedServer();
            sv.addScheduledTask(() -> {
                String[] c = {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set 4000", "weather clear", "kill @e[type=!player]"};
                for (String x : c) sv.getCommandManager().executeCommand(sv, x);
                net.minecraft.entity.player.EntityPlayerMP pl = sv.getPlayerList().getPlayers().get(0);
                int bx = (int) Math.floor(pl.posX), by = (int) Math.floor(pl.posY), bz = (int) Math.floor(pl.posZ);
                java.util.function.Function<String, String> at = cmd -> { String[] w = cmd.split(" "); w[1] = String.valueOf(bx + Integer.parseInt(w[1])); w[2] = String.valueOf(by - 4 + Integer.parseInt(w[2])); w[3] = String.valueOf(bz + Integer.parseInt(w[3])); if (w[0].equals("fill")) { w[4] = String.valueOf(bx + Integer.parseInt(w[4])); w[5] = String.valueOf(by - 4 + Integer.parseInt(w[5])); w[6] = String.valueOf(bz + Integer.parseInt(w[6])); } return String.join(" ", w); };
                String[] b1 = {"stone", "cobblestone", "planks", "log", "leaves", "grass", "gold_ore", "glass", "diamond_block", "wool 14", "brick_block", "sand"};
                for (int i = 0; i < b1.length; i++) {
                    sv.getCommandManager().executeCommand(sv, at.apply("setblock " + (i - 6) + " 4 8 " + b1[i]));
                    sv.getCommandManager().executeCommand(sv, at.apply("setblock " + (i - 6) + " 5 9 " + b1[(i + 3) % b1.length]));
                }
                String[] near = {"setblock -3 4 5 chest 2", "setblock -1 4 5 crafting_table", "setblock 0 4 5 furnace 2", "setblock 1 4 5 red_flower",
                        "setblock 2 4 5 tallgrass 1", "setblock 3 4 5 torch", "setblock 4 4 5 oak_stairs", "setblock 5 4 5 stone_slab", "setblock -5 4 5 fence",
                        "setblock -6 4 5 glowstone",  "fill -6 3 11 6 3 13 water", "setblock 6 4 6 lava"};
                for (String x : near) sv.getCommandManager().executeCommand(sv, at.apply(x));
                // a modded fluid (BuildCraft's oil in Tekkit), placed through the fluid registry
                for (String fn : new String[]{"oil", "crude_oil", "oil_heat_0"}) {
                    net.minecraftforge.fluids.Fluid fl = net.minecraftforge.fluids.FluidRegistry.getFluid(fn);
                    if (fl == null || fl.getBlock() == null) continue;
                    for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++)
                        pl.world.setBlockState(new net.minecraft.util.math.BlockPos(bx - 3 + dx, by, bz + 3 + dz), fl.getBlock().getDefaultState());
                    BetaPT.LOGGER.info("QUICKTEST placed fluid {} ({})", fn, fl.getBlock().getRegistryName());
                    break;
                }
                pl.connection.setPlayerLocation(bx + 0.5, by + 1, bz + 0.5, 0f, 20f);
            });
        } else if (state == 2 && ++ticks == 200) {
            mc.displayGuiScreen(null);
            PathTracer.INSTANCE.enabled = true;
            state = 3;
        } else if (state == 4 && ++ticks == 30) {
            PathTracer.INSTANCE.enabled = false;
            state = 5;
        } else if (state == 6 && ++ticks == 20) {
            mc.shutdown();
        }
        if (state >= 2 && mc.currentScreen != null && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiChat)) mc.displayGuiScreen(null);
    }

    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (state == 3 || state == 5) {
            String name = state == 3 ? "tekkitpt-traced.png" : "tekkitpt-vanilla.png";
            ScreenShotHelper.saveScreenshot(mc.gameDir, name, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            BetaPT.LOGGER.info("QUICKTEST shot {} (tracer {}, broken {})", name, PathTracer.INSTANCE.enabled, PathTracer.INSTANCE.broken);
            state++; ticks = 0;
        }
    }
}
