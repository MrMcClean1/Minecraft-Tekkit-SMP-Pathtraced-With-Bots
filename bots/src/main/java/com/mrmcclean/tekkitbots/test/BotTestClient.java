package com.mrmcclean.tekkitbots.test;

import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;

/**
 * Single player only: when the bot test is asked for at start-up (-Dtekkitbots.test=quick|full, or a file
 * .minecraft/tekkitbots-test/run), makes a fresh survival world at the title screen; BotTest takes it from there.
 */
public final class BotTestClient {
    public static final BotTestClient INSTANCE = new BotTestClient();
    public static final String WORLD = "TekkitBotsTest";
    private boolean armed, started;

    public static void install() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(INSTANCE);
        TekkitBots.clientQuit = () -> Minecraft.getMinecraft().shutdown();
        Minecraft mc = Minecraft.getMinecraft();
        BotTest.clientOpenBook = json -> mc.addScheduledTask(() -> { if (mc.currentScreen != null) mc.displayGuiScreen(null); com.mrmcclean.tekkitbots.client.GuiQuestBook.show(json); });
        BotTest.clientBookOpen = () -> mc.currentScreen instanceof com.mrmcclean.tekkitbots.client.GuiQuestBook;
        BotTest.clientScreenshot = f -> mc.addScheduledTask(() -> {
            try { javax.imageio.ImageIO.write(net.minecraft.util.ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer()), "png", f); }
            catch (Throwable t) { TekkitBots.LOG.warn("screenshot failed", t); }
        });
        BotTest.clientClose = () -> mc.addScheduledTask(() -> { if (mc.currentScreen instanceof com.mrmcclean.tekkitbots.client.GuiQuestBook) mc.displayGuiScreen(null); });
        arm();
    }

    public static void arm() {
        Minecraft mc = Minecraft.getMinecraft();
        String prop = System.getProperty("tekkitbots.test", "");
        File run = new File(new File(mc.gameDir, "tekkitbots-test"), "run");
        if (!prop.isEmpty() && !prop.equals("false")) INSTANCE.armed = true;
        else if (run.isFile()) {
            INSTANCE.armed = true;
            try {
                String mode = new String(java.nio.file.Files.readAllBytes(run.toPath())).trim();
                if (!mode.isEmpty()) System.setProperty("tekkitbots.test", mode);
                else System.setProperty("tekkitbots.test", "quick");
            } catch (Exception ignored) {}
            if (!run.delete()) run.renameTo(new File(run.getParentFile(), "run-" + System.currentTimeMillis() + ".used"));
        }
        if (INSTANCE.armed) TekkitBots.LOG.info("Bot test armed: it starts at the title screen");
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !armed || started) return;
        Minecraft mc = Minecraft.getMinecraft();
        GuiScreen s = mc.currentScreen;
        if (s == null || !(s.getClass().getSimpleName().contains("MainMenu") || s.getClass().getName().contains("custommainmenu"))) return;
        started = true;
        mc.gameSettings.pauseOnLostFocus = false;
        BotTest.deleteDir(new File(new File(mc.gameDir, "saves"), WORLD));
        WorldSettings ws = new WorldSettings(20251026L, GameType.SURVIVAL, true, false, WorldType.DEFAULT);
        ws.enableCommands();
        System.setProperty("tekkitbots.test.world", WORLD);
        mc.launchIntegratedServer(WORLD, WORLD, ws);
    }
}
