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
    private boolean armed, started, chained;

    public static void install() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(INSTANCE);
        // in the pack's full quick test the path tracer's part comes next: back to the title screen instead of closing
        TekkitBots.clientQuit = () -> {
            Minecraft m = Minecraft.getMinecraft();
            if (!INSTANCE.chained || !net.minecraftforge.fml.common.Loader.isModLoaded("tekkitpt")) { m.shutdown(); return; }
            m.addScheduledTask(() -> {
                if (m.world != null) {
                    // the bot test stops the server first: then its end of the connection is gone, and saying goodbye
                    // waited forever for the channel to close (the game froze before the path tracer's part)
                    net.minecraft.server.integrated.IntegratedServer s = m.getIntegratedServer();
                    if (s == null || s.isServerRunning()) m.world.sendQuittingDisconnectingPacket();
                    m.loadWorld(null);
                }
                m.displayGuiScreen(new net.minecraft.client.gui.GuiMainMenu());
                System.setProperty("tekkitsmp.test.botsDone", "true");
            });
        };
        BotTest.companionFps = Minecraft::getDebugFPS;
        Minecraft mc = Minecraft.getMinecraft();
        BotTest.clientOpenBook = json -> mc.addScheduledTask(() -> { if (mc.currentScreen != null) mc.displayGuiScreen(null); com.mrmcclean.tekkitbots.client.GuiQuestBook.show(json); });
        BotTest.clientBookOpen = () -> mc.currentScreen instanceof com.mrmcclean.tekkitbots.client.GuiQuestBook;
        BotTest.clientScreenshot = f -> mc.addScheduledTask(() -> {
            try { javax.imageio.ImageIO.write(net.minecraft.util.ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer()), "png", f); }
            catch (Throwable t) { TekkitBots.LOG.warn("screenshot failed", t); }
        });
        BotTest.clientClose = () -> mc.addScheduledTask(() -> { if (mc.currentScreen instanceof com.mrmcclean.tekkitbots.client.GuiQuestBook || mc.currentScreen instanceof com.mrmcclean.tekkitbots.client.GuiBotMenu) mc.displayGuiScreen(null); });
        BotTest.clientOpenMenu = com.mrmcclean.tekkitbots.client.GuiBotMenu::openForTest;
        BotTest.clientMenuShown = com.mrmcclean.tekkitbots.client.GuiBotMenu::shownForTest;
        arm();
    }

    public static void arm() {
        Minecraft mc = Minecraft.getMinecraft();
        String prop = System.getProperty("tekkitbots.test", "");
        File run = new File(new File(mc.gameDir, "tekkitbots-test"), "run");
        // the pack's full quick test (-Dtekkitsmp.test=quick or the file .minecraft/tekkitsmp-test/run): the bots go
        // first (Beta Survival checks itself when their world starts), then the path tracer's part, which closes the game
        File all = new File(new File(mc.gameDir, "tekkitsmp-test"), "run");
        if (!System.getProperty("tekkitsmp.test", "").isEmpty() || all.isFile()) {
            if (System.getProperty("tekkitsmp.test", "").isEmpty()) System.setProperty("tekkitsmp.test", "quick");
            if (prop.isEmpty()) { prop = "quick"; System.setProperty("tekkitbots.test", "quick"); }
            System.setProperty("betasurvival.selftest", "true");
            INSTANCE.chained = true;
        }
        if (!prop.isEmpty() && !prop.equals("false") && run.isFile()) { // chained, with a run file naming the sections ("only=machines")
            try {
                String mode = new String(java.nio.file.Files.readAllBytes(run.toPath())).trim();
                int o = mode.indexOf("only=");
                if (o >= 0) System.setProperty("tekkitbots.test.only", mode.substring(o + 5).trim());
            } catch (Exception ignored) {}
            if (!run.delete()) run.renameTo(new File(run.getParentFile(), "run-" + System.currentTimeMillis() + ".used"));
        }
        if (!prop.isEmpty() && !prop.equals("false")) INSTANCE.armed = true;
        else if (run.isFile()) {
            INSTANCE.armed = true;
            try {
                String mode = new String(java.nio.file.Files.readAllBytes(run.toPath())).trim();
                int o = mode.indexOf("only=");
                if (o >= 0) { System.setProperty("tekkitbots.test.only", mode.substring(o + 5).trim()); mode = mode.substring(0, o).trim(); }
                if (!mode.isEmpty()) System.setProperty("tekkitbots.test", mode);
                else System.setProperty("tekkitbots.test", "quick");
            } catch (Exception ignored) {}
            if (!run.delete()) run.renameTo(new File(run.getParentFile(), "run-" + System.currentTimeMillis() + ".used"));
        }
        if (INSTANCE.armed) TekkitBots.LOG.info("Bot test armed: it starts at the title screen");
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END && started) quiet(Minecraft.getMinecraft());
        if (e.phase != TickEvent.Phase.END || !armed || started) return;
        Minecraft mc = Minecraft.getMinecraft();
        GuiScreen s = mc.currentScreen;
        if (s == null || !(s.getClass().getSimpleName().contains("MainMenu") || s.getClass().getName().contains("custommainmenu"))) return;
        started = true;
        if (chained) { File all = new File(new File(mc.gameDir, "tekkitsmp-test"), "run"); if (all.isFile() && !all.delete()) all.renameTo(new File(all.getParentFile(), "run-" + System.currentTimeMillis() + ".used")); }
        mc.gameSettings.pauseOnLostFocus = false;
        BotTest.deleteDir(new File(new File(mc.gameDir, "saves"), WORLD));
        WorldSettings ws = new WorldSettings(20251026L, GameType.SURVIVAL, true, false, WorldType.DEFAULT);
        ws.enableCommands();
        System.setProperty("tekkitbots.test.world", WORLD);
        mc.launchIntegratedServer(WORLD, WORLD, ws);
    }

    private boolean muted;
    private int quietTicks;

    /**
     * The test runs silent: the sound engine's master volume (not the saved settings, so nothing is ever saved muted)
     * at about -80 dB while it runs, every 2 seconds as the engine resets it when it restarts; back after.
     */
    private void quiet(Minecraft mc) {
        boolean on = BotTest.running();
        if (!on && !muted || on && ++quietTicks % 40 != 1) return;
        muted = on;
        try {
            if (mc.getSoundHandler() != null) mc.getSoundHandler().setSoundLevel(net.minecraft.util.SoundCategory.MASTER,
                    on ? 1e-4f : mc.gameSettings.getSoundLevel(net.minecraft.util.SoundCategory.MASTER));
        } catch (Throwable ignored) {}
    }
}
