package com.mrmcclean.betapt.test;

import com.mrmcclean.betapt.BetaPT;
import com.mrmcclean.betapt.config.BetaPTConfig;
import com.mrmcclean.betapt.render.BlockTable;
import com.mrmcclean.betapt.render.Camera;
import com.mrmcclean.betapt.render.EntityCapture;
import com.mrmcclean.betapt.render.PathTracer;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

/**
 * The pack test, like the Beta modpack's: in its own flat creative world it checks everything the path tracer
 * touches, each part with Minecraft's renderer and the tracer, and writes a report with pictures.
 *
 *  - start-up: OpenGL 4.3, the texture grid, the block table, the hooks (mixins) in place
 *  - block gallery: every mod's blocks on a floor high in the sky, a page of 60 at a time, each block's colour in the
 *    traced picture compared with Minecraft's own; missing, purple ("no texture") and wrong-coloured ones flagged
 *  - fluids: every fluid that has a block, the same way
 *  - lights: the light-giving blocks at midnight: flagged when the traced floor beside one stays dark
 *  - mobs and tile entities: vanilla and modded mobs, chests, signs and modded machines: flagged when the tracer
 *    recorded no model boxes for one (Minecraft then draws it untraced)
 *  - menus: the Path Tracer and Effects pages and Video Settings at every GUI scale: buttons overlapping or off screen
 *  - keys: the tracer's keys against every other key binding
 *  - presets: each look preset renders
 *  - dimensions: the Nether, the End and each mod's dimension (Twilight Forest, the Aether, Galacticraft's Moon,
 *    Mars, Asteroids and Venus; the full test also every other one, space stations that exist included)
 *  - frame time in the overworld
 *
 * Start it: Options > Video Settings > Path Tracer... > Effects... > "Test at title screen" (Quick or Full), or an
 * empty file .minecraft/tekkitpt-test/run ("full" in it for the full test), or -Dtekkitpt.test=quick|full.
 * Quick: a few blocks per mod, a handful of mobs, four dimensions (about 3 minutes). Full: everything.
 * Results: .minecraft/tekkitpt-test/<date>_<time>/report.txt plus the pictures. The game closes when it's done.
 */
public final class PackTest {
    public static final PackTest INSTANCE = new PackTest();
    private PackTest() {}

    private static final String WORLD = "TekkitPTTest";
    private static final int COLS = 12, ROWS = 8, SPACING = 2, FLOOR_Y = 100;
    private boolean armed, quick = true, running, done;
    /** The test was armed when the game started (run file, -Dtekkitpt.test, the menu's test mode): only then is the live probe on. */
    public static boolean armedAtLaunch() { return INSTANCE.armed; }
    /**
     * A test armed at launch (or by the live probe's autostart) runs in the background until it's done: its window in a
     * corner behind the others (Backdrop), the mouse never grabbed, keys and clicks ignored (MinecraftMixin,
     * MouseHelperMixin, GuiScreenMixin), so other work goes on meanwhile and can't disturb it.
     */
    private boolean background;
    private int backTicks;
    public static boolean background() { return INSTANCE.background; }
    /** The live probe's world:<save> autostart: no test, but the same background mode (window, input, sound). */
    public static void backgroundOnly() {
        INSTANCE.background = true;
        Backdrop.apply();
    }
    private int state, ticks, settle;
    private final ArrayDeque<Runnable> steps = new ArrayDeque<>();
    private Runnable current;
    private final StringBuilder report = new StringBuilder();
    private int pass, fail, warn;
    private File dir;
    private long startNanos;
    /** A screenshot to take at the end of this frame: name, then what to do with it. */
    private String shotName;
    private java.util.function.Consumer<BufferedImage> shotThen;
    private double lockX, lockY, lockZ;
    private float lockYaw, lockPitch;
    private boolean locked;
    private int savedClouds = 2;

    /** Called once at start-up: is a test asked for? */
    public static void arm(Minecraft mc) {
        PackTest t = INSTANCE;
        String prop = System.getProperty("tekkitpt.test", "");
        File run = new File(new File(mc.gameDir, "tekkitpt-test"), "run");
        if (!prop.isEmpty() && !prop.equals("false")) { t.armed = true; mode(prop); }
        else if (run.isFile()) {
            t.armed = true;
            try {
                mode(new String(java.nio.file.Files.readAllBytes(run.toPath())).trim());
            } catch (Exception ignored) {}
            if (!run.delete()) run.renameTo(new File(run.getParentFile(), "run-" + System.currentTimeMillis() + ".used"));
        } else if (!System.getProperty("tekkitsmp.test", "").isEmpty() || new File(new File(mc.gameDir, "tekkitsmp-test"), "run").isFile()) {
            if (System.getProperty("tekkitsmp.test", "").isEmpty()) System.setProperty("tekkitsmp.test", "quick");
            t.armed = true; t.quick = true; // the pack's full quick test: after the bots' part
        } else if (BetaPTConfig.modtest) {
            t.armed = true;
            t.quick = BetaPTConfig.modtestQuick;
            if (BetaPTConfig.modtestOnce) BetaPTConfig.setTestMode(BetaPTConfig.TestMode.OFF);
        }
        if (t.armed) {
            BetaPT.LOGGER.info("Pack test armed ({}): it starts at the title screen, {}", t.quick ? "quick" : "full", foregroundRun ? "in front" : "in the background");
            if (!foregroundRun) { t.background = true; Backdrop.apply(); }
        }
    }

    /**
     * The run file's word (or -Dtekkitpt.test=): quick, full, vulkan (just the Vulkan check), rtx (the Vulkan check
     * and the NVIDIA extras), everything (the full test with the Vulkan tracer forced on, plus the NVIDIA extras).
     */
    /** The run file said "foreground": no background mode (window size, focus and input as normal). */
    private static boolean foregroundRun;

    private static void mode(String m) {
        m = m.trim().toLowerCase(Locale.ROOT);
        // "foreground" with the other words: a normal window in front (Minecraft draws every gallery block in time to compare)
        if (m.contains("foreground")) { foregroundRun = true; m = m.replace("foreground", "").replace(",", " ").trim().replaceAll("\\s+", ","); }
        PackTest t = INSTANCE;
        t.quick = !(m.equals("full") || m.equals("everything"));
        if (m.equals("vulkan")) System.setProperty("tekkitpt.test.only", "vulkan");
        if (m.equals("rtx")) System.setProperty("tekkitpt.test.only", "vulkan,rtx");
        // any other word(s): just those parts, e.g. "cables" or "power,cables"
        if (!m.isEmpty() && !Arrays.asList("quick", "full", "vulkan", "rtx", "everything").contains(m)) System.setProperty("tekkitpt.test.only", m);
        t.forceVulkan = m.equals("vulkan") || m.equals("rtx") || m.equals("everything");
        t.modeName = m.isEmpty() ? "quick" : m;
    }
    private boolean forceVulkan;
    private String modeName = "quick";

    public static boolean running() { return INSTANCE.running; }
    public static String part() { return INSTANCE.perfSection; }

    // ---- how far along: steps done against steps known (parts add their pages as they start, so it can step back a little)
    private int stepsDone, lastPct = -1;
    private long lastProgressWrite;
    private String lastText = "";

    /** The test on screen, top left: what it's doing and how far along, so it's clear the game should be left alone. */
    @SubscribeEvent
    public void overlay(net.minecraftforge.client.event.RenderGameOverlayEvent.Text e) {
        if (!armed || done) return;
        Minecraft mc = Minecraft.getMinecraft();
        String line = running ? "TEST RUNNING " + percent() + "%: " + lastText : state == 0 && !System.getProperty("tekkitsmp.test", "").isEmpty() && !Boolean.getBoolean("tekkitsmp.test.botsDone")
                ? "TEST RUNNING: bots part first, then the path tracer (" + (quick ? "quick" : "full") + ")" : "TEST ARMED (" + (quick ? "quick" : "full") + "): starts at the title screen";
        e.getLeft().add(0, "\u00a7e" + line);
        e.getLeft().add(1, "\u00a77Leave the game alone; it closes itself when done.");
    }

    public static int percent() { PackTest t = INSTANCE; int total = t.stepsDone + t.steps.size() + t.added.size(); return total == 0 ? 0 : Math.min(99, t.stepsDone * 100 / total); }
    private void progress(Minecraft mc) {
        stepsDone++;
        int pct = percent();
        long now = System.nanoTime();
        if (pct == lastPct && now - lastProgressWrite < 5_000_000_000L) return;
        lastPct = pct; lastProgressWrite = now;
        double el = (now - startNanos) / 1e9;
        String eta = pct >= 3 ? String.format(Locale.ROOT, ", about %.0f min left", el / pct * (100 - pct) / 60) : "";
        String text = String.format(Locale.ROOT, "Path tracer test %d%% - %s - %.0f min%s", pct, perfSection, el / 60, eta);
        lastText = text;
        try { org.lwjgl.opengl.Display.setTitle(text); } catch (Throwable ignored) {}
        File live = new File(mc.gameDir, "tekkitpt-live");
        if (LiveProbe.on() && live.isDirectory()) try { java.nio.file.Files.write(new File(live, "progress.txt").toPath(), (text + "\n").getBytes("UTF-8")); } catch (Exception ignored) {}
        if (pct % 10 == 0) BetaPT.LOGGER.info("PACKTEST progress: {}", text);
    }

    /** The Effects menu's Test button: arm now (the test starts at the title screen), not just on the next launch. */
    public static void armFromMenu(boolean full) {
        PackTest t = INSTANCE;
        if (t.running) return;
        t.armed = true; t.quick = !full; t.done = false; t.state = 0;
        BetaPT.LOGGER.info("Pack test armed from the menu ({}): it starts at the title screen", full ? "full" : "quick");
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.player != null) mc.player.sendMessage(new net.minecraft.util.text.TextComponentString("Path tracer test armed: it starts when you go back to the title screen (Save and Quit)."));
    }

    public static void disarm() { if (!INSTANCE.running) INSTANCE.armed = false; }

    /** The live probe's autostart: these parts (default the Vulkan check), then the game stays in the test world for commands. */
    public static void armForLive(String parts) {
        PackTest t = INSTANCE;
        if (t.armed || t.done) return;
        boolean all = parts.toLowerCase(Locale.ROOT).contains("full") || parts.toLowerCase(Locale.ROOT).contains("everything");
        String rest = parts.toLowerCase(Locale.ROOT).replace("everything", "").replace("full", "").replaceAll("^[ ,]+|[ ,]+$", "");
        System.setProperty("tekkitpt.test.only", all ? rest : parts.isEmpty() ? "vulkan" : parts);
        System.setProperty("tekkitpt.test.stay", "true");
        t.armed = true; t.quick = !all;
        BetaPT.LOGGER.info("Pack test armed by the live probe ({}): it starts at the title screen and stays in the world", parts.isEmpty() ? "vulkan" : parts);
        t.background = true;
        Backdrop.apply();
    }

    // ------------------------------------------------------------------ the driver

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if ((background || armed && !done) && ++backTicks % 40 == 0) { // every 2 seconds: silent (in front too), and behind the other windows
            if (background) Backdrop.keepBack();
            mute(mc, true);
        }
        if (!armed || done) return;
        mc.gameSettings.pauseOnLostFocus = false;
        if (state == 0) {
            GuiScreen s = mc.currentScreen;
            if (s == null || !(s.getClass().getSimpleName().contains("MainMenu") || s.getClass().getName().contains("custommainmenu"))) return;
            // the pack's full quick test: the bots' part goes first, then this one
            if (!System.getProperty("tekkitsmp.test", "").isEmpty() && net.minecraftforge.fml.common.Loader.isModLoaded("tekkitbots") && !Boolean.getBoolean("tekkitsmp.test.botsDone")) return;
            state = 1;
            if (background) Backdrop.keepBack(); // the test size again, if the loader maximized the window meanwhile
            running = true;
            startNanos = System.nanoTime();
            String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date());
            dir = new File(new File(mc.gameDir, "tekkitpt-test"), stamp);
            dir.mkdirs();
            exitHook(mc);
            line("Tekkit Path Tracer pack test (" + modeName + (quick ? ", quick" : ", full") + (forceVulkan ? ", Vulkan forced on" : "") + "), " + stamp);
            if (forceVulkan) { PathTracer.INSTANCE.hardwareRt = true; com.mrmcclean.betapt.render.VkBridge.retryAfterFailure(); }
            line("Tracer " + BetaPT.version + ", window " + mc.displayWidth + "x" + mc.displayHeight);
            deleteDir(new File(new File(mc.gameDir, "saves"), WORLD));
            WorldSettings ws = new WorldSettings(20251025L, GameType.CREATIVE, false, false, WorldType.FLAT);
            ws.enableCommands();
            mc.launchIntegratedServer(WORLD, WORLD, ws);
            return;
        }
        if (state == 1) {
            if (mc.player == null || mc.world == null || mc.getIntegratedServer() == null) return;
            if (++ticks < 60) return;
            state = 2;
            mc.gameSettings.hideGUI = true;
            savedClouds = mc.gameSettings.clouds;
            mc.gameSettings.clouds = 0; // clouds would sit between the camera and the floors high up
            buildSteps(mc);
        }
        if (state == 2) {
            if (mc.currentScreen != null && !(mc.currentScreen instanceof com.mrmcclean.betapt.gui.PathTracerOptionsScreen)
                    && !(mc.currentScreen instanceof com.mrmcclean.betapt.gui.EffectsScreen)
                    && !(mc.currentScreen instanceof com.mrmcclean.betapt.gui.PhotoScreen)
                    && !(mc.currentScreen instanceof com.mrmcclean.betapt.gui.TimeLapseScreen)
                    && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiVideoSettings)
                    && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiOptions)) mc.displayGuiScreen(null); // the menus part opens these itself
            if (locked && mc.player != null) {
                mc.player.setPositionAndRotation(lockX, lockY, lockZ, lockYaw, lockPitch);
                mc.player.prevRotationYaw = lockYaw; mc.player.prevRotationPitch = lockPitch;
                mc.player.motionX = mc.player.motionY = mc.player.motionZ = 0;
                mc.player.capabilities.isFlying = true;
            }
            if (until != null) {
                if (until.getAsBoolean() || --untilTicks <= 0) until = null;
                else return;
            }
            if (settle > 0 || shotName != null) return;
            current = steps.poll();
            if (current == null) { finish(mc); return; }
            progress(mc);
            inStep = true;
            try { current.run(); }
            catch (Throwable t) { fail("step crashed", t.toString()); BetaPT.LOGGER.error("Pack test step failed", t); }
            finally {
                inStep = false;
                // steps a step added run next, in the order it added them, before the rest of the queue
                for (int i = added.size() - 1; i >= 0; i--) steps.addFirst(added.get(i));
                added.clear();
            }
        }
    }

    /** Settling counts rendered frames (the denoiser and exposure need a few after a change). */
    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END || state != 2) return;
        perfSample();
        accSample();
        if (settle > 0) { settle--; return; }
        if (shotName != null) {
            Minecraft mc = Minecraft.getMinecraft();
            BufferedImage img = ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            // a copy goes to disk: the check below may draw on its picture
            savePng(new BufferedImage(img.getColorModel(), img.copyData(null), img.isAlphaPremultiplied(), null), new File(dir, shotName + ".png"));
            java.util.function.Consumer<BufferedImage> then = shotThen;
            shotName = null; shotThen = null;
            if (then != null) try { then.accept(img); } catch (Throwable t) { fail("check crashed", t.toString()); }
        }
    }

    /**
     * Pictures go to disk on two background threads: encoding a PNG on the game's thread took about half of a full
     * run (714 gallery pictures, 3.4 GB at 2560 x 1417). At most 6 wait their turn; beyond that the game's thread
     * writes one itself, so memory stays bounded. finish() waits for the last ones before the game closes.
     */
    private java.util.concurrent.ThreadPoolExecutor pngWriter;
    private void savePng(BufferedImage img, File f) {
        if (pngWriter == null) pngWriter = new java.util.concurrent.ThreadPoolExecutor(2, 2, 30, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(6), r -> { Thread t = new Thread(r, "tekkitpt-test-png"); t.setDaemon(true); return t; },
                new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        pngWriter.execute(() -> { try { ImageIO.write(img, "png", f); } catch (Exception ignored) {} });
    }
    private void flushPngs() {
        java.util.concurrent.ThreadPoolExecutor w = pngWriter;
        if (w == null) return;
        pngWriter = null;
        w.shutdown();
        try { w.awaitTermination(2, java.util.concurrent.TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
    }

    /**
     * A test in the background is silent: game sounds and music (Pack Music plays through the same sound engine) at
     * about -80 dB. Only the sound engine's master volume changes, never the saved settings, so nothing can be saved
     * muted; the engine sets its master volume from the settings again whenever it restarts, hence the repeat in tick().
     * Not 0: at 0 Minecraft also stops every playing sound, which would break Pack Music's play/pause checks.
     */
    private static void mute(Minecraft mc, boolean on) {
        try {
            if (mc.getSoundHandler() != null) mc.getSoundHandler().setSoundLevel(net.minecraft.util.SoundCategory.MASTER,
                    on ? 1e-4f : mc.gameSettings.getSoundLevel(net.minecraft.util.SoundCategory.MASTER));
        } catch (Throwable ignored) {}
    }

    /**
     * While the test itself runs in the background no sound starts at all: the travel whoosh of each dimension change
     * came through the low volume above (the sound engine takes its volume from the settings again as it restarts).
     * Only while it runs, so the pack test's music check before it still hears its own tracks.
     */
    @SubscribeEvent
    public void sound(net.minecraftforge.client.event.sound.PlaySoundEvent e) {
        if ((background || armed) && running) e.setResultSound(null);
    }
    private void wait(int frames) { settle = Math.max(settle, frames); }
    private java.util.function.BooleanSupplier until;
    private int untilTicks;
    /** Holds the queue until the condition is true or maxTicks game ticks (20 a second) went by. */
    private void waitUntil(java.util.function.BooleanSupplier c, int maxTicks) { until = c; untilTicks = maxTicks; }
    private void shot(String name, java.util.function.Consumer<BufferedImage> then) { shotName = name; shotThen = then; }
    private boolean inStep;
    private final List<Runnable> added = new ArrayList<>();
    private void step(Runnable r) { if (inStep) added.add(r); else steps.add(r); }

    private void server(java.util.function.Consumer<WorldServer> job) {
        MinecraftServer sv = Minecraft.getMinecraft().getIntegratedServer();
        if (sv == null) return;
        try { sv.addScheduledTask(() -> job.accept(sv.getWorld(playerDim()))).get(); } catch (Exception ex) { fail("server task", ex.toString()); }
    }

    /** A block set without updates (nothing falls or drops); a modded block that throws while being removed is skipped. */
    private static void set(WorldServer w, BlockPos p, IBlockState st) {
        try { w.setBlockState(p, st, 2 | 16); } catch (Throwable t) { try { w.removeTileEntity(p); w.setBlockState(p, st, 2 | 16); } catch (Throwable ignored) {} }
    }

    private int playerDim() { Minecraft mc = Minecraft.getMinecraft(); return mc.world != null ? mc.world.provider.getDimension() : 0; }

    private void command(String c) {
        MinecraftServer sv = Minecraft.getMinecraft().getIntegratedServer();
        try { sv.addScheduledTask(() -> sv.getCommandManager().executeCommand(sv, c)).get(); } catch (Exception ignored) {}
        // the client hears the new time only with the server's next time packet (once a second): at Java 25's frame
        // rates a picture taken 40 frames later could still be at the old time of day
        if (c.startsWith("time set ")) {
            try { Minecraft.getMinecraft().world.setWorldTime(Long.parseLong(c.substring(9).trim())); } catch (Exception ignored) {}
        }
    }

    /** The camera at this spot and angle, held there every tick (the server's copy of you too, for chunk loading). */
    private void lock(double x, double y, double z, float yaw, float pitch) {
        lockX = x; lockY = y; lockZ = z; lockYaw = yaw; lockPitch = pitch; locked = true;
        MinecraftServer sv = Minecraft.getMinecraft().getIntegratedServer();
        try {
            sv.addScheduledTask(() -> {
                EntityPlayerMP p = sv.getPlayerList().getPlayers().get(0);
                p.capabilities.isFlying = true; p.sendPlayerAbilities();
                p.connection.setPlayerLocation(x, y, z, yaw, pitch);
            }).get();
        } catch (Exception ignored) {}
    }

    private void tracer(boolean on) { PathTracer.INSTANCE.enabled = on; }

    // ------------------------------------------------------------------ report

    private void line(String s) {
        if (s.startsWith("== ")) { perfFlush(); perfSection = s.substring(3); }
        report.append(s).append('\n'); BetaPT.LOGGER.info("PACKTEST {}", s);
    }

    // ---- performance, measured the whole time the test runs: each part's frame times (written when the next part starts)
    private String perfSection = "";
    private double perfSum, perfWorst, perfGpu; private int perfN, perfSlow;
    private void perfSample() {
        double ms = PathTracer.INSTANCE.frameMs;
        if (ms <= 0 || ms > 5000) return;
        perfSum += ms; perfN++; perfWorst = Math.max(perfWorst, ms); if (ms > 33.4) perfSlow++;
        perfGpu += com.mrmcclean.betapt.render.VkBridge.liveGpuMs;
    }
    private void perfFlush() {
        if (perfN > 0 && !perfSection.isEmpty()) {
            String l = String.format(Locale.ROOT, "PERF %s: %.1f ms a frame (%.0f fps), worst %.1f, %d of %d frames over 33 ms, Vulkan GPU %.1f ms", perfSection, perfSum / perfN, 1000 / Math.max(0.01, perfSum / perfN), perfWorst, perfSlow, perfN, perfGpu / perfN);
            report.append(l).append('\n'); BetaPT.LOGGER.info("PACKTEST {}", l);
        }
        perfSum = 0; perfWorst = 0; perfGpu = 0; perfN = 0; perfSlow = 0;
    }
    private void pass(String what, String detail) { pass++; line("PASS " + what + (detail.isEmpty() ? "" : ": " + detail)); }
    private void fail(String what, String detail) { fail++; line("FAIL " + what + (detail.isEmpty() ? "" : ": " + detail)); }
    private void warn(String what, String detail) { warn++; line("WARN " + what + (detail.isEmpty() ? "" : ": " + detail)); }
    private void check(boolean ok, String what, String detail) { if (ok) pass(what, detail); else fail(what, detail); }

    private void finish(Minecraft mc) {
        done = true; running = false; locked = false; background = false;
        mute(mc, false);
        flushPngs();
        mc.gameSettings.hideGUI = false;
        mc.gameSettings.clouds = savedClouds;
        tracer(true);
        perfFlush();
        try { org.lwjgl.opengl.Display.setTitle("Minecraft 1.12.2"); } catch (Throwable ignored) {}
        File lv = new File(mc.gameDir, "tekkitpt-live");
        if (LiveProbe.on() && lv.isDirectory()) try { java.nio.file.Files.write(new File(lv, "progress.txt").toPath(), "Path tracer test 100% - done\n".getBytes("UTF-8")); } catch (Exception ignored) {}
        line(String.format(Locale.ROOT, "Done in %.0f s: %d passed, %d failed, %d warnings", (System.nanoTime() - startNanos) / 1e9, pass, fail, warn));
        try { java.nio.file.Files.write(new File(dir, "report.txt").toPath(), report.toString().getBytes("UTF-8")); } catch (Exception ignored) {}
        writeHtml();
        File live = new File(mc.gameDir, "tekkitpt-live");
        if (LiveProbe.on() && live.isDirectory()) try {
            java.nio.file.Files.write(new File(live, "log.txt").toPath(), String.format(Locale.ROOT, "test done: %d passed, %d failed, %d warnings; report and pictures in %s\n", pass, fail, warn, dir.getAbsolutePath()).getBytes("UTF-8"),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            java.nio.file.Files.write(new File(live, "report.txt").toPath(), report.toString().getBytes("UTF-8"));
            // then where the time goes: the game's thread profiled with the tracer on and off, at the test's last view
            LiveProbe.INSTANCE.queue("tracer on", "wait 120", "profile 10 traced", "wait 700", "tracer off", "wait 200", "profile 10 minecraft", "wait 700", "tracer on", "perf");
            for (File f : dir.listFiles()) if (f.getName().endsWith("-compare.png") || f.getName().endsWith("-flagged.png")) java.nio.file.Files.copy(f.toPath(), new File(live, f.getName()).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {}
        if (!Boolean.getBoolean("tekkitpt.test.stay")) {
            mc.shutdown(); // in the pack's full quick test this part is the last
            // Minecraft's thread ends, but the process only goes when every other thread has: on the Java 8 pack Distant
            // Horizons leaves some 90 running and the finished test sat there for good. Half a minute, then out
            // (through Forge's own exit, the only one its security manager lets through).
            Thread t = new Thread(() -> {
                try { Thread.sleep(30_000); } catch (InterruptedException e) { return; }
                BetaPT.LOGGER.info("Pack test: the game hasn't closed 30 s after the test ended (another mod's threads are still running), closing it");
                net.minecraftforge.fml.common.FMLCommonHandler.instance().exitJava(0, true);
            }, "tekkitpt-test-exit");
            t.setDaemon(true);
            t.start();
        }
    }

    // ------------------------------------------------------------------ the parts

    private void buildSteps(Minecraft mc) {
        step(() -> {
            command("gamerule doDaylightCycle false"); command("gamerule doMobSpawning false"); command("gamerule doWeatherCycle false");
            command("gamerule doTileDrops false"); command("gamerule randomTickSpeed 0"); command("time set 6000"); command("weather clear");
            command("difficulty easy"); command("gamerule doFireTick false");
            startup(mc);
        });
        // -Dtekkitpt.test.only=gallery,lights,mobs,menus,keys,presets,vulkan,rtx,perf,scenes,sky,power,dims runs just those parts
        String only = System.getProperty("tekkitpt.test.only", "").toLowerCase(Locale.ROOT);
        if (only.isEmpty() || only.contains("gallery")) gallery(mc);
        if (only.isEmpty() || only.contains("lights")) lights(mc);
        if (only.isEmpty() || only.contains("mobs")) { if (quick) mobs(mc); else everyMob(mc); }
        if (!quick && (only.isEmpty() || only.contains("items"))) everyItem(mc);
        if (only.isEmpty() || only.contains("menus")) menus(mc);
        if (only.isEmpty() || only.contains("keys")) step(this::keys);
        if (only.isEmpty() || only.contains("presets")) presets();
        if (only.isEmpty() || only.contains("vulkan")) vulkan(mc);
        if (only.isEmpty() || only.contains("rtx")) rtx(mc);
        if (only.isEmpty() || only.contains("rtx") || only.contains("perf")) perfPart(mc);
        if (only.isEmpty() || only.contains("scenes")) scenes(mc);
        if (only.isEmpty() || only.contains("sky")) sky(mc);
        if (only.isEmpty() || only.contains("power")) power(mc);
        if (only.isEmpty() || only.contains("cables")) cables(mc);
        if (only.isEmpty() || only.contains("photo")) photo(mc);
        if (only.isEmpty() || only.contains("timelapse")) timeLapse(mc);
        if (only.isEmpty() || only.contains("modlight")) machineLight(mc);
        if (only.isEmpty() || only.contains("dims")) dimensions(mc);
        step(() -> {
            if (net.minecraftforge.fml.common.Loader.isModLoaded("distanthorizons"))
                check(com.mrmcclean.betapt.compat.DistantHorizonsBridge.active(), "Distant Horizons far terrain behind the tracer", com.mrmcclean.betapt.compat.DistantHorizonsBridge.status());
            tracer(true); line("");
        });
    }

    // ---- start-up

    private void startup(Minecraft mc) {
        line("");
        line("== Start-up");
        PathTracer pt = PathTracer.INSTANCE;
        check(com.mrmcclean.betapt.gl.GlProbe.hasGl43, "OpenGL 4.3", com.mrmcclean.betapt.gl.GlProbe.renderer + ", " + com.mrmcclean.betapt.gl.GlProbe.glVersion);
        check(!pt.broken, "tracer started", pt.broken ? "it failed to start (see latest.log)" : "");
        if (pt.broken) {
            // every later part compares traced pictures: without a tracer they can only fail, page after page (a whole
            // full run's worth of "no pictures"), so the test ends here
            line("The tracer didn't start, so the parts after start-up are skipped. Look for \"Shader\" or \"Path tracer\" errors in latest.log.");
            steps.clear();
        }
        step(() -> {
            tracer(true);
            waitUntil(() -> com.mrmcclean.betapt.render.Atlas.gridTexture != 0, 200);
        });
        step(() -> {
            // the tracer the presets and dimensions below ran on: Vulkan (ray tracing hardware) or OpenGL
            PathTracer p2 = PathTracer.INSTANCE;
            check(com.mrmcclean.betapt.render.Atlas.gridTexture != 0, "texture grid", com.mrmcclean.betapt.render.Atlas.gridRows * com.mrmcclean.betapt.render.Atlas.COLS + " tiles");
            if (p2.vkActive) pass("Vulkan ray tracing", com.mrmcclean.betapt.render.VkBridge.liveInfo.length() > 160 ? com.mrmcclean.betapt.render.VkBridge.liveInfo.substring(0, 160) + "..." : com.mrmcclean.betapt.render.VkBridge.liveInfo);
            else if (!p2.hardwareRt) warn("Vulkan ray tracing", "switched off in the settings (Path tracer: OpenGL)");
            else warn("Vulkan ray tracing", "not running, OpenGL tracer used: " + com.mrmcclean.betapt.render.VkBridge.liveError);
        });
        check(net.minecraft.client.model.ModelBox.class.getInterfaces().length > 0 || com.mrmcclean.betapt.api.PtModelBox.class.isAssignableFrom(net.minecraft.client.model.ModelBox.class),
                "model hooks (mixins)", "");
        net.minecraft.client.renderer.texture.TextureMap tm = mc.getTextureMapBlocks();
        line("Blocks registered: " + count(Block.REGISTRY) + ", block states: " + Block.BLOCK_STATE_IDS.size());
        int desk = org.lwjgl.opengl.Display.getDesktopDisplayMode().getWidth();
        check(mc.displayWidth >= Math.min(1024, desk - 100), "window size", mc.displayWidth + "x" + mc.displayHeight + " on a " + desk + " wide screen");
    }

    private static int count(Iterable<?> it) { int n = 0; for (Object o : it) n++; return n; }

    // ---- block gallery (and fluids, which are blocks)

    private final List<IBlockState> galleryStates = new ArrayList<>();

    private void gallery(Minecraft mc) {
        step(() -> {
            line("");
            line("== Block gallery (" + (quick ? "a few per mod" : "every block state") + ")");
            Map<String, Integer> perMod = new TreeMap<>();
            Set<String> crashed = crashList(mc);
            int crashSkipped = 0;
            for (Block b : Block.REGISTRY) {
                if (b == null || b.getRegistryName() == null || b == net.minecraft.init.Blocks.AIR) continue;
                if (crashed.contains(b.getRegistryName().toString())) { crashSkipped++; continue; }
                String mod = b.getRegistryName().getNamespace();
                int have = perMod.getOrDefault(mod, 0);
                if (quick && have >= ("minecraft".equals(mod) ? 6 : 3)) continue;
                List<IBlockState> states = new ArrayList<>();
                if (quick) states.add(b.getDefaultState());
                else for (int m = 0; m < 16; m++) {
                    try {
                        IBlockState st = b.getStateFromMeta(m);
                        if (Block.BLOCK_STATE_IDS.get(st) == (Block.getIdFromBlock(b) << 4 | m) || m == 0) states.add(st);
                    } catch (Throwable ignored) {}
                }
                if (fragile(b, mc)) { skippedFragile++; continue; }
                for (IBlockState st : states) if (!fragileState(st, mc)) galleryStates.add(st);
                perMod.put(mod, have + 1);
            }
            line(galleryStates.size() + " block states from " + perMod.size() + " mods" + (skippedFragile > 0 ? " (" + skippedFragile + " blocks left out that crash when placed bare, without the item's data)" : ""));
            if (crashSkipped > 0) line(crashSkipped + " blocks left out that were on the page when an earlier run died (" + GALLERY_CRASHED + ")");
            int pages = (galleryStates.size() + COLS * ROWS - 1) / (COLS * ROWS);
            for (int p = 0; p < pages; p++) { final int page = p; galleryPage(page); }
            step(() -> {
                breadcrumb(null);
            line(String.format(Locale.ROOT, "Gallery: %d blocks checked, %d flagged, %d not drawn by Minecraft in time (not compared)", galleryChecked, galleryFlagged, gallerySkipped));
                int dyn = 0;
                for (boolean d : BlockTable.DYNAMIC) if (d) dyn++;
                line(String.format(Locale.ROOT, "Blocks traced from the world (tile entity models): %d IDs, %d looks so far", dyn, BlockTable.dynamicRows()));
            });
        });
    }

    private int galleryChecked, galleryFlagged, gallerySkipped;
    private int curPage, skippedFragile;

    /**
     * Blocks whose tile entity needs data only their item carries: Forestry's saplings, leaves and fruit pods
     * (a tree species), or an owner (Galacticraft's laser turret). Set bare they crash the game.
     */
    private static boolean fragile(Block b, Minecraft mc) {
        try {
            if (!b.hasTileEntity(b.getDefaultState())) return false;
            TileEntity te = b.createTileEntity(mc.world, b.getDefaultState());
            if (te == null) return true; // a block that says it has a tile entity and can't make one bare (Project Red's machines)
            String n = te.getClass().getName();
            if (te != null) {
                // tile entities that can't even be saved bare (Galacticraft's laser turret with no owner) crash
                // the server the moment it sends their chunk
                te.setWorld(mc.world);
                te.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
                te.getUpdateTag();
            }
            return n.contains("TreeContainer") || n.contains("TileSapling") || n.contains("TileFruitPod") || n.contains("TileLeaves");
        } catch (Throwable e) {
            return true;
        }
    }
    /** One state of a block (Project Red's machine2 has metas with no tile entity class: they throw every tick). */
    private static boolean fragileState(IBlockState st, Minecraft mc) {
        try {
            if (!st.getBlock().hasTileEntity(st)) return false;
            return st.getBlock().createTileEntity(mc.world, st) == null;
        } catch (Throwable e) { return true; }
    }

    // ---- a run that dies outright (no crash report: the JVM itself went down) names the gallery page it was on,
    // and the next run leaves those blocks out instead of dying in the same place
    private static final String GALLERY_PAGE = "gallery-on-page.txt", GALLERY_CRASHED = "gallery-crashed.txt";
    private void breadcrumb(List<IBlockState> page) {
        File base = new File(Minecraft.getMinecraft().gameDir, "tekkitpt-test");
        File f = new File(base, GALLERY_PAGE);
        if (page == null) { f.delete(); return; }
        Set<String> names = new TreeSet<>();
        for (IBlockState st : page) if (st.getBlock().getRegistryName() != null) names.add(st.getBlock().getRegistryName().toString());
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            o.write(String.join("\n", names).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            o.getFD().sync();
        } catch (Exception ignored) {}
    }
    private Set<String> crashList(Minecraft mc) {
        File base = new File(mc.gameDir, "tekkitpt-test"), page = new File(base, GALLERY_PAGE), list = new File(base, GALLERY_CRASHED);
        Set<String> out = new TreeSet<>();
        try {
            if (page.isFile()) {
                List<String> died = java.nio.file.Files.readAllLines(page.toPath());
                line("The last run died on a gallery page with: " + String.join(", ", died));
                java.nio.file.Files.write(list.toPath(), died, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                page.delete();
            }
            if (list.isFile()) for (String l : java.nio.file.Files.readAllLines(list.toPath())) if (!l.trim().isEmpty()) out.add(l.trim());
        } catch (Exception ignored) {}
        return out;
    }

    /** If anything closes the JVM mid-test (a mod calling System.exit or halt), write down who: the log alone ends silently. */
    private boolean hooked;
    private void exitHook(Minecraft mc) {
        if (hooked) return;
        hooked = true;
        final File out = new File(new File(mc.gameDir, "tekkitpt-test"), "last-exit.txt");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (!running || done) return;
            flushPngs(); // the pictures taken so far
            // a normal JVM exit (you closed the game, or a mod called System.exit) is written down below; only a run that
            // dies without exiting (a native crash) leaves the gallery page behind for the next run to skip
            new File(out.getParentFile(), GALLERY_PAGE).delete();
            StringBuilder sb = new StringBuilder("JVM shut down while the test was running, " + new Date() + "\n");
            for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                sb.append("\n").append(e.getKey().getName()).append('\n');
                for (StackTraceElement el : e.getValue()) sb.append("    at ").append(el).append('\n');
            }
            try { java.nio.file.Files.write(out.toPath(), sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception ignored) {}
        }, "tekkitpt-exit-log"));
    }

    private static boolean purple(double[] c) { return c[0] > 0.45 && c[2] > 0.45 && c[1] < 0.3; }
    /** Minecraft's missing texture: magenta and black squares side by side. */
    private static boolean checker(BufferedImage img, int cx, int cy, int r) {
        int mag = 0, black = 0;
        for (int y = Math.max(0, cy - r * 2); y <= Math.min(img.getHeight() - 1, cy + r * 2); y++)
            for (int x = Math.max(0, cx - r * 2); x <= Math.min(img.getWidth() - 1, cx + r * 2); x++) {
                int c = img.getRGB(x, y), R = c >> 16 & 255, G = c >> 8 & 255, B = c & 255;
                if (R > 150 && B > 150 && G < 90) mag++;
                else if (R < 30 && G < 30 && B < 30) black++;
            }
        return mag > 3 && black > 3;
    }
    /** Minecraft's picture shows the test floor's stone there (grey), not sky, the void or the flat world's grass far below. */
    private static boolean stoneAt(BufferedImage img, Camera cam, double x, double y, double z) {
        int[] p = project(cam, x, y, z, img.getWidth(), img.getHeight());
        if (p == null) return true;
        double[] c = average(img, p[0], p[1], 2);
        double mx = Math.max(c[0], Math.max(c[1], c[2])), mn = Math.min(c[0], Math.min(c[1], c[2]));
        return lum(c) > 0.12 && mx - mn < 0.12;
    }

    private static boolean skyish(double[] c) { return c[2] > c[0] + 0.15 && c[2] > c[1] + 0.05 && lum(c) > 0.3; }

    /**
     * Where a gallery page goes. Each page gets ground of its own: placing one mod's tile entity block where
     * another's just was left some mods (Railcraft, Fairy Lights) holding a tile entity for the wrong block.
     */
    private static int pageX(int page) { return (page % 8) * 32; }
    private static int pageZ(int page) { return (page / 8) * 24; }

    private void galleryPage(int page) {
        final int bx = pageX(page), bz = pageZ(page), y = FLOOR_Y;
        final int first = page * COLS * ROWS, n = Math.min(COLS * ROWS, galleryStates.size() - first);
        final BufferedImage[] vanilla = new BufferedImage[1];
        step(() -> {
            breadcrumb(galleryStates.subList(first, first + n));
            server(w -> {
                // clear the page area, a dirt floor, then the blocks on it
                for (int x = bx - 2; x < bx + COLS * SPACING + 2; x++)
                    for (int z = bz - 2; z < bz + ROWS * SPACING + 2; z++) {
                        for (int yy = y; yy < y + 4; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                        set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.STONE.getDefaultState());
                    }
                for (int i = 0; i < n; i++) {
                    IBlockState st = galleryStates.get(first + i);
                    BlockPos p = new BlockPos(bx + (i % COLS) * SPACING, y, bz + (i / COLS) * SPACING);
                    // a fluid gets a glass rim, or it runs over the floor and covers its neighbours
                    if (st.getMaterial().isLiquid() || st.getBlock() instanceof net.minecraftforge.fluids.IFluidBlock)
                        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                            if (dx != 0 || dz != 0) set(w, p.add(dx, 0, dz), net.minecraft.init.Blocks.GLASS.getDefaultState());
                    try { w.setBlockState(p, st, 2 | 16); } catch (Throwable ignored) {}
                }
            });
            double cx = bx + (COLS - 1) * SPACING / 2.0 + 0.5, cz = bz + (ROWS - 1) * SPACING / 2.0 + 0.5;
            lock(cx, y + 22, cz + 0.01, 180f, 89f); // not straight down: 90 exactly confuses some renderers' culling
            tracer(false);
            // only the page's chunks rebuilt by Minecraft's renderer (much faster than waiting for it to notice)
            try { Minecraft.getMinecraft().renderGlobal.markBlockRangeForRenderUpdate(bx - 2, y - 1, bz - 2, bx + COLS * SPACING + 2, y + 4, bz + ROWS * SPACING + 2); } catch (Throwable ignored) {}
            wait(30);
        });
        vanillaShot("gallery-" + page + "-minecraft", first, n, vanilla, 0);
        step(() -> { tracer(true); wait(16); });
        step(() -> shot("gallery-" + page + "-traced", img -> compareGallery(page, first, n, vanilla[0], img)));
    }

    /**
     * Minecraft's own picture of a page, once its renderer has rebuilt the changed chunks (it can take a while with
     * Tekkit's chunk renderer, Nothirium): while most blocks still show sky, wait and look again (up to 8 times).
     */
    private void vanillaShot(String name, int first, int n, BufferedImage[] out, int tries) {
        step(() -> shot(name, vanillaCheck(name, first, n, out, tries)));
        curPage = first / (COLS * ROWS);
    }

    private java.util.function.Consumer<BufferedImage> vanillaCheck(String name, int first, int n, BufferedImage[] out, int tries) {
        return img -> {
            out[0] = img;
            Camera cam = PathTracer.INSTANCE.lastCam;
            if (cam == null || tries >= 3) return;
            int sky = 0, seen = 0;
            for (int i = 0; i < n; i++) {
                int pg = first / (COLS * ROWS);
                int[] px = project(cam, pageX(pg) + (i % COLS) * SPACING + 0.5, FLOOR_Y + 0.75, pageZ(pg) + (i / COLS) * SPACING + 0.5, img.getWidth(), img.getHeight());
                if (px == null) continue;
                seen++;
                double[] c = average(img, px[0], px[1], 2);
                if (skyish(c) || !stoneAt(img, cam, pageX(pg) + (i % COLS) * SPACING + 1.5, FLOOR_Y + 0.02, pageZ(pg) + (i / COLS) * SPACING + 0.5)) sky++;
            }
            if (seen > 0 && sky * 4 > seen) { // not drawn yet: wait, then the same shot again before anything else
                // still nothing on the second look: have Minecraft's renderer (Nothirium in Tekkit) rebuild every chunk
                if (tries == 1) try { Minecraft.getMinecraft().renderGlobal.loadRenderers(); } catch (Throwable ignored) {}
                wait(tries == 0 ? 30 : 60);
                steps.addFirst(() -> shot(name, vanillaCheck(name, first, n, out, tries + 1)));
            }
        };
    }

    private void compareGallery(int page, int first, int n, BufferedImage van, BufferedImage tr) {
        Camera cam = PathTracer.INSTANCE.lastCam;
        if (van == null || tr == null || cam == null) { fail("gallery page " + page, "no pictures"); return; }
        BufferedImage marked = copy(tr);
        Graphics2D g = marked.createGraphics();
        g.setColor(Color.RED);
        for (int i = 0; i < n; i++) {
            IBlockState st = galleryStates.get(first + i);
            double wx = pageX(page) + (i % COLS) * SPACING + 0.5, wz = pageZ(page) + (i / COLS) * SPACING + 0.5;
            // the middle of the block's top half, as seen from above
            int[] px = project(cam, wx, FLOOR_Y + 0.75, wz, tr.getWidth(), tr.getHeight());
            if (px == null) continue;
            int r = Math.max(2, (int) (tr.getHeight() / 160.0)); // the middle of the block only: its edges blend with the floor (the denoiser, the upscaler), which read as paler colours
            double[] a = average(van, px[0], px[1], r), b = average(tr, px[0], px[1], r);
            if (skyish(a)) { // Minecraft hadn't drawn that chunk yet: only the traced side can be checked
                gallerySkipped++;
                // (an averaged magenta and black checkerboard passes for sky too: when Minecraft's picture has the
                // missing texture there as well, the block has none in the pack, and the tracer is right to show it so)
                if (checker(tr, px[0], px[1], r) && !checker(van, px[0], px[1], r * 2)) {
                    galleryFlagged++;
                    g.drawRect(px[0] - r * 3, px[1] - r * 3, r * 6, r * 6);
                    warn("block " + name(st), "purple/black in the traced picture (its texture wasn't found)");
                }
                continue;
            }
            // Minecraft's picture shows the floor there: it hadn't drawn the block yet either; or not even the floor (the
            // flat world's grass far below): that chunk wasn't drawn
            int[] fp = project(cam, wx + SPACING * 0.5, FLOOR_Y + 0.02, wz, tr.getWidth(), tr.getHeight());
            if (!stoneAt(van, cam, wx + SPACING * 0.5, FLOOR_Y + 0.02, wz) || fp != null && colourProblem(average(van, fp[0], fp[1], r), a) == null && Math.abs(lum(average(van, fp[0], fp[1], r)) - lum(a)) < 0.04) {
                gallerySkipped++;
                // (an averaged magenta and black checkerboard passes for sky too: when Minecraft's picture has the
                // missing texture there as well, the block has none in the pack, and the tracer is right to show it so)
                if (checker(tr, px[0], px[1], r) && !checker(van, px[0], px[1], r * 2)) { galleryFlagged++; g.drawRect(px[0] - r * 3, px[1] - r * 3, r * 6, r * 6); warn("block " + name(st), "purple/black in the traced picture (its texture wasn't found)"); }
                continue;
            }
            galleryChecked++;
            String problem = colourProblem(a, b);
            // a purple block is purple: only the missing texture's checker pattern means no texture
            if (problem != null && problem.startsWith("purple") && !checker(tr, px[0], px[1], r)) problem = null;
            // light blocks glow in the traced picture (fire, jack o'lanterns): only "no texture" counts for them
            if (problem != null && BlockTable.luminance(Block.getIdFromBlock(st.getBlock()) | st.getBlock().getMetaFromState(st) << 12) >= 8 && !problem.startsWith("purple")) problem = null;
            if (problem != null) {
                galleryFlagged++;
                g.drawRect(px[0] - r * 3, px[1] - r * 3, r * 6, r * 6);
                warn("block " + name(st), problem);
            }
        }
        g.dispose();
        savePng(marked, new File(dir, "gallery-" + page + "-flagged.png"));
    }

    /** Why a traced colour (b) doesn't match Minecraft's (a), or null. Lighting differs, so it's hue and how bright. */
    private static String colourProblem(double[] a, double[] b) {
        // Minecraft's own picture shows its missing-texture purple there: the block is broken in Minecraft too, nothing to compare
        if (a[0] > 0.3 && a[2] > 0.3 && a[1] < 0.15 && Math.abs(a[0] - a[2]) < 0.15) return null;
        double la = lum(a), lb = lum(b);
        boolean purple = b[0] > 0.6 && b[2] > 0.6 && b[1] < 0.35 && !(a[0] > 0.6 && a[2] > 0.6 && a[1] < 0.35);
        if (purple) return "purple/black (no texture found) where Minecraft draws " + hex(a);
        if (la < 0.03 && lb < 0.03) return null;
        if (lb < la * 0.25 && la > 0.08) return String.format(Locale.ROOT, "much darker than Minecraft's (%s, Minecraft %s)", hex(b), hex(a));
        if (la < lb * 0.25 && lb > 0.08) return String.format(Locale.ROOT, "much brighter than Minecraft's (%s, Minecraft %s)", hex(b), hex(a));
        double sa = a[0] + a[1] + a[2] + 1e-4, sb = b[0] + b[1] + b[2] + 1e-4, d = 0;
        for (int k = 0; k < 3; k++) d += Math.abs(a[k] / sa - b[k] / sb);
        if (d > 0.3 && Math.min(la, lb) > 0.05) return String.format(Locale.ROOT, "different colour (%s, Minecraft %s)", hex(b), hex(a));
        return null;
    }

    private static double lum(double[] c) { return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]; }
    private static String hex(double[] c) { return String.format(Locale.ROOT, "#%02X%02X%02X", (int) (c[0] * 255), (int) (c[1] * 255), (int) (c[2] * 255)); }
    private static String name(IBlockState st) { return String.valueOf(st.getBlock().getRegistryName()) + (st.getBlock().getMetaFromState(st) != 0 ? ":" + st.getBlock().getMetaFromState(st) : ""); }

    /** World point to screen pixel through the tracer's camera (both renderers use the same camera here). */
    private static int[] project(Camera c, double x, double y, double z, int w, int h) {
        double dx = x - c.x, dy = y - c.y, dz = z - c.z;
        double f = dx * c.fx + dy * c.fy + dz * c.fz;
        if (f <= 0.1) return null;
        double r = dx * c.rx + dy * c.ry + dz * c.rz, u = dx * c.ux + dy * c.uy + dz * c.uz;
        double tan = c.tanHalfFov > 0 ? c.tanHalfFov : Math.tan(Math.toRadians(35)), aspect = (double) w / h;
        int px = (int) Math.round(w / 2.0 + r / (f * tan * aspect) * w / 2.0), py = (int) Math.round(h / 2.0 - u / (f * tan) * h / 2.0);
        return px < 0 || py < 0 || px >= w || py >= h ? null : new int[]{px, py};
    }

    private static double[] average(BufferedImage img, int cx, int cy, int r) {
        double[] s = new double[3];
        int n = 0;
        for (int y = Math.max(0, cy - r); y <= Math.min(img.getHeight() - 1, cy + r); y++)
            for (int x = Math.max(0, cx - r); x <= Math.min(img.getWidth() - 1, cx + r); x++) {
                int c = img.getRGB(x, y);
                s[0] += (c >> 16 & 255) / 255.0; s[1] += (c >> 8 & 255) / 255.0; s[2] += (c & 255) / 255.0; n++;
            }
        for (int k = 0; k < 3; k++) s[k] /= Math.max(1, n);
        return s;
    }

    private static BufferedImage copy(BufferedImage a) {
        BufferedImage b = new BufferedImage(a.getWidth(), a.getHeight(), BufferedImage.TYPE_INT_RGB);
        b.getGraphics().drawImage(a, 0, 0, null);
        return b;
    }

    // ---- lights at midnight

    private void lights(Minecraft mc) {
        step(() -> {
            line("");
            line("== Lights at midnight");
            List<IBlockState> lit = new ArrayList<>();
            Set<String> mods = new HashSet<>();
            for (Block b : Block.REGISTRY) {
                if (b == null || b.getRegistryName() == null) continue;
                IBlockState st = b.getDefaultState();
                int packed = Block.getIdFromBlock(b) | b.getMetaFromState(st) << 12;
                if (BlockTable.luminance(packed) < 12) continue;
                if (st.getMaterial().isLiquid()) continue;
                String mod = b.getRegistryName().getNamespace();
                if (quick && !mods.add(mod) && lit.size() > 8) continue;
                lit.add(st);
                if (lit.size() >= (quick ? 12 : 40)) break;
            }
            line(lit.size() + " light blocks");
            final int y = FLOOR_Y + 40, cols = 6, sp = 5;
            server(w -> {
                for (int x = -3; x < cols * sp + 3; x++) for (int z = -3; z < ((lit.size() + cols - 1) / cols) * sp + 3; z++) {
                    set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.STONE.getDefaultState());
                    for (int yy = y; yy < y + 3; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                for (int i = 0; i < lit.size(); i++) set(w, new BlockPos((i % cols) * sp, y, (i / cols) * sp), lit.get(i));
            });
            command("time set 18000");
            double cx = (cols - 1) * sp / 2.0 + 0.5, cz = ((lit.size() + cols - 1) / cols - 1) * sp / 2.0 + 0.5;
            lock(cx, y + 16, cz + 0.01, 180f, 89f);
            tracer(true);
            wait(50);
            step(() -> shot("lights-traced", img -> {
                Camera cam = PathTracer.INSTANCE.lastCam;
                int dark = 0;
                for (int i = 0; i < lit.size(); i++) {
                    double wx = (i % cols) * sp + 0.5, wz = (i / cols) * sp + 0.5;
                    int[] floor = cam == null ? null : project(cam, wx + 1.5, y, wz, img.getWidth(), img.getHeight());
                    int[] far = cam == null ? null : project(cam, wx + 2.5, y, wz + 2.5, img.getWidth(), img.getHeight());
                    if (floor == null || far == null) continue;
                    double near = lum(average(img, floor[0], floor[1], 3)), away = lum(average(img, far[0], far[1], 3));
                    if (near < 0.05 && near < away * 1.5 + 0.01) { dark++; warn("light " + name(lit.get(i)), String.format(Locale.ROOT, "floor beside it stays dark (%.3f)", near)); }
                }
                check(dark <= lit.size() / 4, "light blocks light the floor", (lit.size() - dark) + " of " + lit.size());
                command("time set 6000");
            }));
        });
    }

    // ---- mobs and tile entities

    private final List<Entity> spawned = new ArrayList<>();
    private final List<BlockPos> tePlaced = new ArrayList<>();

    private void mobs(Minecraft mc) {
        step(() -> {
            line("");
            line("== Mobs and tile entities");
            final int y = FLOOR_Y + 80;
            List<String> kinds = new ArrayList<>(Arrays.asList("minecraft:pig", "minecraft:cow", "minecraft:sheep", "minecraft:chicken", "minecraft:zombie",
                    "minecraft:skeleton", "minecraft:creeper", "minecraft:spider", "minecraft:villager", "minecraft:enderman", "minecraft:iron_golem", "minecraft:horse"));
            int modded = 0;
            for (net.minecraft.util.ResourceLocation id : net.minecraft.entity.EntityList.getEntityNameList()) {
                if ("minecraft".equals(id.getNamespace())) continue;
                Class<? extends Entity> c = net.minecraft.entity.EntityList.getClass(id);
                if (c == null || !net.minecraft.entity.EntityLiving.class.isAssignableFrom(c)) continue;
                if (quick && modded >= 8) break;
                kinds.add(id.toString()); modded++;
            }
            List<IBlockState> tes = new ArrayList<>(Arrays.asList(net.minecraft.init.Blocks.CHEST.getDefaultState(), net.minecraft.init.Blocks.ENDER_CHEST.getDefaultState(),
                    net.minecraft.init.Blocks.TRAPPED_CHEST.getDefaultState(), net.minecraft.init.Blocks.STANDING_SIGN.getDefaultState()));
            int moddedTe = 0;
            for (int id : BlockTable.BER_IDS) {
                Block b = Block.getBlockById(id);
                if (b == null || b.getRegistryName() == null || "minecraft".equals(b.getRegistryName().getNamespace())) continue;
                if (quick && moddedTe >= 8) break;
                tes.add(b.getDefaultState()); moddedTe++;
            }
            server(w -> {
                for (int x = -2; x < 40; x++) for (int z = -2; z < 14; z++) {
                    set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.GRASS.getDefaultState());
                    for (int yy = y; yy < y + 5; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                for (int i = 0; i < kinds.size(); i++) {
                    Entity e = net.minecraft.entity.EntityList.createEntityByIDFromName(new net.minecraft.util.ResourceLocation(kinds.get(i)), w);
                    if (e == null) continue;
                    e.setLocationAndAngles((i % 10) * 3 + 0.5, y, (i / 10) * 4 + 0.5, 180f, 0f);
                    if (e instanceof net.minecraft.entity.EntityLiving) ((net.minecraft.entity.EntityLiving) e).setNoAI(true);
                    e.setEntityInvulnerable(true);
                    w.spawnEntity(e);
                }
                for (int i = 0; i < tes.size(); i++) {
                    BlockPos p = new BlockPos((i % 10) * 3, y, 10 + (i / 10) * 2);
                    try { w.setBlockState(p, tes.get(i), 2 | 16); tePlaced.add(p); } catch (Throwable ignored) {}
                }
            });
            lock(13.5, y + 7, -8, 0f, 30f);
            tracer(true);
            wait(60);
        });
        final int[] hurtParts = {0};
        step(() -> waitUntil(() -> {
            // Keep the fixture hurt until a traced frame has actually been uploaded.
            // World ticks can advance several times between draws during chunk loading.
            for (Entity e : mc.world.loadedEntityList)
                if (e instanceof net.minecraft.entity.EntityLiving && e.posY >= FLOOR_Y + 70)
                    ((net.minecraft.entity.EntityLiving) e).hurtTime = 10;
            float[] boxes = EntityCapture.lastBoxes();
            for (int i = 0; i < EntityCapture.lastUploadedCount(); i++) {
                int o = i * 24;
                if (boxes[o + 19] == -2 && boxes[o + 16] == 1 && boxes[o + 17] == 0
                        && boxes[o + 18] == 0 && boxes[o + 15] > 0) hurtParts[0]++;
            }
            return hurtParts[0] > 0;
        }, 100));
        step(() -> {
            check(hurtParts[0] > 0, "hurt mob red overlay", hurtParts[0] + " tinted model parts");
            wait(15);
        });
        step(() -> shot("mobs-traced", img -> {
            Minecraft m = Minecraft.getMinecraft();
            int mobs = 0, traced = 0;
            for (Entity e : m.world.loadedEntityList) {
                if (e == m.player || !(e instanceof net.minecraft.entity.EntityLiving) || e.posY < FLOOR_Y + 70) continue;
                mobs++;
                int boxes = EntityCapture.boxesFor(e);
                if (boxes > 0) traced++;
                else warn("mob " + net.minecraft.entity.EntityList.getKey(e), "not traced (no model boxes: Minecraft draws it)");
            }
            check(mobs > 0 && traced >= mobs * 2 / 3, "mobs traced", traced + " of " + mobs);
            int tes = 0, tTraced = 0;
            for (BlockPos p : tePlaced) {
                TileEntity te = m.world.getTileEntity(p);
                if (te == null) continue;
                tes++;
                if (EntityCapture.boxesFor(te) > 0) tTraced++;
                else if ("thaumicaugmentation:rift_barrier".equals(String.valueOf(m.world.getBlockState(p).getBlock().getRegistryName())))
                    line("Rift barrier uses the mod's screen effect and has no model geometry.");
                else warn("tile entity " + m.world.getBlockState(p).getBlock().getRegistryName(), "not traced");
            }
            check(tes == 0 || tTraced >= tes / 2, "tile entities traced", tTraced + " of " + tes);
        }));
        step(() -> { tracer(false); wait(40); });
        step(() -> shot("mobs-minecraft", null));
        step(() -> tracer(true));
    }

    // ---- menus

    private void menus(Minecraft mc) {
        step(() -> { line(""); line("== Menus"); });
        int[] scales = {1, 2, 3, 0};
        for (int scale : scales) {
            for (int page = 0; page < 4; page++) {
                final int sc = scale, pg = page;
                step(() -> {
                    Minecraft m = Minecraft.getMinecraft();
                    m.gameSettings.guiScale = sc;
                    m.gameSettings.hideGUI = false;
                    GuiScreen s = pg == 0 ? new com.mrmcclean.betapt.gui.PathTracerOptionsScreen(null)
                            : pg == 1 ? new com.mrmcclean.betapt.gui.EffectsScreen(null) : pg == 2 ? new net.minecraft.client.gui.GuiVideoSettings(null, m.gameSettings)
                            : new net.minecraft.client.gui.GuiOptions(new net.minecraft.client.gui.GuiIngameMenu(), m.gameSettings); // from the game menu, as a player opens it
                    m.displayGuiScreen(s);
                    wait(4);
                });
                step(() -> {
                    Minecraft m = Minecraft.getMinecraft();
                    GuiScreen s = m.currentScreen;
                    String what = (pg == 0 ? "Path Tracer page" : pg == 1 ? "Effects page" : pg == 2 ? "Video Settings" : "Options") + " at GUI scale " + (sc == 0 ? "Auto" : sc);
                    if (s == null) { fail(what, "didn't open"); return; }
                    List<GuiButton> bl = buttons(s);
                    String problem = layoutProblem(bl, s.width, s.height);
                    if (pg == 2) {
                        boolean found = false;
                        for (GuiButton b : bl) if ("Path Tracer...".equals(b.displayString)) found = true;
                        if (!found) problem = (problem == null ? "" : problem + "; ") + "no Path Tracer... button";
                    }
                    if (pg == 3 && net.minecraftforge.fml.common.Loader.isModLoaded("tekkitbots")) {
                        boolean found = false; // Tekkit Bots' own page, beside the tracer's (in a world only)
                        for (GuiButton b : bl) if ("Bots...".equals(b.displayString)) found = b.enabled;
                        if (!found) problem = (problem == null ? "" : problem + "; ") + "no Bots... button";
                    }
                    check(problem == null, what, problem == null ? bl.size() + " buttons fit" : problem);
                    shot("menu-" + pg + "-scale" + sc, img -> {
                        Minecraft mm = Minecraft.getMinecraft();
                        mm.displayGuiScreen(null);
                        mm.gameSettings.hideGUI = true;
                    });
                });
            }
        }
        step(() -> { Minecraft.getMinecraft().gameSettings.guiScale = 0; });
    }

    @SuppressWarnings("unchecked")
    private static List<GuiButton> buttons(GuiScreen s) {
        try { return new ArrayList<>((List<GuiButton>) net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(GuiScreen.class, s, "field_146292_n")); }
        catch (Throwable t) { return new ArrayList<>(); }
    }

    private static String layoutProblem(List<GuiButton> bl, int w, int h) {
        for (GuiButton b : bl) {
            if (!b.visible) continue;
            if (b.x < 0 || b.y < 0 || b.x + b.width > w || b.y + b.height > h) return "\"" + b.displayString + "\" off the screen";
            for (GuiButton o : bl)
                if (o != b && o.visible && b.x < o.x + o.width && o.x < b.x + b.width && b.y < o.y + o.height && o.y < b.y + b.height)
                    return "\"" + b.displayString + "\" overlaps \"" + o.displayString + "\"";
        }
        return null;
    }

    // ---- keys

    private void keys() {
        line("");
        line("== Keys");
        Minecraft mc = Minecraft.getMinecraft();
        for (net.minecraft.client.settings.KeyBinding k : com.mrmcclean.betapt.config.BetaPTKeys.ALL) {
            List<String> clash = new ArrayList<>();
            for (net.minecraft.client.settings.KeyBinding o : mc.gameSettings.keyBindings)
                if (o != k && o.getKeyCode() == k.getKeyCode() && k.getKeyCode() != 0 && o.getKeyModifier() == k.getKeyModifier()) clash.add(o.getKeyDescription());
            String keyName = k.getDisplayName();
            if (clash.isEmpty()) pass("key " + k.getKeyDescription(), keyName);
            else warn("key " + k.getKeyDescription(), keyName + " is also " + clash + " (change one in Options > Controls)");
        }
        // the pack's own keys (bots, music) and every other clash: two keys that work in the same place on one key
        java.util.Set<String> ours = new java.util.HashSet<>(java.util.Arrays.asList("Tekkit Bots", "Pack Music", "Path Tracer"));
        net.minecraft.client.settings.KeyBinding[] all = mc.gameSettings.keyBindings;
        int others = 0;
        java.lang.reflect.Method shared = null; // Tekkit Bots' list of keys that share on purpose (menus vs world, mounts)
        try { shared = Class.forName("com.mrmcclean.tekkitbots.client.PackKeys").getMethod("sharedOnPurpose", net.minecraft.client.settings.KeyBinding.class, net.minecraft.client.settings.KeyBinding.class); } catch (Throwable ignored) {}
        for (int i = 0; i < all.length; i++) for (int j = i + 1; j < all.length; j++) {
            net.minecraft.client.settings.KeyBinding a = all[i], b = all[j];
            if (a.getKeyCode() == 0 || !a.conflicts(b)) continue;
            // Forge counts a key bound to Ctrl/Shift/Alt itself as clashing with every Ctrl+/Shift+/Alt+ key: not a real clash
            java.util.Set<Integer> mods = new java.util.HashSet<>(java.util.Arrays.asList(29, 157, 42, 54, 56, 184));
            if ((mods.contains(a.getKeyCode()) && b.getKeyModifier() != net.minecraftforge.client.settings.KeyModifier.NONE)
                    || (mods.contains(b.getKeyCode()) && a.getKeyModifier() != net.minecraftforge.client.settings.KeyModifier.NONE)) continue;
            try { if (shared != null && (Boolean) shared.invoke(null, a, b)) continue; } catch (Throwable ignored) {}
            String what = a.getKeyDescription() + " and " + b.getKeyDescription() + " on " + a.getDisplayName();
            if (ours.contains(a.getKeyCategory()) || ours.contains(b.getKeyCategory())) { others++; fail("keys clash", what); }
            else { others++; warn("other mods' keys clash", what + " (python tools/keybinds.py moves these)"); }
        }
        if (others == 0) pass("no two keys clash", all.length + " keys");
    }

    // ---- presets

    private void presets() {
        step(() -> {
            line("");
            line("== Presets");
            lock(13.5, FLOOR_Y + 87, -8, 0f, 30f);
        });
        for (PathTracer.Preset p : PathTracer.Preset.values()) {
            step(() -> { PathTracer.INSTANCE.apply(p); wait(30); });
            step(() -> shot("preset-" + p.name().toLowerCase(Locale.ROOT), img -> {
                boolean off = p == PathTracer.Preset.OFF;
                check(!PathTracer.INSTANCE.broken && (off || PathTracer.INSTANCE.active()), "preset " + p.label,
                        off ? "Minecraft's renderer" : String.format(Locale.ROOT, "%.1f ms a frame", PathTracer.INSTANCE.frameMs));
            }));
        }
        step(() -> { PathTracer.INSTANCE.apply(PathTracer.Preset.FAITHFUL); com.mrmcclean.betapt.config.PtSettings.load(); tracer(true); });
    }

    // ---- dimensions

    private void dimensions(Minecraft mc) {
        step(() -> {
            line("");
            line("== Dimensions");
            locked = false;
            List<Integer> dims = new ArrayList<>();
            for (int id : net.minecraftforge.common.DimensionManager.getStaticDimensionIDs()) {
                if (id == 0 || id == Integer.MIN_VALUE) continue; // Mystcraft's profiler dummy: registered, never a world you can go to
                String n; try { n = net.minecraftforge.common.DimensionManager.getProviderType(id).getName(); } catch (Throwable e) { n = ""; }
                if (n.toLowerCase(Locale.ROOT).contains("dummy")) continue;
                dims.add(id);
            }
            Collections.sort(dims);
            if (quick) {
                List<Integer> pick = new ArrayList<>();
                for (int id : dims) {
                    String n = net.minecraftforge.common.DimensionManager.getProviderType(id).getName().toLowerCase(Locale.ROOT);
                    if (id == -1 || id == 1 || n.contains("twilight") || n.contains("aether") || n.contains("moon") || n.contains("mars")
                            || n.contains("venus") || n.contains("asteroid")) pick.add(id);
                }
                dims = pick;
            }
            line(dims.size() + " dimensions");
            for (int id : dims) dimension(id);
            dimension(0);
        });
    }

    private void dimension(int id) {
        String name;
        try { name = net.minecraftforge.common.DimensionManager.getProviderType(id).getName(); } catch (Throwable t) { name = "dimension " + id; }
        final String label = name + " (" + id + ")";
        step(() -> {
            MinecraftServer sv = Minecraft.getMinecraft().getIntegratedServer();
            try {
                sv.addScheduledTask(() -> {
                    EntityPlayerMP p = sv.getPlayerList().getPlayers().get(0);
                    p.capabilities.isFlying = true; p.capabilities.disableDamage = true; p.sendPlayerAbilities();
                    if (p.dimension != id) p.changeDimension(id, (world, entity, yaw) -> {
                        world.getChunk(0, 0); // generate it first: the height of an empty chunk is 0 (you'd land inside the ground)
                        int top = world.getTopSolidOrLiquidBlock(new BlockPos(0, 0, 0)).getY();
                        if (top <= 0 || top > 250) top = world.getHeight(new BlockPos(0, 0, 0)).getY();
                        entity.setLocationAndAngles(0.5, (top <= 0 ? 80 : top) + 3, 0.5, 30f, 20f);
                    });
                }).get();
            } catch (Exception ex) { fail("go to " + label, ex.toString()); }
            // the dimension's chunks generate and arrive: until the tracer has most of the nearby ones (at most 40 s)
            waitUntil(() -> {
                Minecraft m = Minecraft.getMinecraft();
                return m.world != null && m.world.provider.getDimension() == id && PathTracer.INSTANCE.voxels.loadedSlots >= 120;
            }, 800);
        });
        step(() -> {
            PathTracer.INSTANCE.resetStageWindow();
            wait(25);
        });
        step(() -> shot("dimension-" + id, img -> {
            Minecraft m = Minecraft.getMinecraft();
            boolean there = m.world != null && m.world.provider.getDimension() == id;
            double lumAvg = lum(average(img, img.getWidth() / 2, img.getHeight() / 2, img.getHeight() / 3));
            String fr = String.format(Locale.ROOT, "%.1f ms a frame, picture brightness %.2f, %s", PathTracer.INSTANCE.frameMs, lumAvg, PathTracer.INSTANCE.stageWindowSummary());
            check(there && !PathTracer.INSTANCE.broken, label, there ? fr : "didn't arrive");
            if (there && lumAvg < 0.01) warn(label + " picture", "nearly black (night there, or underground)");
        }));
    }

    private static void deleteDir(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File c : in) deleteDir(c);
        f.delete();
    }

    // ---- the Vulkan path tracer, block by block (-Dtekkitpt.test=vulkan, or "vulkan" in tekkitpt-test/run)

    /** Blocks that have gone wrong in the traced picture before, or are easy to get wrong: shapes, glass, fluids, lights, tile entities, machines. */
    static final String[] VK_BLOCKS = {
            "minecraft:torch", "minecraft:redstone_torch", "minecraft:glowstone", "minecraft:lit_pumpkin", "minecraft:sea_lantern", "minecraft:lava",
            "minecraft:water", "minecraft:glass", "minecraft:stained_glass:14", "minecraft:glass_pane", "minecraft:ice", "minecraft:leaves",
            "minecraft:chest", "minecraft:ender_chest", "minecraft:standing_sign", "minecraft:oak_door", "minecraft:bed", "minecraft:ladder:2",
            "minecraft:rail", "minecraft:red_flower", "minecraft:tallgrass:1", "minecraft:wheat:7", "minecraft:carrots:7", "minecraft:nether_wart:3", "minecraft:reeds", "minecraft:beetroots:3", "minecraft:web", "minecraft:oak_stairs", "minecraft:stone_slab",
            "minecraft:oak_fence", "minecraft:cobblestone_wall", "minecraft:lit_furnace", "minecraft:enchanting_table", "minecraft:brewing_stand", "minecraft:anvil",
            "minecraft:skull:1", "minecraft:flower_pot", "minecraft:redstone_wire", "minecraft:lever:5", "minecraft:hopper", "minecraft:beacon",
            "buildcraftcore:engine", "buildcraftbuilders:frame", "buildcraftbuilders:quarry", "buildcraftfactory:pump", "buildcrafttransport:pipe_holder",
            "ic2:te", "ic2:cable", "railcraft:worldspike", "forestry:engine", "enderstorage:ender_storage", "galacticraftcore:landing_pad", "thaumcraft:crystal_aer",
            "appliedenergistics2:controller", "appliedenergistics2:drive", "appliedenergistics2:quartz_ore", "appliedenergistics2:quartz_glass",
            "appliedenergistics2:molecular_assembler", "appliedenergistics2:sky_stone_block", "minecraft:bed:2", "minecraft:chest:2"};
    private final List<IBlockState> vkStates = new ArrayList<>();
    private final BufferedImage[] vkVanilla = new BufferedImage[1];
    private BufferedImage vkStill;
    private double vkFrameSum; private int vkFrames;

    private void vulkan(Minecraft mc) {
        final int y = FLOOR_Y + 60, x0 = 600, z0 = 0, cols = 8, sp = 3;
        step(() -> {
            line("");
            line("== Vulkan path tracer");
            PathTracer pt = PathTracer.INSTANCE;
            check(pt.vkActive, "Vulkan is the tracer drawing", pt.vkActive ? com.mrmcclean.betapt.render.VkBridge.syncMode() : "OpenGL tracer: " + com.mrmcclean.betapt.render.VkBridge.liveError);
            line("Hand-off: " + com.mrmcclean.betapt.render.VkBridge.syncMode() + (com.mrmcclean.betapt.render.VkBridge.syncChoice.isEmpty() ? "" : " (" + com.mrmcclean.betapt.render.VkBridge.syncChoice + ")"));
            for (String id : VK_BLOCKS) {
                String[] p = id.split(":");
                Block b = Block.getBlockFromName(p[0] + ":" + p[1]);
                if (b == null || b == net.minecraft.init.Blocks.AIR) continue;
                try { vkStates.add(p.length > 2 ? b.getStateFromMeta(Integer.parseInt(p[2])) : b.getDefaultState()); } catch (Throwable ignored) {}
            }
            line(vkStates.size() + " blocks to check");
            final int rows = (vkStates.size() + cols - 1) / cols;
            server(w -> {
                for (int x = x0 - 4; x < x0 + cols * sp + 4; x++) for (int z = z0 - 4; z < z0 + rows * sp + 4; z++) {
                    set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.STONE.getDefaultState());
                    for (int yy = y; yy < y + 4; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                for (int i = 0; i < vkStates.size(); i++) {
                    IBlockState st = vkStates.get(i);
                    BlockPos q = new BlockPos(x0 + (i % cols) * sp, y, z0 + (i / cols) * sp);
                    if (st.getMaterial().isLiquid()) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) set(w, q.add(dx, 0, dz), net.minecraft.init.Blocks.GLASS.getDefaultState());
                    if (st.getBlock() instanceof net.minecraft.block.BlockLadder) set(w, q.north(), net.minecraft.init.Blocks.PLANKS.getDefaultState());
                    try { w.setBlockState(q, st, 2 | 16); } catch (Throwable ignored) {}
                    // blocks that join their neighbours (a quarry's frame): a short run and a corner, so the joins show
                    if (com.mrmcclean.betapt.render.BlockTable.connects(st.getBlock()) && !st.getBlock().hasTileEntity(st))
                        for (BlockPos n : new BlockPos[]{q.east(), q.east(2), q.up(), q.up(2), q.up(2).east()}) try { w.setBlockState(n, st, 2 | 16); } catch (Throwable ignored) {}
                }
            });
            command("time set 6000");
            // from the south-east, above: tops and two sides of every block in view
            double cx = x0 + (cols - 1) * sp / 2.0 + 0.5, cz = z0 + (rows - 1) * sp / 2.0 + 0.5;
            lock(cx + 7, y + 8, cz + 10, 145f, 38f);
            tracer(false);
            try { mc.renderGlobal.markBlockRangeForRenderUpdate(x0 - 4, y - 1, z0 - 4, x0 + cols * sp + 4, y + 4, z0 + rows * sp + 4); } catch (Throwable ignored) {}
            waitUntil(() -> false, 60); // Minecraft's renderer rebuilds the area: 3 seconds (looked at again below if it hasn't yet)
        });
        vkVanillaShot(x0, z0, y, cols, sp, 0);
        step(() -> { tracer(true); wait(45); });
        step(() -> shot("vk-blocks-traced", img -> vkCompare(img, x0, z0, y, cols, sp)));
        // the same blocks at midnight: lights glow and light the floor
        step(() -> { command("time set 18000"); wait(45); });
        step(() -> shot("vk-blocks-night", img -> {
            Camera cam = PathTracer.INSTANCE.lastCam;
            int lights = 0, unlit = 0;
            for (int i = 0; i < vkStates.size(); i++) {
                IBlockState st = vkStates.get(i);
                if (st.getLightValue() < 10 || cam == null) continue;
                lights++;
                double wx = x0 + (i % cols) * sp + 0.5, wz = z0 + (i / cols) * sp + 0.5;
                int[] at = project(cam, wx, y + 0.5, wz, img.getWidth(), img.getHeight());
                int[] floor = project(cam, wx + 1.2, y + 0.02, wz, img.getWidth(), img.getHeight());
                if (at == null || floor == null) continue;
                double self = lum(average(img, at[0], at[1], 2)), near = lum(average(img, floor[0], floor[1], 2));
                // a lit furnace shows its own texture (mostly dark stone) since light blocks stopped being lit on top: only its light counts
                boolean selfOk = self >= 0.25 || st.getBlock() == net.minecraft.init.Blocks.LIT_FURNACE;
                if (!selfOk || near < 0.03) { unlit++; warn("light " + name(st), String.format(Locale.ROOT, "at midnight the block shows %.2f and the floor beside it %.3f (expected a bright block and a lit floor)", self, near)); }
            }
            check(unlit == 0, "light blocks glow and light the floor at midnight", (lights - unlit) + " of " + lights);
            command("time set 6000");
        }));
        // holding still: the picture should settle (noise, flicker); then a quick turn and back: no smear left behind
        // back to midday, and wait until the client really is there (the night picture's time can lag a second)
        step(() -> { command("time set 6000"); waitUntil(() -> { net.minecraft.client.multiplayer.WorldClient w = Minecraft.getMinecraft().world; return w != null && Math.abs(w.getWorldTime() % 24000 - 6000) < 200; }, 200); });
        step(() -> { wait(90); });
        step(() -> shot("vk-still-1", img -> vkStill = img));
        step(() -> { wait(20); });
        step(() -> shot("vk-still-2", img -> {
            double d = diff(vkStill, img);
            check(d < 0.035, "a still picture stays still (noise, flicker)", String.format(Locale.ROOT, "%.3f average change between two frames 20 apart", d));
        }));
        step(() -> {
            double cx = x0 + (cols - 1) * sp / 2.0 + 0.5, cz = z0 + ((vkStates.size() + cols - 1) / cols - 1) * sp / 2.0 + 0.5;
            lock(cx + 7, y + 8, cz + 10, 205f, 38f); wait(6);
        });
        step(() -> {
            double cx = x0 + (cols - 1) * sp / 2.0 + 0.5, cz = z0 + ((vkStates.size() + cols - 1) / cols - 1) * sp / 2.0 + 0.5;
            lock(cx + 7, y + 8, cz + 10, 145f, 38f); wait(4);
        });
        step(() -> shot("vk-after-turn", img -> {
            double d = diff(vkStill, img);
            check(d < 0.08, "turning away and back leaves no smear (the denoiser's history)", String.format(Locale.ROOT, "%.3f average difference 4 frames after turning back", d));
        }));
        // frame time over two seconds of this scene
        step(() -> { vkFrameSum = 0; vkFrames = 0; });
        for (int k = 0; k < 40; k++) step(() -> { vkFrameSum += PathTracer.INSTANCE.frameMs; vkFrames++; wait(2); });
        step(() -> {
            double ms = vkFrameSum / Math.max(1, vkFrames);
            if (ms < 33.4) pass("frame time", String.format(Locale.ROOT, "%.1f ms (%.0f fps), Vulkan %.1f ms on the GPU", ms, 1000 / Math.max(ms, 0.01), com.mrmcclean.betapt.render.VkBridge.liveGpuMs));
            else warn("frame time", String.format(Locale.ROOT, "%.1f ms (%.0f fps), Vulkan %.1f ms on the GPU; stages: %s", ms, 1000 / Math.max(ms, 0.01), com.mrmcclean.betapt.render.VkBridge.liveGpuMs, PathTracer.INSTANCE.stageSummary()));
            if (net.minecraftforge.fml.common.Loader.isModLoaded("distanthorizons"))
                check(com.mrmcclean.betapt.compat.DistantHorizonsBridge.active(), "Distant Horizons behind the tracer", com.mrmcclean.betapt.compat.DistantHorizonsBridge.status());
            line("Pictures: vk-blocks-compare.png (Minecraft over traced, each flagged block marked), vk-blocks-night.png, vk-after-turn.png");
        });
    }

    /** Minecraft's own picture of the blocks, looked at again (up to 6 times) while its renderer hasn't drawn most of them yet. */
    private void vkVanillaShot(int x0, int z0, int y, int cols, int sp, int tries) {
        step(() -> shot("vk-blocks-minecraft", vkVanillaCheck(x0, z0, y, cols, sp, tries)));
    }
    private java.util.function.Consumer<BufferedImage> vkVanillaCheck(int x0, int z0, int y, int cols, int sp, int tries) {
        return img -> {
            vkVanilla[0] = img;
            Camera cam = PathTracer.INSTANCE.lastCam;
            if (cam == null || tries >= 6) return;
            int sky = 0, seen = 0;
            for (int i = 0; i < vkStates.size(); i++) {
                seen++;
                if (!stoneAt(img, cam, x0 + (i % cols) * sp + 1.5, y + 0.01, z0 + (i / cols) * sp + 0.5)) sky++;
            }
            if (seen > 0 && sky * 4 > seen) {
                try { Minecraft.getMinecraft().renderGlobal.markBlockRangeForRenderUpdate(x0 - 4, y - 1, z0 - 4, x0 + cols * sp + 4, y + 4, z0 + 40); } catch (Throwable ignored) {}
                if (tries >= 1) try { Minecraft.getMinecraft().renderGlobal.loadRenderers(); } catch (Throwable ignored) {}
                waitUntil(() -> false, 40 + tries * 20); // game ticks: at a high frame rate 90 frames is under a second
                steps.addFirst(() -> shot("vk-blocks-minecraft", vkVanillaCheck(x0, z0, y, cols, sp, tries + 1)));
            }
        };
    }

    /** Each block's look in the traced picture against Minecraft's: colour, brightness, and the pattern (shape and texture). */
    private void vkCompare(BufferedImage tr, int x0, int z0, int y, int cols, int sp) {
        BufferedImage van = vkVanilla[0];
        Camera cam = PathTracer.INSTANCE.lastCam;
        if (van == null || cam == null) { fail("Vulkan block check", "no pictures"); return; }
        int tile = 96, n = vkStates.size();
        BufferedImage sheet = new BufferedImage(Math.min(n, 8) * tile, ((n + 7) / 8) * (tile * 2 + 14), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        int checked = 0, flagged = 0, notDrawn = 0;
        for (int i = 0; i < n; i++) {
            IBlockState st = vkStates.get(i);
            double wx = x0 + (i % cols) * sp + 0.5, wz = z0 + (i / cols) * sp + 0.5;
            int[] c = project(cam, wx, y + 0.5, wz, tr.getWidth(), tr.getHeight());
            int[] e = project(cam, wx + 0.5, y + 0.5, wz, tr.getWidth(), tr.getHeight());
            if (c == null) continue;
            int half = Math.max(6, e == null ? 20 : (int) (Math.hypot(e[0] - c[0], e[1] - c[1]) * 1.6));
            int r = Math.max(2, half / 4);
            double[] a = average(van, c[0], c[1], r), b = average(tr, c[0], c[1], r);
            String problem;
            if (skyish(a) || !stoneAt(van, cam, wx + 1, y + 0.01, wz)) { notDrawn++; problem = checker(tr, c[0], c[1], r) ? "purple/black in the traced picture (no texture)" : null; }
            else if (checker(van, c[0], c[1], r)) {
                // Minecraft draws it with its missing texture (BuildCraft's pipe holder with no pipe in it): nothing to compare
                // against. Its purple and black checker averages too dark for colourProblem's own test for it
                notDrawn++;
                problem = checker(tr, c[0], c[1], r) ? "purple/black in the traced picture (no texture)" : null;
            } else {
                checked++;
                problem = colourProblem(a, b);
                if (problem != null && problem.startsWith("purple") && !checker(tr, c[0], c[1], r)) problem = null;
                if (problem == null) {
                    double pd = patternDiff(van, tr, c[0], c[1], half);
                    if (pd > 0.85) problem = String.format(Locale.ROOT, "shape or texture differs from Minecraft's (pattern difference %.2f)", pd);
                }
                if (problem != null && st.getLightValue() >= 10 && !problem.startsWith("purple")) problem = null; // lights glow when traced: only a missing texture counts
            }
            int tx = (i % 8) * tile, ty = (i / 8) * (tile * 2 + 14);
            g.drawImage(van, tx, ty, tx + tile, ty + tile, c[0] - half, c[1] - half, c[0] + half, c[1] + half, null);
            g.drawImage(tr, tx, ty + tile, tx + tile, ty + 2 * tile, c[0] - half, c[1] - half, c[0] + half, c[1] + half, null);
            g.setColor(problem != null ? Color.RED : Color.WHITE);
            if (problem != null) { flagged++; g.drawRect(tx, ty, tile - 1, tile * 2 - 1); warn("Vulkan block " + name(st), problem); }
            String label = name(st); label = label.substring(label.indexOf(':') + 1);
            g.drawString(label.length() > 15 ? label.substring(0, 15) : label, tx + 2, ty + 2 * tile + 11);
        }
        g.dispose();
        savePng(sheet, new File(dir, "vk-blocks-compare.png"));
        if (checked == 0 || notDrawn * 2 > n) { fail("Vulkan blocks look like Minecraft's", "Minecraft's own picture didn't draw " + notDrawn + " of " + n + " blocks, so they couldn't be compared (vk-blocks-minecraft.png)"); if (checked == 0) return; }
        check(flagged <= checked / 10, "Vulkan blocks look like Minecraft's", (checked - flagged) + " of " + checked + " match" + (notDrawn > 0 ? ", " + notDrawn + " not drawn by Minecraft in time" : ""));
    }

    /**
     * The shift (dx, dy) of picture a against b around a point where their brightness matches best: a few pixels at
     * most (8 on a 2560 wide picture), and none unless it fits clearly better. The two pictures come from the same
     * camera and agree to the pixel; a wide search (it was 66 pixels) found false matches instead, on the repeating
     * cobblestone or where the traced thing is lit differently from Minecraft's, and the wrong patch got compared.
     */
    private static int[] align(BufferedImage a, BufferedImage b, int cx, int cy, int half) {
        double best = 1e18, unshifted = 1e18; int bx = 0, by = 0;
        int step = Math.max(1, half / 6);
        int jump = 1, range = Math.max(3, 8 * a.getWidth() / 2560);
        for (int dy = -range; dy <= range; dy += jump) for (int dx = -range; dx <= range; dx += jump) {
            double s = 0;
            for (int k = 0; k < 49; k++) {
                int px = cx + (k % 7 - 3) * step, py = cy + (k / 7 - 3) * step;
                int qx = px + dx, qy = py + dy;
                if (qx < 0 || qy < 0 || px < 0 || py < 0 || qx >= a.getWidth() || px >= b.getWidth() || qy >= a.getHeight() || py >= b.getHeight()) { s += 1; continue; }
                double d = lum(average(a, qx, qy, 0)) - lum(average(b, px, py, 0));
                s += d * d;
            }
            if (dx == 0 && dy == 0) unshifted = s;
            s += (dx * dx + dy * dy) * 1e-5; // ties: the smaller shift
            if (s < best) { best = s; bx = dx; by = dy; }
        }
        if (best > unshifted * 0.6) return new int[]{0, 0};
        return new int[]{bx, by};
    }

    private static double patternDiffAt(BufferedImage a, BufferedImage b, int ax, int ay, int bx, int by, int half) {
        double[] pa = new double[64], pb = new double[64];
        for (int k = 0; k < 64; k++) {
            int ox = -half + (k % 8) * half / 4 + half / 8, oy = -half + (k / 8) * half / 4 + half / 8;
            pa[k] = lum(average(a, ax + ox, ay + oy, Math.max(1, half / 10)));
            pb[k] = lum(average(b, bx + ox, by + oy, Math.max(1, half / 10)));
        }
        normalise(pa); normalise(pb);
        double d = 0; for (int k = 0; k < 64; k++) d += Math.abs(pa[k] - pb[k]);
        return d / 64;
    }

    /** How differently two pictures are patterned around a point: 8x8 luminance, each normalised (so lighting doesn't count), mean absolute difference. */
    private static double patternDiff(BufferedImage a, BufferedImage b, int cx, int cy, int half) {
        double[] pa = new double[64], pb = new double[64];
        for (int k = 0; k < 64; k++) {
            int px = cx - half + (k % 8) * half / 4 + half / 8, py = cy - half + (k / 8) * half / 4 + half / 8;
            pa[k] = lum(average(a, px, py, Math.max(1, half / 10)));
            pb[k] = lum(average(b, px, py, Math.max(1, half / 10)));
        }
        normalise(pa); normalise(pb);
        double d = 0; for (int k = 0; k < 64; k++) d += Math.abs(pa[k] - pb[k]);
        return d / 64;
    }
    private static void normalise(double[] v) {
        double m = 0, s = 0; for (double x : v) m += x; m /= v.length;
        for (double x : v) s += (x - m) * (x - m); s = Math.sqrt(s / v.length) + 0.02;
        for (int k = 0; k < v.length; k++) v[k] = (v[k] - m) / s;
    }
    /** Average change between two pictures, 0 to 1, on a coarse grid. */
    private static double diff(BufferedImage a, BufferedImage b) {
        if (a == null || b == null) return 1;
        double d = 0; int n = 0;
        for (int gy = 1; gy < 36; gy++) for (int gx = 1; gx < 64; gx++) {
            int x = gx * a.getWidth() / 64, y = gy * a.getHeight() / 36;
            double[] p = average(a, x, y, 1), q = average(b, x, y, 1);
            d += Math.abs(lum(p) - lum(q)); n++;
        }
        return d / n;
    }

    // ------------------------------------------------------------------ eye-level scenes, the sky, and power
    // The gallery and the Vulkan check look down from above. Torches, levers, crops, machines and clouds are seen
    // from the side in the game, so these look at them from eye height, Minecraft's picture beside the traced one.

    private static final class Mark {
        final String label; final double x, y, z;
        Mark(String label, double x, double y, double z) { this.label = label; this.x = x; this.y = y; this.z = z; }
    }

    private static IBlockState state(String id) {
        String[] p = id.split(":");
        Block b = Block.getBlockFromName(p[0] + ":" + p[1]);
        if (b == null || b == net.minecraft.init.Blocks.AIR) return null;
        try { return p.length > 2 ? b.getStateFromMeta(Integer.parseInt(p[2])) : b.getDefaultState(); } catch (Throwable t) { return null; }
    }

    /** Things against a cobblestone wall, looked at from 5 blocks away at eye height (camera facing north). */
    private void scenes(Minecraft mc) {
        final int y = FLOOR_Y + 80;
        // name, then where (x along the wall, z: -1 against it, 0 one block out), then "wall" for one that hangs on a side block
        // 3 apart: a wall torch's side block 2 apart hid the next torch from the camera (a false "differs" for torch:3)
        sceneRow(mc, "Torches and levers from the side", "scene-torches", 1300, y, new String[][]{
                {"minecraft:torch:5", "0", "0"}, {"minecraft:torch:3", "3", "-1"}, {"minecraft:torch:1", "6", "0", "west"}, {"minecraft:torch:2", "9", "0", "east"},
                {"minecraft:redstone_torch:5", "12", "0"}, {"minecraft:redstone_torch:3", "15", "-1"}, {"minecraft:lever:3", "18", "-1"}, {"minecraft:lever:5", "21", "0"}});
        sceneRow(mc, "Plants, ladder and rail from the side", "scene-plants", 1350, y, new String[][]{
                {"minecraft:ladder:3", "0", "-1"}, {"minecraft:wheat:7", "3", "0", "farm"}, {"minecraft:carrots:7", "6", "0", "farm"}, {"minecraft:tallgrass:1", "9", "0", "grass"},
                {"minecraft:red_flower", "12", "0", "grass"}, {"minecraft:reeds", "15", "0", "sand"}, {"minecraft:sapling", "18", "0", "grass"}, {"minecraft:rail", "21", "0"}});
        sceneRow(mc, "Machines from the side (BuildCraft, IC2, Forestry)", "scene-machines", 1400, y, new String[][]{
                {"buildcraftcore:engine:0", "0", "0"}, {"buildcraftcore:engine:1", "2", "0"}, {"buildcraftbuilders:quarry", "4", "0"}, {"buildcraftbuilders:frame", "6", "0"},
                {"buildcrafttransport:pipe_holder", "8", "0"}, {"ic2:blockgenerator:0", "10", "0"}, {"ic2:blockgenerator:1", "12", "0"}, {"ic2:blockcable", "14", "0"},
                {"forestry:engine_electrical:2", "16", "0"}, {"forestry:engine_peat:2", "18", "0"}, {"enderstorage:ender_storage", "20", "0"}, {"buildcraftfactory:tank", "22", "0"},
                {"ic2:blockmachine", "24", "0"}, {"minecraft:furnace", "26", "0"}});
        sceneRow(mc, "Tile-entity blocks from the side (beds, chests, signs)", "scene-tiles", 1550, y, new String[][]{
                {"minecraft:bed:2", "0", "0", "bedhead"}, {"minecraft:chest:2", "3", "0"}, {"minecraft:trapped_chest:2", "6", "0"}, {"minecraft:ender_chest:2", "9", "0"},
                {"ironchest:iron_chest", "12", "0"}, {"minecraft:standing_sign:8", "15", "0"}, {"minecraft:enchanting_table", "18", "0"}, {"minecraft:skull:1", "21", "0"}});
        sceneRow(mc, "BuildCraft pipes from the side", "scene-pipes", 1750, y, new String[][]{
                {"use:buildcrafttransport:pipe_cobble_item", "0", "0"}, {"use:buildcrafttransport:pipe_gold_item", "3", "0"}, {"use:buildcrafttransport:pipe_void_item", "6", "0"},
                {"use:buildcrafttransport:pipe_diamond_item", "9", "0"}, {"use:buildcrafttransport:pipe_wood_power", "12", "0"}, {"use:buildcrafttransport:pipe_gold_fluid", "15", "0"},
                {"use:buildcrafttransport:pipe_iron_item", "18", "0"}, {"use:buildcrafttransport:pipe_obsidian_item", "21", "0"}});
        if (net.minecraftforge.fml.common.Loader.isModLoaded("appliedenergistics2")) {
            sceneRow(mc, "Applied Energistics 2 blocks from the side", "scene-ae2", 1600, y, new String[][]{
                    {"appliedenergistics2:controller", "0", "0"}, {"appliedenergistics2:drive", "3", "0"}, {"appliedenergistics2:chest", "6", "0"}, {"appliedenergistics2:interface", "9", "0"},
                    {"appliedenergistics2:energy_cell", "12", "0"}, {"appliedenergistics2:molecular_assembler", "15", "0"}, {"appliedenergistics2:inscriber", "18", "0"}, {"appliedenergistics2:charger", "21", "0"}});
            sceneRow(mc, "Applied Energistics 2 blocks from the side (2)", "scene-ae2b", 1650, y, new String[][]{
                    {"appliedenergistics2:quartz_ore", "0", "0"}, {"appliedenergistics2:charged_quartz_ore", "3", "0"}, {"appliedenergistics2:sky_stone_block", "6", "0"}, {"appliedenergistics2:quartz_glass", "9", "0"},
                    {"appliedenergistics2:fluix_block", "12", "0"}, {"appliedenergistics2:crafting_unit", "15", "0"}, {"appliedenergistics2:dense_energy_cell", "18", "0"}, {"appliedenergistics2:quartz_fixture", "21", "0"}});
            sceneRow(mc, "Applied Energistics 2 cables and parts from the side", "scene-ae2parts", 1700, y, new String[][]{
                    {"ae2:cableGlass", "0", "0"}, {"ae2:cableCovered", "3", "0"}, {"ae2:cableSmart", "6", "0"}, {"ae2:cableDenseSmart", "9", "0"},
                    {"ae2:terminal", "12", "0"}, {"ae2:importBus", "15", "0"}, {"ae2:storageBus", "18", "0"}, {"ae2:monitor", "21", "0"}});
        }
        sceneRow(mc, "Nether blocks from the side", "scene-nether", 1500, y, new String[][]{
                {"minecraft:netherrack", "0", "0"}, {"minecraft:nether_brick", "2", "0"}, {"minecraft:soul_sand", "4", "0"}, {"minecraft:glowstone", "6", "0"},
                {"minecraft:quartz_ore", "8", "0"}, {"minecraft:nether_wart:3", "10", "0", "soul"}, {"minecraft:torch:5", "12", "0"}, {"minecraft:magma", "14", "0"}});
    }

    private void sceneRow(Minecraft mc, String title, String file, int x0, int y, String[][] items) {
        final int z0 = 0;
        List<Mark> marks = new ArrayList<>();
        final BufferedImage[] tr = new BufferedImage[1];
        final Camera[] cam = new Camera[1];
        step(() -> {
            line("");
            line("== " + title);
            int width = 0;
            for (String[] it : items) width = Math.max(width, Integer.parseInt(it[1]) + 2);
            final int w0 = width;
            server(w -> {
                for (int x = x0 - 4; x < x0 + w0 + 4; x++) for (int z = z0 - 3; z < z0 + 10; z++) {
                    set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.STONE.getDefaultState());
                    for (int yy = y; yy < y + 5; yy++) set(w, new BlockPos(x, yy, z), (z == z0 - 2) ? net.minecraft.init.Blocks.COBBLESTONE.getDefaultState() : net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                for (String[] it : items) {
                    if (it[0].startsWith("use:")) { // an item a player places (BuildCraft pipes): two in a row, so the join shows
                        BlockPos q = new BlockPos(x0 + Integer.parseInt(it[1]), y, z0 + Integer.parseInt(it[2]));
                        net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(it[0].substring(4));
                        if (item == null) { line("(not in this pack: " + it[0].substring(4) + ")"); continue; }
                        EntityPlayerMP pl = w.getMinecraftServer().getPlayerList().getPlayers().get(0);
                        for (BlockPos c : new BlockPos[]{q, q.east()}) try {
                            net.minecraft.item.ItemStack s = new net.minecraft.item.ItemStack(item);
                            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, s);
                            s.onItemUse(pl, w, c.down(), net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.util.EnumFacing.UP, 0.5f, 1f, 0.5f);
                        } catch (Throwable ex) { line("(couldn't place " + it[0].substring(4) + ": " + ex + ")"); }
                        pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.item.ItemStack.EMPTY);
                        if (w.isAirBlock(q)) { line("(" + it[0].substring(4) + " didn't place)"); continue; }
                        synchronized (marks) { marks.add(new Mark(it[0].substring(it[0].indexOf(':', 4) + 1), q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5)); }
                        continue;
                    }
                    if (it[0].startsWith("ae2:")) {
                        BlockPos q = new BlockPos(x0 + Integer.parseInt(it[1]), y, z0 + Integer.parseInt(it[2]));
                        String got = ae2Part(w, q, it[0].substring(4));
                        if (got != null) { line("(AE2 " + it[0].substring(4) + ": " + got + ")"); continue; }
                        synchronized (marks) { marks.add(new Mark(it[0].substring(4), q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5)); }
                        continue;
                    }
                    IBlockState st = state(it[0]);
                    if (st == null) { line("(not in this pack: " + it[0] + ")"); continue; }
                    BlockPos q = new BlockPos(x0 + Integer.parseInt(it[1]), y, z0 + Integer.parseInt(it[2]));
                    String need = it.length > 3 ? it[3] : "";
                    if (need.equals("west")) set(w, q.west(), net.minecraft.init.Blocks.COBBLESTONE.getDefaultState());
                    if (need.equals("east")) set(w, q.east(), net.minecraft.init.Blocks.COBBLESTONE.getDefaultState());
                    if (need.equals("farm")) set(w, q.down(), net.minecraft.init.Blocks.FARMLAND.getDefaultState());
                    if (need.equals("grass")) set(w, q.down(), net.minecraft.init.Blocks.GRASS.getDefaultState());
                    if (need.equals("sand")) { set(w, q.down(), net.minecraft.init.Blocks.SAND.getDefaultState()); set(w, q.down().east(), net.minecraft.init.Blocks.WATER.getDefaultState()); }
                    if (need.equals("soul")) set(w, q.down(), net.minecraft.init.Blocks.SOUL_SAND.getDefaultState());
                    if (need.equals("bedhead")) try { w.setBlockState(q.north(), net.minecraft.init.Blocks.BED.getStateFromMeta(10), 2 | 16); } catch (Throwable ignored) {}
                    try { w.setBlockState(q, st, 2 | 16); } catch (Throwable t) { line("(could not place " + it[0] + ": " + t + ")"); continue; }
                    double my = st.isFullCube() ? 0.5 : st.getBlock() instanceof net.minecraft.block.BlockTorch ? 0.45 : 0.35;
                    synchronized (marks) { marks.add(new Mark(it[0].replace("minecraft:", ""), q.getX() + 0.5, q.getY() + my, q.getZ() + 0.5)); }
                }
            });
            line(marks.size() + " things in view");
            command("time set 6000");
            // far enough back for the whole row to fit across the picture (70 degree view)
            double aspect = (double) mc.displayWidth / Math.max(1, mc.displayHeight);
            double back = Math.max(6.5, (w0 / 2.0 + 1.5) / (Math.tan(Math.toRadians(35)) * aspect) + 1);
            lock(x0 + w0 / 2.0, y + 1.62, z0 + back, 180f, 8f);
            tracer(true);
            waitUntil(() -> false, 50);
        });
        step(() -> wait(50));
        step(() -> shot(file + "-traced", img -> { tr[0] = img; cam[0] = copyCam(PathTracer.INSTANCE.lastCam); }));
        step(() -> {
            tracer(false);
            try { mc.renderGlobal.markBlockRangeForRenderUpdate(x0 - 8, y - 2, z0 - 8, x0 + 40, y + 8, z0 + 12); } catch (Throwable ignored) {}
            waitUntil(() -> false, 50);
        });
        sceneVanilla(title, file, tr, cam, marks, 0);
    }

    /**
     * An AE2 cable run (2 long, so the join shows) or a part on a glass cable at q, through AE2's own placing code as
     * a player would. Null when placed, else why not.
     */
    private static String ae2Part(WorldServer w, BlockPos q, String kind) {
        try {
            Object api = Class.forName("appeng.api.AEApi").getMethod("instance").invoke(null);
            Object parts = Class.forName("appeng.api.IAppEngApi").getMethod("definitions").invoke(api);
            parts = Class.forName("appeng.api.definitions.IDefinitions").getMethod("parts").invoke(parts);
            Class<?> ipParts = Class.forName("appeng.api.definitions.IParts"), colored = Class.forName("appeng.api.util.AEColoredItemDefinition");
            Class<?> color = Class.forName("appeng.api.util.AEColor");
            Object transparent = Enum.valueOf((Class) color, "TRANSPARENT");
            Object helper = Class.forName("appeng.api.IAppEngApi").getMethod("partHelper").invoke(api);
            java.lang.reflect.Method place = Class.forName("appeng.api.parts.IPartHelper").getMethod("placeBus", net.minecraft.item.ItemStack.class, BlockPos.class,
                    net.minecraft.util.EnumFacing.class, net.minecraft.entity.player.EntityPlayer.class, net.minecraft.util.EnumHand.class, net.minecraft.world.World.class);
            net.minecraft.entity.player.EntityPlayer pl = w.getMinecraftServer().getPlayerList().getPlayers().get(0);
            boolean cable = kind.startsWith("cable");
            Object def = ipParts.getMethod(cable ? kind : "cableGlass").invoke(parts);
            net.minecraft.item.ItemStack cs = (net.minecraft.item.ItemStack) colored.getMethod("stack", color, int.class).invoke(def, transparent, 1);
            // the cable (and one east of it), clicked onto the floor below
            for (BlockPos c : new BlockPos[]{q, q.east()}) place.invoke(helper, cs.copy(), c.down(), net.minecraft.util.EnumFacing.UP, pl, net.minecraft.util.EnumHand.MAIN_HAND, w);
            if (cable) return w.getTileEntity(q) != null ? null : "cable not placed";
            Object pd = ipParts.getMethod(kind).invoke(parts);
            java.util.Optional<?> ps = (java.util.Optional<?>) Class.forName("appeng.api.definitions.IItemDefinition").getMethod("maybeStack", int.class).invoke(pd, 1);
            if (!ps.isPresent()) return "part disabled";
            // the part on the cable's side facing the camera (south)
            Object r = place.invoke(helper, ((net.minecraft.item.ItemStack) ps.get()).copy(), q, net.minecraft.util.EnumFacing.SOUTH, pl, net.minecraft.util.EnumHand.MAIN_HAND, w);
            return String.valueOf(r).equals("SUCCESS") || w.getTileEntity(q) != null ? null : "part not placed (" + r + ")";
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            return "failed: " + c;
        }
    }

    private static Camera copyCam(Camera c) {
        if (c == null) return null;
        Camera k = new Camera();
        k.x = c.x; k.y = c.y; k.z = c.z; k.fx = c.fx; k.fy = c.fy; k.fz = c.fz; k.rx = c.rx; k.ry = c.ry; k.rz = c.rz;
        k.ux = c.ux; k.uy = c.uy; k.uz = c.uz; k.tanHalfFov = c.tanHalfFov;
        return k;
    }

    /** Minecraft's picture of a scene, taken again (up to 6 times) until its renderer has drawn the wall; then compared. */
    private void sceneVanilla(String title, String file, BufferedImage[] tr, Camera[] cam, List<Mark> marks, int tries) {
        step(() -> shot(file + "-minecraft", van -> {
            Camera c = cam[0];
            if (c == null || tr[0] == null) { fail(title, "no traced picture or camera"); tracer(true); return; }
            // the wall right behind the middle of the row: grey cobblestone if Minecraft drew it, sky if not
            int drawn = 0, tried = 0;
            for (Mark m : marks) {
                int[] p = project(c, m.x + 1.0, Math.floor(m.y) + 2.5, -0.98, van.getWidth(), van.getHeight()); // the wall's face (rows sit at z 0)
                if (p == null) continue;
                tried++;
                double[] a = average(van, p[0], p[1], 3);
                if (!skyish(a) && lum(a) > 0.06) drawn++;
            }
            if (tried == 0 || drawn * 2 < tried) {
                if (tries < 5) {
                    Minecraft mc = Minecraft.getMinecraft();
                    try { mc.renderGlobal.markBlockRangeForRenderUpdate((int) c.x - 40, (int) c.y - 6, (int) c.z - 12, (int) c.x + 40, (int) c.y + 8, (int) c.z + 6); } catch (Throwable ignored) {}
                    if (tries >= 2) try { mc.renderGlobal.loadRenderers(); } catch (Throwable ignored) {}
                    waitUntil(() -> false, 40 + tries * 20);
                    final int t2 = tries + 1;
                    steps.addFirst(() -> sceneVanilla(title, file, tr, cam, marks, t2));
                    return;
                }
                fail(title + ": Minecraft's own picture", "Minecraft never drew the scene (" + drawn + " of " + tried + " wall spots drawn after 6 tries), nothing to compare: see " + file + "-minecraft.png");
                tracer(true);
                return;
            }
            compareMarks(title, file, van, tr[0], c, marks);
            tracer(true);
        }));
    }

    /** Each marked thing in Minecraft's picture against the traced one: colour, brightness, shape. A sheet shows them all. */
    private void compareMarks(String title, String file, BufferedImage van, BufferedImage tr, Camera cam, List<Mark> marks) {
        int tile = 120, n = marks.size(), flagged = 0, checked = 0;
        BufferedImage sheet = new BufferedImage(Math.max(1, Math.min(n, 8)) * tile, Math.max(1, (n + 7) / 8) * (tile * 2 + 14), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        for (int i = 0; i < n; i++) {
            Mark m = marks.get(i);
            int[] c = project(cam, m.x, m.y, m.z, tr.getWidth(), tr.getHeight());
            int[] e = project(cam, m.x + 0.5, m.y, m.z, tr.getWidth(), tr.getHeight());
            if (c == null) { warn(title + ": " + m.label, "out of view"); continue; }
            int half = Math.max(10, e == null ? 30 : (int) (Math.hypot(e[0] - c[0], e[1] - c[1]) * 1.3));
            int r = Math.max(2, half / 5);
            // Minecraft's picture can sit a pixel or two off the traced one: line the two up around this thing first
            int[] sh = align(van, tr, c[0], c[1], half);
            int vx = c[0] + sh[0], vy = c[1] + sh[1];
            double[] a = average(van, vx, vy, r), b = average(tr, c[0], c[1], r);
            // a texture that is itself purple and black (BuildCraft's void pipe) is no missing texture: only when Minecraft's shows none near
            double[] vavg = average(van, vx, vy, half / 2);
            boolean vanPurple = vavg[0] > 0.15 && vavg[2] > 0.15 && vavg[1] < 0.7 * Math.min(vavg[0], vavg[2]); // a purple texture in Minecraft's picture too (void pipe)
            boolean missing = checker(tr, c[0], c[1], r) && !checker(van, vx, vy, half) && !vanPurple;
            String problem = missing ? "purple/black in the traced picture (no texture)" : colourProblem(a, b);
            if (problem != null && problem.startsWith("purple") && !missing) problem = null;
            // and part by part: a 3x3 of patches, so a wrong part (a terminal's screen drawn dark) shows even when the middle matches
            if (problem == null) {
                int bad = 0; String first = null;
                for (int gy = -1; gy <= 1; gy++) for (int gx = -1; gx <= 1; gx++) {
                    int px = c[0] + gx * half / 2, py = c[1] + gy * half / 2;
                    String p2 = colourProblem(average(van, px + sh[0], py + sh[1], Math.max(2, half / 6)), average(tr, px, py, Math.max(2, half / 6)));
                    if (p2 != null && !p2.startsWith("much brighter") && !p2.startsWith("purple")) { bad++; if (first == null) first = p2; }
                }
                if (bad >= 5) problem = bad + " of 9 parts differ, e.g. " + first;
            }
            double pd = patternDiffAt(van, tr, vx, vy, c[0], c[1], half);
            if (problem == null && pd > 0.8) problem = String.format(Locale.ROOT, "shape or texture differs from Minecraft's (pattern difference %.2f)", pd);
            // lights glow when traced: brighter is fine, only shape and missing textures count
            if (problem != null && problem.startsWith("much brighter")) problem = null;
            checked++;
            int tx = (i % 8) * tile, ty = (i / 8) * (tile * 2 + 14);
            g.drawImage(van, tx, ty, tx + tile, ty + tile, vx - half, vy - half, vx + half, vy + half, null);
            g.drawImage(tr, tx, ty + tile, tx + tile, ty + 2 * tile, c[0] - half, c[1] - half, c[0] + half, c[1] + half, null);
            g.setColor(problem != null ? Color.RED : Color.WHITE);
            if (problem != null) { flagged++; g.drawRect(tx, ty, tile - 1, tile * 2 - 1); fail(title + ": " + m.label, problem); }
            String label = m.label.length() > 18 ? m.label.substring(0, 18) : m.label;
            g.drawString(label, tx + 2, ty + 2 * tile + 11);
        }
        g.dispose();
        savePng(sheet, new File(dir, file + "-compare.png"));
        if (checked > 0) check(flagged == 0, title + " look like Minecraft's", (checked - flagged) + " of " + checked + " match (" + file + "-compare.png: Minecraft on top, traced below)");
    }

    /** Clouds and sky from the ground with Minecraft's fancy clouds on: the traced picture's sky against Minecraft's. */
    private void sky(Minecraft mc) {
        final int x0 = 1700, z0 = 0;
        final BufferedImage[] van = new BufferedImage[1];
        step(() -> {
            line("");
            line("== Clouds and sky from the ground");
            mc.gameSettings.clouds = 2;
            // Minecraft's clouds alone in its picture: with the tracer off Distant Horizons would add its own layer
            com.mrmcclean.betapt.compat.DistantHorizonsBridge.hold = true;
            command("time set 6000");
            lock(x0 + 0.5, 6.62, z0 + 0.5, 180f, -28f);
            tracer(false);
            waitUntil(() -> false, 60);
        });
        step(() -> wait(30));
        step(() -> shot("sky-minecraft", img -> van[0] = img));
        step(() -> { tracer(true); wait(60); });
        step(() -> shot("sky-traced", img -> {
            com.mrmcclean.betapt.compat.DistantHorizonsBridge.hold = false;
            BufferedImage a = van[0];
            if (a == null) { fail("clouds", "no Minecraft picture"); return; }
            int w = img.getWidth(), h = img.getHeight(), top = h * 45 / 100;
            int cloudA = 0, cloudB = 0, both = 0, specks = 0, n = 0, sky = 0;
            BufferedImage d = new BufferedImage((w + 1) / 2, (top + 1) / 2, BufferedImage.TYPE_INT_RGB);
            for (int yy = 0; yy < top; yy += 2) for (int xx = 0; xx < w; xx += 2) {
                double[] p = average(a, xx, yy, 0), q = average(img, xx, yy, 0);
                boolean ca = cloudy(p), cb = cloudy(q);
                n++;
                if (ca) cloudA++; if (cb) cloudB++; if (ca && cb) both++;
                if (skyish(p) || ca) {
                    sky++;
                    // something dark where Minecraft shows sky or cloud: a speck the tracer (or what's drawn over it) put there
                    if (lum(q) < 0.25 && lum(p) > 0.45) { specks++; d.setRGB(xx / 2, yy / 2, 0xFF0000); continue; }
                }
                d.setRGB(xx / 2, yy / 2, ca == cb ? (ca ? 0xFFFFFF : 0x4060A0) : 0xFFFF00);
            }
            savePng(d, new File(dir, "sky-diff.png"));
            double union = cloudA + cloudB - both, iou = union <= 0 ? 1 : both / union;
            line(String.format(Locale.ROOT, "Cloud cover: Minecraft %.1f%%, traced %.1f%%, overlap %.2f; dark specks in the sky %d of %d", 100.0 * cloudA / n, 100.0 * cloudB / n, iou, specks, sky));
            if (cloudA < n / 50) warn("clouds from below", "Minecraft's picture shows hardly any cloud here, so the cloud check means little");
            else check(iou > 0.75, "clouds from below look like Minecraft's", String.format(Locale.ROOT, "overlap %.2f (sky-diff.png: yellow where they differ)", iou));
            check(specks * 1000 < Math.max(1, sky) * 2, "no dark specks in the sky", specks + " dark pixels where Minecraft shows sky or cloud (sky-diff.png: red)");
            mc.gameSettings.clouds = 0;
        }));
    }

    // ---- photo mode: stills added up from many samples, depth of field, the shot's own time of day

    private void photo(Minecraft mc) {
        final int x0 = 2300, z0 = 0;
        final File[] shots = new File[6];
        final double[] noise64 = new double[1];
        final Object[] kept = new Object[4];
        step(() -> {
            line("");
            line("== Photo mode");
            command("time set 6000");
            photoScene(x0, z0);
            lock(x0 + 0.5, 4.0, z0 + 0.5, 0f, 0f);
            kept[0] = com.mrmcclean.betapt.render.PhotoMode.samples; kept[1] = com.mrmcclean.betapt.render.PhotoMode.aperture;
            kept[2] = com.mrmcclean.betapt.render.PhotoMode.sunTime; kept[3] = com.mrmcclean.betapt.render.PhotoMode.enabled;
            waitForPhotoScene(mc, x0, z0);
        });
        step(() -> wait(120));
        step(() -> {
            com.mrmcclean.betapt.render.PhotoMode.enabled = true;
            com.mrmcclean.betapt.render.PhotoMode.samples = 64;
            com.mrmcclean.betapt.render.PhotoMode.aperture = 0f;
            com.mrmcclean.betapt.render.PhotoMode.sunTime = -1;
            File before = com.mrmcclean.betapt.render.PhotoMode.lastSaved;
            mc.displayGuiScreen(new com.mrmcclean.betapt.gui.PhotoScreen());
            check(com.mrmcclean.betapt.render.PhotoMode.active(), "photo mode opens", "");
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != before, 20 * 120);
        });
        step(() -> {
            shots[0] = photoShot(shots, 0, "first still");
            float f = com.mrmcclean.betapt.render.PhotoMode.focus;
            check(f > 8.5f && f < 10.5f, "focus on what the crosshair hits", String.format(Locale.ROOT, "%.2f blocks (the pillar's face is 9.5 away)", f));
            com.mrmcclean.betapt.render.PhotoMode.restart(); // the same picture again, from new random samples
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != shots[0], 20 * 120);
        });
        step(() -> {
            photoShot(shots, 1, "second still");
            BufferedImage a = readPng(shots[0]), b = readPng(shots[1]);
            if (a == null || b == null) { fail("photo stills to compare", "missing"); return; }
            check(a.getWidth() == mc.displayWidth && a.getHeight() == mc.displayHeight, "photo at the window's full size", a.getWidth() + "x" + a.getHeight());
            double lum = meanLum(a);
            check(lum > 0.08, "photo shows the scene", String.format(Locale.ROOT, "mean brightness %.2f", lum));
            // two stills of 64 samples each, from different random numbers, against two of 4 samples: the noise left
            // (and the grass texture's shimmer between random sub-pixel spots) should fall about as 1 / sqrt(samples)
            noise64[0] = meanDiff(a, b, 0, 0, a.getWidth(), a.getHeight());
            com.mrmcclean.betapt.render.PhotoMode.samples = 4;
            com.mrmcclean.betapt.render.PhotoMode.restart();
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != shots[1], 20 * 60);
        });
        step(() -> {
            shots[4] = com.mrmcclean.betapt.render.PhotoMode.lastSaved;
            com.mrmcclean.betapt.render.PhotoMode.restart();
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != shots[4], 20 * 60);
        });
        step(() -> {
            shots[5] = com.mrmcclean.betapt.render.PhotoMode.lastSaved;
            BufferedImage e = readPng(shots[4]), f = readPng(shots[5]);
            double d4 = e == null || f == null ? 0 : meanDiff(e, f, 0, 0, e.getWidth(), e.getHeight());
            check(d4 > 0 && noise64[0] < d4 / 2.5, "photo adds up to a noise-free still",
                    String.format(Locale.ROOT, "difference between two stills: %.4f at 64 samples, %.4f at 4 samples", noise64[0], d4));
            com.mrmcclean.betapt.render.PhotoMode.samples = 64;
            com.mrmcclean.betapt.render.PhotoMode.aperture = 0.2f;
            com.mrmcclean.betapt.render.PhotoMode.restart();
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != shots[5], 20 * 120);
        });
        step(() -> {
            photoShot(shots, 2, "still with depth of field");
            BufferedImage a = readPng(shots[0]), c = readPng(shots[2]);
            if (a == null || c == null) { fail("depth of field", "missing still"); return; }
            int w = a.getWidth(), h = a.getHeight(), r = Math.max(4, h / 40);
            double centre = meanDiff(a, c, w / 2 - r, h / 2 - r, w / 2 + r, h / 2 + r), whole = meanDiff(a, c, 0, 0, w, h);
            check(centre < 0.04 && whole > centre * 1.5, "depth of field: the focused pillar stays sharp, the rest blurs",
                    String.format(Locale.ROOT, "difference to the sharp still: centre %.4f, whole picture %.4f", centre, whole));
            com.mrmcclean.betapt.render.PhotoMode.sunTime = 12500;
            com.mrmcclean.betapt.render.PhotoMode.timeOverride = 12500;
            waitUntil(() -> com.mrmcclean.betapt.render.PhotoMode.lastSaved != shots[2], 20 * 120);
        });
        step(() -> {
            photoShot(shots, 3, "still at sunset");
            long t = mc.world.getWorldTime();
            check(t == 12500, "photo holds its own time of day", "world time " + t + " during the shot");
            BufferedImage a = readPng(shots[2]), d = readPng(shots[3]);
            if (a != null && d != null) {
                double diff = meanDiff(a, d, 0, 0, a.getWidth(), a.getHeight());
                check(diff > 0.02, "the sun setting changes the still", String.format(Locale.ROOT, "mean difference %.4f", diff));
            }
            mc.displayGuiScreen(null);
            wait(5);
        });
        step(() -> {
            check(!com.mrmcclean.betapt.render.PhotoMode.active(), "photo mode closes", "");
            // the client's clock runs on by itself between the server's time packets: within a few seconds of 6000
            check(Math.abs(mc.world.getWorldTime() - 6000) < 100, "the world's time comes back after the photo", "world time " + mc.world.getWorldTime());
            com.mrmcclean.betapt.render.PhotoMode.samples = (Integer) kept[0];
            com.mrmcclean.betapt.render.PhotoMode.aperture = (Float) kept[1];
            com.mrmcclean.betapt.render.PhotoMode.sunTime = (Integer) kept[2];
            com.mrmcclean.betapt.render.PhotoMode.enabled = (Boolean) kept[3];
            com.mrmcclean.betapt.config.PtSettings.save();
            locked = false;
        });
    }

    /** Three pillars at 3, 10 and 25 blocks (brick, stone brick under glowstone, log) for the photo and time-lapse parts. */
    private void photoScene(int x0, int z0) {
        server(w -> {
            for (int x = x0 - 6; x <= x0 + 6; x++) for (int z = z0 - 2; z <= z0 + 30; z++) for (int y = 4; y < 10; y++) set(w, new BlockPos(x, y, z), net.minecraft.init.Blocks.AIR.getDefaultState());
            for (int y = 4; y < 7; y++) {
                set(w, new BlockPos(x0 - 1, y, z0 + 3), net.minecraft.init.Blocks.BRICK_BLOCK.getDefaultState());      // near: out of focus
                set(w, new BlockPos(x0, y, z0 + 10), net.minecraft.init.Blocks.STONEBRICK.getDefaultState());        // where the crosshair is
                set(w, new BlockPos(x0 + 2, y, z0 + 25), net.minecraft.init.Blocks.LOG.getDefaultState());           // far
            }
            set(w, new BlockPos(x0, 7, z0 + 10), net.minecraft.init.Blocks.GLOWSTONE.getDefaultState());
        });
    }

    /** Waits until the scene is on the client: photo mode and time-lapse pause the game, and with it the server sending chunks. */
    private void waitForPhotoScene(Minecraft mc, int x0, int z0) {
        waitUntil(() -> mc.world != null && !mc.world.isAirBlock(new BlockPos(x0 + 2, 5, z0 + 25)) && !mc.world.isAirBlock(new BlockPos(x0, 5, z0 + 10)), 20 * 30);
    }

    // ---- time-lapse: keyframes from noon to midnight past the pillars, a picture per frame, then the MP4

    private void timeLapse(Minecraft mc) {
        final int x0 = 2300, z0 = 0;
        final Object[] kept = new Object[6];
        final List<com.mrmcclean.betapt.render.TimeLapse.Key> keptKeys = new ArrayList<>();
        final double[] start = new double[3];
        step(() -> {
            line("");
            line("== Time-lapse");
            command("time set 6000");
            photoScene(x0, z0);
            lock(x0 + 0.5, 4.0, z0 - 2.5, 0f, 0f);
            waitForPhotoScene(mc, x0, z0);
        });
        step(() -> wait(120));
        step(() -> {
            locked = false; // the recording moves the camera itself
            com.mrmcclean.betapt.render.TimeLapse.ensureLoaded();
            keptKeys.addAll(com.mrmcclean.betapt.render.TimeLapse.keys);
            kept[0] = com.mrmcclean.betapt.render.TimeLapse.enabled; kept[1] = com.mrmcclean.betapt.render.TimeLapse.frames;
            kept[2] = com.mrmcclean.betapt.render.TimeLapse.video; kept[3] = com.mrmcclean.betapt.render.PhotoMode.samples;
            kept[4] = com.mrmcclean.betapt.render.PhotoMode.aperture; kept[5] = com.mrmcclean.betapt.render.PhotoMode.sunTime;
            com.mrmcclean.betapt.render.TimeLapse.enabled = true;
            com.mrmcclean.betapt.render.TimeLapse.frames = 6;
            com.mrmcclean.betapt.render.TimeLapse.video = true;
            com.mrmcclean.betapt.render.PhotoMode.samples = 16;
            com.mrmcclean.betapt.render.PhotoMode.aperture = 0f;
            com.mrmcclean.betapt.render.PhotoMode.sunTime = -1;
            // the keyframes only in memory (the player's own keyframe file is left alone)
            com.mrmcclean.betapt.render.TimeLapse.keys.clear();
            com.mrmcclean.betapt.render.TimeLapse.keys.add(new com.mrmcclean.betapt.render.TimeLapse.Key(x0 + 0.5, 4.0, z0 - 2.5, 0f, 0f, 6000));
            com.mrmcclean.betapt.render.TimeLapse.keys.add(new com.mrmcclean.betapt.render.TimeLapse.Key(x0 + 3.5, 5.0, z0 + 4.5, 20f, 5f, 12000));
            com.mrmcclean.betapt.render.TimeLapse.keys.add(new com.mrmcclean.betapt.render.TimeLapse.Key(x0 - 1.5, 6.0, z0 + 6.5, -30f, 10f, 18000));
            start[0] = mc.player.posX; start[1] = mc.player.posY; start[2] = mc.player.posZ;
            String m = com.mrmcclean.betapt.render.TimeLapse.start(mc);
            check(com.mrmcclean.betapt.render.TimeLapse.running(), "time-lapse starts", m);
            waitUntil(() -> !com.mrmcclean.betapt.render.TimeLapse.running(), 20 * 180);
        });
        step(() -> {
            File d = com.mrmcclean.betapt.render.TimeLapse.lastDir;
            check(!com.mrmcclean.betapt.render.TimeLapse.running(), "time-lapse finishes", com.mrmcclean.betapt.render.TimeLapse.status);
            int n = 0;
            double first = -1, last = -1;
            for (int i = 1; i <= 6; i++) {
                File f = new File(d, String.format(Locale.ROOT, "frame_%04d.png", i));
                BufferedImage img = readPng(f);
                if (img == null) continue;
                n++;
                double l = meanLum(img);
                if (i == 1) first = l;
                if (i == 6) last = l;
                try { java.nio.file.Files.copy(f.toPath(), new File(dir, "timelapse-" + i + ".png").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
            }
            check(n == 6, "time-lapse pictures saved, numbered", n + " of 6 in " + (d == null ? "?" : d.getName()));
            check(first > 0 && last >= 0 && last < first * 0.8, "the time-lapse goes from noon to midnight",
                    String.format(Locale.ROOT, "mean brightness first %.2f, last %.2f", first, last));
            double moved = Math.abs(mc.player.posX - start[0]) + Math.abs(mc.player.posY - start[1]) + Math.abs(mc.player.posZ - start[2]);
            check(moved < 0.01, "the camera is back where it was", String.format(Locale.ROOT, "%.3f blocks off", moved));
            check(Math.abs(mc.world.getWorldTime() - 6000) < 100, "the world's time comes back after the time-lapse", "world time " + mc.world.getWorldTime());
            waitUntil(() -> !com.mrmcclean.betapt.render.TimeLapse.encoding, 20 * 90);
        });
        step(() -> {
            File v = com.mrmcclean.betapt.render.TimeLapse.lastVideo;
            String st = com.mrmcclean.betapt.render.TimeLapse.status;
            if (st.startsWith("No ffmpeg")) warn("time-lapse video", st);
            else check(v != null && v.isFile() && v.length() > 1000, "time-lapse video made by ffmpeg", st + (v != null ? ", " + v.length() / 1024 + " KB" : ""));
            com.mrmcclean.betapt.render.TimeLapse.keys.clear();
            com.mrmcclean.betapt.render.TimeLapse.keys.addAll(keptKeys);
            com.mrmcclean.betapt.render.TimeLapse.enabled = (Boolean) kept[0]; com.mrmcclean.betapt.render.TimeLapse.frames = (Integer) kept[1];
            com.mrmcclean.betapt.render.TimeLapse.video = (Boolean) kept[2]; com.mrmcclean.betapt.render.PhotoMode.samples = (Integer) kept[3];
            com.mrmcclean.betapt.render.PhotoMode.aperture = (Float) kept[4]; com.mrmcclean.betapt.render.PhotoMode.sunTime = (Integer) kept[5];
            com.mrmcclean.betapt.config.PtSettings.save();
        });
    }

    // ---- machine light: a dark stone room at midnight with a running IC2 iron furnace, a powered BuildCraft engine and
    // a tank of lava; the light the tracer sees (its scene average before exposure) with Machine light off and on

    private void machineLight(Minecraft mc) {
        final int x0 = 2500, z0 = 0;
        final BlockPos furnace = new BlockPos(x0 - 2, 4, z0 + 2), engine = new BlockPos(x0, 4, z0 + 2), tank = new BlockPos(x0 + 2, 4, z0 + 2);
        final double[] off = new double[1];
        final boolean[] kept = new boolean[1];
        final String[] placed = new String[3];
        step(() -> {
            line("");
            line("== Machine light");
            kept[0] = com.mrmcclean.betapt.render.ModLights.enabled;
            com.mrmcclean.betapt.render.ModLights.enabled = false;
            command("time set 18000");
            server(w -> {
                for (int x = x0 - 5; x <= x0 + 5; x++) for (int z = z0 - 5; z <= z0 + 5; z++) for (int y = 4; y <= 9; y++) {
                    boolean shell = Math.abs(x - x0) == 5 || Math.abs(z - z0) == 5 || y == 9;
                    set(w, new BlockPos(x, y, z), shell ? net.minecraft.init.Blocks.STONE.getDefaultState() : net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                IBlockState f = machineState(w, "ic2.", "IronFurnace"), e = machineState(w, "buildcraft.", "TileEngineRedstone"), t = machineState(w, "buildcraft.", "TileTank");
                placed[0] = f == null ? null : f.toString(); placed[1] = e == null ? null : e.toString(); placed[2] = t == null ? null : t.toString();
                if (f != null) set(w, furnace, f);
                if (e != null) set(w, engine, e);
                if (t != null) set(w, tank, t);
            });
            lock(x0 + 0.5, 4.0, z0 - 3.5, 0f, 12f);
            waitUntil(() -> mc.world != null && !mc.world.isAirBlock(tank) && !mc.world.isAirBlock(furnace), 20 * 30);
        });
        step(() -> {
            check(placed[0] != null, "IC2 Classic iron furnace placed", String.valueOf(placed[0]));
            check(placed[1] != null, "BuildCraft redstone engine placed", String.valueOf(placed[1]));
            check(placed[2] != null, "BuildCraft tank placed", String.valueOf(placed[2]));
            server(w -> {
                // the furnace runs on coal with ore to smelt; the engine has its redstone block; the tank gets lava
                TileEntity fte = w.getTileEntity(furnace), tte = w.getTileEntity(tank), ete = w.getTileEntity(engine);
                // the furnace: ore from the top and coal from a side, as hoppers or pipes would put them in
                if (fte != null) {
                    net.minecraftforge.common.capabilities.Capability<net.minecraftforge.items.IItemHandler> ic = net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
                    net.minecraft.item.ItemStack ore = new net.minecraft.item.ItemStack(net.minecraft.init.Blocks.IRON_ORE, 64), coal = new net.minecraft.item.ItemStack(net.minecraft.init.Items.COAL, 64);
                    for (net.minecraft.util.EnumFacing side : new net.minecraft.util.EnumFacing[]{net.minecraft.util.EnumFacing.UP, null, net.minecraft.util.EnumFacing.NORTH, net.minecraft.util.EnumFacing.EAST, net.minecraft.util.EnumFacing.DOWN}) {
                        net.minecraftforge.items.IItemHandler h = fte.hasCapability(ic, side) ? fte.getCapability(ic, side) : null;
                        if (h == null) continue;
                        if (!ore.isEmpty()) ore = net.minecraftforge.items.ItemHandlerHelper.insertItem(h, ore, false);
                        if (!coal.isEmpty()) coal = net.minecraftforge.items.ItemHandlerHelper.insertItem(h, coal, false);
                    }
                    fte.markDirty();
                }
                // the tank: lava through its fluid handler, then sent to the client as a pipe or bucket would
                if (tte != null && tte.hasCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null)) {
                    tte.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null)
                            .fill(new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.LAVA, 16000), true);
                    tte.markDirty();
                    IBlockState ts = w.getBlockState(tank);
                    w.notifyBlockUpdate(tank, ts, ts, 3);
                }
                // the engine: its redstone block placed with neighbour updates, so it hears the signal
                if (ete != null) {
                    w.setBlockState(engine.down(), net.minecraft.init.Blocks.AIR.getDefaultState(), 3);
                    w.setBlockState(engine.down(), net.minecraft.init.Blocks.REDSTONE_BLOCK.getDefaultState(), 3);
                    w.neighborChanged(engine, net.minecraft.init.Blocks.REDSTONE_BLOCK, engine.down());
                }
            });
            wait(200); // the furnace lights, the engine starts, the tank shows its lava on the client
        });
        step(() -> shot("machine-light-off", img -> off[0] = PathTracer.INSTANCE.exposureState()[1]));
        step(() -> { com.mrmcclean.betapt.render.ModLights.enabled = true; wait(200); });
        step(() -> shot("machine-light-on", img -> {
            double on = PathTracer.INSTANCE.exposureState()[1];
            int[] c = com.mrmcclean.betapt.render.ModLights.counts;
            line("Machine light scan: " + com.mrmcclean.betapt.render.ModLights.lastSeen + " tile entities near, classes " + com.mrmcclean.betapt.render.ModLights.types() + "| " + machineStates(mc, furnace, engine, tank));
            line(String.format(Locale.ROOT, "Machine lights found: %d IC2 running, %d engines (blue %d, green %d, yellow %d, red %d, overheat %d), %d holding lava",
                    c[0], c[1] + c[2] + c[3] + c[4] + c[5], c[1], c[2], c[3], c[4], c[5], c[6]));
            check(c[0] >= 1, "a running IC2 machine gives light", c[0] + " found");
            check(c[1] + c[2] + c[3] + c[4] + c[5] >= 1, "a BuildCraft engine that is on gives light", "");
            check(c[6] >= 1, "lava in a tank gives light", c[6] + " found");
            check(on > off[0] * 1.3 && on > 0, "machine light lights the room", String.format(Locale.ROOT, "scene light before exposure: off %.4f, on %.4f", off[0], on));
            com.mrmcclean.betapt.render.ModLights.enabled = kept[0];
            command("time set 6000");
        }));
    }

    /** What the server and the client say about the three machines (active, engine on, tank contents). */
    private String machineStates(Minecraft mc, BlockPos furnace, BlockPos engine, BlockPos tank) {
        StringBuilder b = new StringBuilder();
        for (boolean client : new boolean[]{false, true}) {
            java.util.function.Function<BlockPos, TileEntity> at = q -> client ? mc.world.getTileEntity(q) : mc.getIntegratedServer().getWorld(playerDim()).getTileEntity(q);
            b.append(client ? " client:" : "server:");
            for (BlockPos q : new BlockPos[]{furnace, engine, tank}) {
                TileEntity te = at.apply(q);
                b.append(' ').append(te == null ? "none" : te.getClass().getSimpleName());
                if (te == null) continue;
                for (String m : new String[]{"getActive", "isEngineOn", "getPowerStage"}) try { b.append(' ').append(m).append('=').append(te.getClass().getMethod(m).invoke(te)); } catch (Throwable ignored) {}
                try { b.append(" redstone=").append(te.getClass().getField("isRedstonePowered").get(te)); } catch (Throwable ignored) {}
                try { Object sm = te.getClass().getField("smoothedTank").get(te); Object fs = sm.getClass().getMethod("getFluidForRender").invoke(sm); b.append(" render=").append(fs == null ? "empty" : ((net.minecraftforge.fluids.FluidStack) fs).getLocalizedName() + " " + ((net.minecraftforge.fluids.FluidStack) fs).amount); } catch (Throwable x) { if (te.getClass().getSimpleName().contains("Tank")) b.append(" render?").append(x); }
                if (!client) {
                    net.minecraft.world.World sw = te.getWorld();
                    b.append(" ticks=").append(sw != null && sw.tickableTileEntities.contains(te)).append(" powered=").append(sw != null && sw.isBlockPowered(q));
                    if (te instanceof net.minecraft.inventory.IInventory) { net.minecraft.inventory.IInventory inv = (net.minecraft.inventory.IInventory) te; for (int i = 0; i < inv.getSizeInventory(); i++) b.append(" slot").append(i).append('=').append(inv.getStackInSlot(i)); }
                }
                try {
                    net.minecraftforge.fluids.capability.IFluidHandler h = te.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
                    if (h != null) for (net.minecraftforge.fluids.capability.IFluidTankProperties tp : h.getTankProperties()) b.append(" fluid=").append(tp.getContents() == null ? "empty" : tp.getContents().getLocalizedName() + " " + tp.getContents().amount);
                } catch (Throwable ignored) {}
                b.append(';');
            }
        }
        return b.toString();
    }

    /** The block state (meta 0 to 15) of a mod block whose tile entity's class name has this in it, or null. */
    private static IBlockState machineState(WorldServer w, String pkg, String teName) {
        for (Block b : Block.REGISTRY) {
            for (int m = 0; m < 16; m++) {
                try {
                    IBlockState st = b.getStateFromMeta(m);
                    if (!b.hasTileEntity(st)) continue;
                    TileEntity te = b.createTileEntity(w, st);
                    if (te != null && te.getClass().getName().startsWith(pkg) && te.getClass().getName().contains(teName)) return st;
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    /** The still photo mode just saved: copied into the report folder, its name in the report. */
    private File photoShot(File[] shots, int i, String what) {
        File f = com.mrmcclean.betapt.render.PhotoMode.lastSaved;
        shots[i] = f;
        if (f == null || !f.isFile()) { fail("photo " + what + " saved", f == null ? "nothing saved in time" : f + " missing"); return f; }
        pass("photo " + what + " saved", f.getName() + ", " + com.mrmcclean.betapt.render.PhotoMode.status);
        try { java.nio.file.Files.copy(f.toPath(), new File(dir, "photo-" + (i + 1) + ".png").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
        return f;
    }

    private static BufferedImage readPng(File f) {
        try { return f == null ? null : ImageIO.read(f); } catch (Exception e) { return null; }
    }

    private static double meanLum(BufferedImage img) {
        double s = 0; int n = 0;
        for (int y = 0; y < img.getHeight(); y += 4) for (int x = 0; x < img.getWidth(); x += 4) { s += lum(average(img, x, y, 0)); n++; }
        return s / Math.max(1, n);
    }

    /** Mean difference per channel (0..1) between two pictures of the same size, in a rectangle. */
    private static double meanDiff(BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return 1;
        double s = 0; long n = 0;
        for (int y = Math.max(0, y0); y < Math.min(a.getHeight(), y1); y++)
            for (int x = Math.max(0, x0); x < Math.min(a.getWidth(), x1); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                s += Math.abs((p >> 16 & 255) - (q >> 16 & 255)) + Math.abs((p >> 8 & 255) - (q >> 8 & 255)) + Math.abs((p & 255) - (q & 255));
                n += 3;
            }
        return s / 255.0 / Math.max(1, n);
    }

    private static boolean cloudy(double[] c) {
        double mx = Math.max(c[0], Math.max(c[1], c[2])), mn = Math.min(c[0], Math.min(c[1], c[2]));
        return lum(c) > 0.62 && mx - mn < 0.12;
    }

    // ---- power: the user's quarry setup (IC2 geothermal -> cable -> Forestry electrical engine -> BuildCraft quarry),
    // built in the test world and run for a while, every step's energy read from the server's tile entities

    private void power(Minecraft mc) {
        final int x0 = 1900, y = 4, z0 = 40;
        final BlockPos gen = new BlockPos(x0, y, z0), eng = new BlockPos(x0 + 15, y, z0 - 3), quarry = new BlockPos(x0 + 15, y, z0 - 4);
        final BlockPos gen2 = new BlockPos(x0, y, z0 + 12), eng2 = new BlockPos(x0 + 1, y, z0 + 12), quarry2 = new BlockPos(x0 + 2, y, z0 + 12);
        final List<String> before = new ArrayList<>();
        step(() -> {
            line("");
            line("== Power: IC2 geothermal -> cable -> Forestry electrical engine -> BuildCraft quarry");
            IBlockState g = state("ic2:blockgenerator:1"), cab = state("ic2:blockcable"), e = state("forestry:engine_electrical:2"),
                    q = state("buildcraftbuilders:quarry"), lever = state("minecraft:lever:14");
            if (g == null || cab == null || e == null) { line("(IC2 or Forestry not in this pack: skipped)"); return; }
            server(w -> {
                for (int x = x0 - 3; x < x0 + 20; x++) for (int z = z0 - 8; z < z0 + 16; z++) for (int yy = y; yy < y + 3; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                // the world's layout: 14 cables east, 3 north, engine facing north into the quarry, a powered lever beside it
                set(w, gen, g);
                for (int i = 1; i <= 15; i++) placeCable(w, new BlockPos(x0 + i, y, z0), 0, 1, cab); // insulated copper, as in the world
                placeCable(w, new BlockPos(x0 + 15, y, z0 - 1), 0, 1, cab); placeCable(w, new BlockPos(x0 + 15, y, z0 - 2), 0, 1, cab);
                set(w, eng, e);
                if (lever != null) set(w, eng.west(), lever);
                if (q != null) set(w, quarry, q);
                // and a short one: generator, engine, quarry side by side (no cable)
                set(w, gen2, g);
                set(w, eng2, state("forestry:engine_electrical:5"));
                if (lever != null) set(w, eng2.north(), lever);
                if (q != null) set(w, quarry2, q);
                for (BlockPos p : new BlockPos[]{gen, gen2}) line("Lava into the generator at " + p + ": " + fillLava(w, p));
            });
            lock(x0 + 8, y + 6, z0 + 6, 180f, 35f);
            waitUntil(() -> false, 100);
        });
        final String[] names = {"generator (long)", "engine (long)", "quarry (long)", "generator (short)", "engine (short)", "quarry (short)"};
        final BlockPos[] at = {gen, eng, quarry, gen2, eng2, quarry2};
        step(() -> server(w -> { for (int i = 0; i < at.length; i++) before.add(energyOf(w, at[i])); }));
        step(() -> waitUntil(() -> false, 400)); // 20 seconds of running
        step(() -> server(w -> {
            for (int i = 0; i < at.length; i++) {
                String now = energyOf(w, at[i]);
                line(names[i] + ": " + (i < before.size() ? before.get(i) : "?") + "  ->  " + now);
            }
            for (int k = 0; k < 2; k++) {
                String s = k == 0 ? "long" : "short";
                String gb = before.size() > 3 * k ? before.get(3 * k) : "", ga = energyOf(w, at[3 * k]);
                String eb = energyOf(w, at[3 * k + 1]);
                String qb = before.size() > 3 * k + 2 ? before.get(3 * k + 2) : "", qa = energyOf(w, at[3 * k + 2]);
                // the long run is the world's old layout: IC2 Classic lost the geothermal's whole packet on 17 cables, so it
                // never ran. Kept as a note (it's IC2's behaviour, not the tracer's); the short one has to work.
                if (k == 0) {
                    line("Long cable run (the old layout): generator " + gb + " -> " + ga + "; engine " + eb + "; quarry " + qb + " -> " + qa
                            + (gb.equals(ga) ? " (IC2 sends nothing down this run: keep a geothermal next to the engine or on a short run)" : ""));
                    continue;
                }
                check(!gb.equals(ga), "IC2 geothermal generator runs (" + s + ")", "fuel/storage " + gb + " -> " + ga);
                check(eb.contains("heat=") && !eb.contains("heat=0 ") || eb.contains("sinkEU=") && !eb.contains("sinkEU=0.0"),
                        "EU reaches the Forestry electrical engine (" + s + ")", eb);
                check(!qb.equals(qa), "the engine's power reaches the BuildCraft quarry (" + s + ")", qb + " -> " + qa);
            }
        }));
    }

    // ---- IC2 Classic cables: which cable carries a geothermal generator's EU how far to a Forestry electrical engine.
    // Each run is generator -> N cables -> engine (with a powered lever), all running at once for 20 seconds.

    /** label, IC2 Classic cable type (its WireRegistry order), insulation */
    private static final Object[][] CABLES = {
            {"copper (bare)", 0, 0}, {"copper (insulated)", 0, 1}, {"gold (2x insulated)", 1, 2}, {"HV (4x insulated)", 2, 3},
            {"glass fibre", 3, 0}, {"tin (ultra-low-current)", 4, 0}, {"bronze (2x insulated)", 7, 2}};
    private static final int[] CABLE_LENGTHS = {1, 4, 8, 12, 17, 32};

    private void cables(Minecraft mc) {
        final int x0 = 2100, y = 4, z0 = 0;
        final Map<String, String> start = new LinkedHashMap<>();
        step(() -> {
            line("");
            line("== IC2 cables: geothermal generator -> cable -> Forestry electrical engine");
            IBlockState g = state("ic2:blockgenerator:1"), cab = state("ic2:blockcable"), e = state("forestry:engine_electrical:5"), lever = state("minecraft:lever:14");
            if (g == null || cab == null || e == null) { line("(IC2 or Forestry not in this pack: skipped)"); return; }
            server(w -> {
                int maxLen = CABLE_LENGTHS[CABLE_LENGTHS.length - 1];
                for (int x = x0 - 2; x < x0 + maxLen + 4; x++) for (int z = z0 - 2; z < z0 + CABLES.length * CABLE_LENGTHS.length * 3 + 2; z++)
                    for (int yy = y; yy < y + 2; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                int row = 0;
                for (Object[] c : CABLES) for (int len : CABLE_LENGTHS) {
                    int z = z0 + row++ * 3;
                    set(w, new BlockPos(x0, y, z), g);
                    for (int i = 1; i <= len; i++) placeCable(w, new BlockPos(x0 + i, y, z), (Integer) c[1], (Integer) c[2], cab);
                    BlockPos ep = new BlockPos(x0 + len + 1, y, z);
                    set(w, ep, e);
                    if (lever != null) set(w, ep.east(), lever);
                    fillLava(w, new BlockPos(x0, y, z));
                }
            });
            lock(x0 + 16, y + 30, z0 + CABLES.length * CABLE_LENGTHS.length * 3 / 2.0, 90f, 70f);
            waitUntil(() -> false, 40);
        });
        step(() -> server(w -> {
            int row = 0;
            for (Object[] c : CABLES) for (int len : CABLE_LENGTHS) { int z = z0 + row++ * 3; start.put(c[0] + "/" + len, energyOf(w, new BlockPos(x0, y, z))); }
        }));
        step(() -> waitUntil(() -> false, 400));
        step(() -> server(w -> {
            StringBuilder table = new StringBuilder(String.format(Locale.ROOT, "%-24s", "cable \\ length"));
            for (int len : CABLE_LENGTHS) table.append(String.format(Locale.ROOT, "%8d", len));
            line(table.toString());
            int row = 0;
            for (Object[] c : CABLES) {
                StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "%-24s", c[0]));
                for (int len : CABLE_LENGTHS) {
                    int z = z0 + row++ * 3;
                    int intact = 0;
                    for (int i = 1; i <= len; i++) if (w.getTileEntity(new BlockPos(x0 + i, y, z)) != null) intact++;
                    String eng = energyOf(w, new BlockPos(x0 + len + 1, y, z)), gen = energyOf(w, new BlockPos(x0, y, z));
                    boolean ran = !gen.equals(start.get(c[0] + "/" + len));
                    boolean got = eng.contains("heat=") && !eng.contains("heat=0 ");
                    String cell = intact < len ? "burnt" : got ? "yes" : ran ? "lost" : "no";
                    s.append(String.format(Locale.ROOT, "%8s", cell));
                    if (intact < len || !got) BetaPT.LOGGER.info("cable test {} x{}: generator {} | engine {} | {} of {} cables left", c[0], len, gen, eng, intact, len);
                }
                line(s.toString());
            }
            line("yes = the engine ran, no = the generator sent nothing, lost = it ran but nothing arrived, burnt = the cable burned up");
            pass("IC2 cable table", "see above");
        }));
    }

    /**
     * An IC2 Classic cable of this type and insulation, placed the way a player does (its item used on the ground below),
     * so it joins the energy net as a real cable. Setting the block and its saved data by hand left cables that carried
     * nothing at all (the first cable test said "no" everywhere, even one block long). Falls back to the plain block.
     */
    private static void placeCable(WorldServer w, BlockPos p, int type, int insulation, IBlockState plain) {
        try {
            Object reg = Class.forName("ic2.core.block.wiring.cables.WireRegistry").getField("instance").get(null);
            Object cont = reg.getClass().getMethod("getContainerFromType", int.class, int.class).invoke(reg, type, insulation);
            net.minecraft.item.ItemStack s = ((net.minecraft.item.ItemStack) cont.getClass().getMethod("getDrop").invoke(cont)).copy();
            EntityPlayerMP pl = w.getMinecraftServer().getPlayerList().getPlayers().get(0);
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, s);
            s.onItemUse(pl, w, p.down(), net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.util.EnumFacing.UP, 0.5f, 1f, 0.5f);
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, net.minecraft.item.ItemStack.EMPTY);
            if (w.getTileEntity(p) != null) return;
        } catch (Throwable t) { BetaPT.LOGGER.warn("cable at {}: {}", p, t.toString()); }
        set(w, p, plain);
    }

    /** An IC2 Classic cable's type and insulation, set through its saved data on a fresh tile entity (so it joins the energy net as that cable). */
    private static void cableType(WorldServer w, BlockPos p, int type, int insulation) {
        TileEntity te = w.getTileEntity(p);
        if (te == null) return;
        try {
            net.minecraft.nbt.NBTTagCompound n = te.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            n.setInteger("CableType", type); n.setInteger("Insulation", insulation);
            w.removeTileEntity(p);
            TileEntity t2 = TileEntity.create(w, n);
            if (t2 != null) w.setTileEntity(p, t2);
        } catch (Throwable t) { BetaPT.LOGGER.warn("cable type at {}: {}", p, t.toString()); }
    }

    /** Lava into a tile entity's tank, through Forge's fluid handler on any side, else by its saved Fuel value. */
    private static String fillLava(WorldServer w, BlockPos p) {
        TileEntity te = w.getTileEntity(p);
        if (te == null) return "no tile entity";
        net.minecraftforge.fluids.FluidStack lava = new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.LAVA, 16000);
        for (net.minecraft.util.EnumFacing f : new net.minecraft.util.EnumFacing[]{null, net.minecraft.util.EnumFacing.UP, net.minecraft.util.EnumFacing.NORTH, net.minecraft.util.EnumFacing.WEST}) {
            try {
                if (!te.hasCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, f)) continue;
                int got = te.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, f).fill(lava, true);
                if (got > 0) return got + " mB through the fluid handler";
            } catch (Throwable ignored) {}
        }
        try {
            net.minecraft.nbt.NBTTagCompound n = te.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            if (n.hasKey("Fuel")) { n.setInteger("Fuel", 16000); te.readFromNBT(n); return "Fuel set to 16000"; }
        } catch (Throwable t) { return "failed: " + t; }
        return "no tank found";
    }

    /** The energy a tile entity holds, from its saved data (and a Forestry machine's error states). */
    private static String energyOf(WorldServer w, BlockPos p) {
        TileEntity te = w.getTileEntity(p);
        if (te == null) return "(nothing at " + p + ": " + w.getBlockState(p).getBlock().getRegistryName() + ")";
        StringBuilder s = new StringBuilder();
        try {
            net.minecraft.nbt.NBTTagCompound n = te.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            if (n.hasKey("Fuel")) s.append("fuel=").append(n.getInteger("Fuel")).append(' ');
            if (n.hasKey("Storage", 99)) s.append("storage=").append(n.getInteger("Storage")).append(' ');
            if (n.hasKey("IC2BasicSink")) s.append("sinkEU=").append(n.getCompoundTag("IC2BasicSink").getDouble("energy")).append(' ');
            if (n.hasKey("EngineHeat")) s.append("heat=").append(n.getInteger("EngineHeat")).append(' ');
            if (n.hasKey("Energy", 99)) s.append("rf=").append(n.getInteger("Energy")).append(' ');
            if (n.hasKey("battery")) s.append("mj=").append(n.getCompoundTag("battery").getLong("stored") / 1000000.0).append(' ');
            if (n.hasKey("power", 99)) s.append("power=").append(n.getLong("power")).append(' ');
        } catch (Throwable t) { s.append("(nbt: ").append(t).append(") "); }
        try {
            Object logic = te.getClass().getMethod("getErrorLogic").invoke(te);
            Object states = logic.getClass().getMethod("getErrorStates").invoke(logic);
            List<String> err = new ArrayList<>();
            for (Object st : (Collection<?>) states) {
                String u; try { u = String.valueOf(st.getClass().getMethod("getUnlocalizedName").invoke(st)); } catch (Throwable t) { u = String.valueOf(st); }
                err.add(u.replace("for.errors.", "").replace(".desc", ""));
            }
            s.append("errors=").append(err.isEmpty() ? "none" : String.join(",", err)).append(' ');
        } catch (Throwable ignored) {}
        return s.toString().trim();
    }

    // ---- NVIDIA RTX extras (Effects > NVIDIA RTX): each one alone and all together, against plain Vulkan, with
    // pictures. Off by default in the game; this part switches them on one at a time and puts the settings back.

    /** One configuration: name, upscaler, render scale, low latency (0 off, 1 on, 2 Reflex), SER, micromaps. */
    private static final class Rtx {
        final String name; final int upscaler; final float scale; final int latency; final boolean ser, omm;
        boolean rayRecon; // DLSS Ray Reconstruction in place of the path tracer's own denoiser
        Rtx(String name, int upscaler, float scale, int latency, boolean ser, boolean omm) {
            this.name = name; this.upscaler = upscaler; this.scale = scale; this.latency = latency; this.ser = ser; this.omm = omm;
        }
        Rtx rr() { rayRecon = true; return this; }
        boolean vibrance; // RTX Dynamic Vibrance (it changes the colours on purpose)
        Rtx dvc() { vibrance = true; return this; }
        boolean frameGen; // DLSS Frame Generation: the frame also goes out through the Vulkan window (VkPresent)
        Rtx fg() { frameGen = true; return this; }
    }

    private final Map<String, BufferedImage> rtxShots = new LinkedHashMap<>();
    private final Map<String, String> rtxPerf = new LinkedHashMap<>();
    private double rtxBaseMs, rtxBaseGpu, rtxSum, rtxGpu, rtxNoise;
    private int rtxN;
    private int[] rtxSaved;
    private float rtxSavedScale;
    private boolean[] rtxSavedFx;
    private BufferedImage rtxRef;

    private void rtx(Minecraft mc) {
        final int y = FLOOR_Y + 60, x0 = 700, z0 = 0;
        final int F = PathTracer.UPSCALER_FSR, D = PathTracer.UPSCALER_DLSS;
        Rtx[] configs = {
                new Rtx("base", F, 1f, 0, false, false),
                new Rtx("ser", F, 1f, 0, true, false),
                new Rtx("micromaps", F, 1f, 0, false, true),
                new Rtx("micromaps-leaves", F, 1f, 0, false, true),
                new Rtx("ser+micromaps", F, 1f, 0, true, true),
                new Rtx("fsr-quality", F, 0.67f, 0, false, false),
                new Rtx("dlss-dlaa", D, 1f, 0, false, false),
                new Rtx("dlss-quality", D, 0.67f, 0, false, false),
                new Rtx("dlss-balanced", D, 0.58f, 0, false, false),
                new Rtx("dlss-performance", D, 0.5f, 0, false, false),
                new Rtx("dlss-ultra", D, 0.34f, 0, false, false),
                new Rtx("dlss-rr-dlaa", D, 1f, 0, false, false).rr(),
                new Rtx("dlss-rr-quality", D, 0.67f, 0, false, false).rr(),
                new Rtx("vibrance", F, 1f, 0, false, false).dvc(),
                new Rtx("dlss-framegen", D, 0.67f, 0, false, false).fg(),
                new Rtx("low-latency", F, 1f, 1, false, false),
                new Rtx("reflex", F, 1f, 2, false, false),
                new Rtx("everything", D, 0.67f, 2, true, true)};
        step(() -> {
            line("");
            line("== NVIDIA RTX extras (DLSS, Ray Reconstruction, Dynamic Vibrance, Frame Generation, Reflex, SER, opacity micromaps)");
            PathTracer pt = PathTracer.INSTANCE;
            rtxSaved = new int[]{pt.upscaler, pt.lowLatency, pt.ser ? 1 : 0, pt.omm ? 1 : 0, pt.rayReconstruction ? 1 : 0, pt.deepDvc ? 1 : 0, pt.frameGeneration ? 1 : 0};
            rtxSavedScale = pt.renderScale;
            rtxSavedFx = new boolean[]{pt.fxWaving, pt.fxWaves};
            pt.fxWaving = false; pt.fxWaves = false; // moving plants and water would make every comparison differ
            line("GPU: " + com.mrmcclean.betapt.gl.GlProbe.renderer);
            File nv = new File(mc.gameDir, "betapt-nvidia");
            String[] need = {"sl.interposer.dll", "sl.common.dll", "sl.dlss.dll", "nvngx_dlss.dll", "NvLowLatencyVk.dll"};
            StringBuilder missing = new StringBuilder();
            for (String n : need) if (!new File(nv, n).isFile()) missing.append(missing.length() > 0 ? ", " : "").append(n);
            check(missing.length() == 0, "NVIDIA files in " + nv.getName(), missing.length() == 0 ? "all there" : "missing " + missing);
            File crumb = new File(mc.gameDir, "betapt-nvidia-starting.txt");
            if (crumb.isFile()) {
                warn("NVIDIA start-up breadcrumb", "the last start died while the NVIDIA parts started; removed so this test tries them again");
                crumb.renameTo(new File(mc.gameDir, "betapt-nvidia-starting-" + System.currentTimeMillis() + ".txt"));
            }
            // a field of the see-through things micromaps are for, a leaf wall, a glass pane and a stone floor
            server(w -> {
                for (int x = x0 - 6; x <= x0 + 22; x++) for (int z = z0 - 6; z <= z0 + 22; z++) {
                    set(w, new BlockPos(x, y - 1, z), net.minecraft.init.Blocks.GRASS.getDefaultState());
                    for (int yy = y; yy < y + 8; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                IBlockState[] plants = {
                        net.minecraft.init.Blocks.TALLGRASS.getStateFromMeta(1), net.minecraft.init.Blocks.TALLGRASS.getStateFromMeta(2),
                        net.minecraft.init.Blocks.RED_FLOWER.getDefaultState(), net.minecraft.init.Blocks.YELLOW_FLOWER.getDefaultState(),
                        net.minecraft.init.Blocks.SAPLING.getDefaultState(), net.minecraft.init.Blocks.DEADBUSH.getDefaultState(),
                        net.minecraft.init.Blocks.BROWN_MUSHROOM.getDefaultState(), net.minecraft.init.Blocks.WEB.getDefaultState()};
                for (int x = x0; x <= x0 + 16; x++) for (int z = z0; z <= z0 + 10; z++)
                    if (((x + z) & 1) == 0) set(w, new BlockPos(x, y, z), plants[Math.floorMod(x * 7 + z * 3, plants.length)]);
                for (int x = x0; x <= x0 + 16; x++) for (int yy = y; yy < y + 5; yy++) {
                    set(w, new BlockPos(x, yy, z0 + 14), net.minecraft.init.Blocks.LEAVES.getDefaultState()
                            .withProperty(net.minecraft.block.BlockLeaves.DECAYABLE, false));
                    if (x % 4 == 0) { set(w, new BlockPos(x, yy, z0 + 16), net.minecraft.init.Blocks.PLANKS.getDefaultState());
                        set(w, new BlockPos(x, yy, z0 + 15), net.minecraft.init.Blocks.LADDER.getStateFromMeta(2)); }
                }
                for (int x = x0 + 4; x <= x0 + 8; x++) for (int yy = y; yy < y + 3; yy++) set(w, new BlockPos(x, yy, z0 + 12), net.minecraft.init.Blocks.GLASS_PANE.getDefaultState());
                for (int z = z0; z <= z0 + 10; z += 2) { set(w, new BlockPos(x0 + 18, y - 1, z), net.minecraft.init.Blocks.FARMLAND.getDefaultState()); set(w, new BlockPos(x0 + 18, y, z), net.minecraft.init.Blocks.WHEAT.getStateFromMeta(7)); }
                for (int z = z0; z <= z0 + 10; z += 3) { set(w, new BlockPos(x0 + 20, y - 1, z), net.minecraft.init.Blocks.SAND.getDefaultState());
                    set(w, new BlockPos(x0 + 21, y - 1, z), net.minecraft.init.Blocks.WATER.getDefaultState());
                    for (int yy = y; yy < y + 3; yy++) set(w, new BlockPos(x0 + 20, yy, z), net.minecraft.init.Blocks.REEDS.getDefaultState()); }
            });
            command("time set 6000");
            tracer(true);
            lock(x0 + 8.5, y + 2.2, z0 - 5.5, 0f, 12f); // from the south, low: the plants in front of the leaf wall
            wait(60);
        });
        for (Rtx c : configs) rtxConfig(c);
        // DLSS's two sign conventions (jitter and motion), tried both ways: the best ones are suggested as -D flags
        rtxSigns();
        step(() -> {
            PathTracer pt = PathTracer.INSTANCE;
            pt.fxWaving = rtxSavedFx[0]; pt.fxWaves = rtxSavedFx[1];
            pt.upscaler = rtxSaved[0]; pt.lowLatency = rtxSaved[1]; pt.ser = rtxSaved[2] != 0; pt.omm = rtxSaved[3] != 0; pt.rayReconstruction = rtxSaved[4] != 0; pt.deepDvc = rtxSaved[5] != 0; pt.frameGeneration = rtxSaved[6] != 0; pt.renderScale = rtxSavedScale;
            System.clearProperty("betapt.omm.leaves");
            com.mrmcclean.betapt.render.VkBridge.reopen();
            check(!new File(mc.gameDir, "betapt-nvidia-starting.txt").isFile(), "NVIDIA start-up finished cleanly", "no breadcrumb left");
            rtxSheet();
            for (String l : rtxPerf.values()) line(l);
            line("Pictures: rtx-compare.png (every setting side by side), rtx-<setting>.png, rtx-diff-<setting>.png (what changed against base, 8x)");
        });
    }

    private void rtxConfig(Rtx c) {
        step(() -> {
            PathTracer pt = PathTracer.INSTANCE;
            if (com.mrmcclean.betapt.render.VkBridge.failed()) {
                fail("Vulkan before " + c.name, "had stopped: " + com.mrmcclean.betapt.render.VkBridge.liveError + " (started again)");
                com.mrmcclean.betapt.render.VkBridge.retryAfterFailure();
            }
            pt.hardwareRt = true;
            lock(700 + 8.5, FLOOR_Y + 60 + 2.2, -5.5, 0f, 12f); // the same view for every setting (the motion check turns it)
            pt.upscaler = c.upscaler; pt.renderScale = c.scale; pt.lowLatency = c.latency; pt.ser = c.ser; pt.omm = c.omm; pt.rayReconstruction = c.rayRecon; pt.deepDvc = c.vibrance; pt.frameGeneration = c.frameGen; pt.dvcIntensity = 0.5f; pt.dvcSaturation = 0.25f;
            if (c.name.equals("micromaps-leaves")) System.setProperty("betapt.omm.leaves", "true"); else System.clearProperty("betapt.omm.leaves");
            com.mrmcclean.betapt.render.VkBridge.reopen();
            wait(30);
            waitUntil(() -> PathTracer.INSTANCE.vkActive && com.mrmcclean.betapt.render.VkBridge.chunksSent == 0, 300);
        });
        step(() -> { PathTracer.INSTANCE.resetStageWindow(); wait(90); }); // the denoiser's history and DLSS's settle
        step(() -> { rtxSum = 0; rtxGpu = 0; rtxN = 0; });
        for (int k = 0; k < 30; k++) step(() -> { rtxSum += PathTracer.INSTANCE.frameMs; rtxGpu += com.mrmcclean.betapt.render.VkBridge.liveGpuMs; rtxN++; wait(2); });
        // no chat on the picture: the base shot kept "Set the time..." lines that the others had lost, and each is compared to it
        step(() -> { try { Minecraft.getMinecraft().ingameGUI.getChatGUI().clearChatMessages(false); } catch (Throwable ignored) {} wait(2); });
        step(() -> shot("rtx-" + c.name, img -> {
            PathTracer pt = PathTracer.INSTANCE;
            String st = com.mrmcclean.betapt.render.VkBridge.nvStatus;
            double ms = rtxSum / Math.max(1, rtxN), gpu = rtxGpu / Math.max(1, rtxN);
            if (c.name.equals("base")) { rtxBaseMs = ms; rtxBaseGpu = gpu; rtxRef = img; }
            rtxShots.put(c.name, img);
            rtxPerf.put(c.name, String.format(Locale.ROOT, "PERF rtx %-17s %6.2f ms a frame (%4.0f fps), Vulkan GPU %5.2f ms, %+5.1f%% frame against base, render %dx%d",
                    c.name, ms, 1000 / Math.max(ms, 0.01), gpu, rtxBaseMs > 0 ? (ms / rtxBaseMs - 1) * 100 : 0, pt.width, pt.height));
            line(c.name + ": " + st);
            check(pt.vkActive && !pt.broken, c.name + ": Vulkan still drawing", pt.vkActive ? "" : "OpenGL tracer now: " + com.mrmcclean.betapt.render.VkBridge.liveError);
            double l = lum(average(img, img.getWidth() / 2, img.getHeight() / 2, img.getHeight() / 3));
            check(l > 0.05 && !purple(average(img, img.getWidth() / 2, img.getHeight() / 2, img.getHeight() / 3)), c.name + ": picture", String.format(Locale.ROOT, "brightness %.2f", l));
            String unsupported = "not on this GPU";
            if (c.ser) feature(c.name, "SER", st.contains("SER on"), st.contains("SER " + unsupported), st);
            if (c.omm) feature(c.name, "micromaps", st.contains("micromaps on"), st.contains("micromaps " + unsupported) || (c.ser && st.contains("micromaps disabled with SER on RTX 5070 Ti")), st);
            // (with Ray Reconstruction, it takes DLSS's place: its own check below)
            if (c.upscaler == PathTracer.UPSCALER_DLSS && !c.rayRecon) feature(c.name, "DLSS", pt.dlssActive && st.contains("DLSS running"), st.contains("isn't supported") || st.contains("Windows only"), st);
            if (c.latency == 2) feature(c.name, "Reflex", st.contains("Reflex on"), st.contains("Reflex isn't available"), st);
            if (c.vibrance) feature(c.name, "Dynamic Vibrance", pt.dvcActive && st.contains("Dynamic Vibrance running"), st.contains("Dynamic Vibrance isn't supported"), st);
            if (c.frameGen) { // switched on and presenting (a window in the background has DLSS-G hold back its generated frames)
                String win = com.mrmcclean.betapt.render.VkBridge.presentStatus;
                feature(c.name, "Frame Generation", st.contains("Frame Generation on") && win.startsWith("Vulkan window: ") && !win.contains("stopped") && !win.contains("off"),
                        st.contains("Frame Generation isn't supported") || st.contains("Frame Generation needs"), st + "; " + win);
            }
            if (c.rayRecon) feature(c.name, "Ray Reconstruction", pt.rrActive && st.contains("Ray Reconstruction running"), st.contains("Ray Reconstruction isn't supported"), st);
            if (!c.name.equals("base") && rtxRef != null) {
                double d = diffGround(rtxRef, img); // below the horizon: the sky's clouds drift between settings
                writeDiff(c.name, rtxRef, img);
                // SER, micromaps and low latency must not change the picture; an upscaler changes it a little
                boolean same = c.upscaler == PathTracer.UPSCALER_FSR && c.scale >= 0.99f && !c.vibrance;
                // on top of how much base differs from itself; low latency changes the frame timing, so the denoiser's
                // and exposure's blending lands a little differently: a little more room there
                // Ray Reconstruction is another denoiser: its picture differs a little more from ours
                double limit = (same ? (c.latency > 0 ? 0.06 : 0.012) : c.rayRecon || c.vibrance ? 0.06 : 0.04) + rtxNoise * 1.6;
                // Dynamic Vibrance must change the colours, a little: more than base differs from itself
                if (c.vibrance && pt.dvcActive) check(d > rtxNoise * 1.5 + 0.002, c.name + ": the filter changed the picture", String.format(Locale.ROOT, "%.3f average difference (noise %.3f)", d, rtxNoise));
                check(d < limit, c.name + ": same scene as base", String.format(Locale.ROOT, "%.3f average difference (limit %.2f; rtx-diff-%s.png)", d, limit, c.name));
            }
        }));
        if (c.name.equals("base")) { // the same setting again a moment later: how much the picture differs from itself
            step(() -> wait(20));
            step(() -> shot("rtx-base-again", img -> { rtxNoise = diffGround(rtxRef, img); line(String.format(Locale.ROOT, "base against itself 20 frames later: %.3f (noise)", rtxNoise)); }));
        }
        if (c.name.equals("base") || c.name.equals("dlss-quality")) rtxMotion(c.name);
    }

    private void feature(String config, String what, boolean on, boolean unsupported, String status) {
        if (on) pass(config + ": " + what + " running", "");
        else if (unsupported) warn(config + ": " + what, "this GPU or driver doesn't have it: " + status);
        else fail(config + ": " + what + " didn't start", status);
    }

    /** A slow turn and stop: the picture during the turn against the settled one at the same spot (ghosting, smear). */
    private double rtxGhost;
    private void rtxMotion(String label) {
        final int y = FLOOR_Y + 60, x0 = 700, z0 = 0;
        for (int k = 0; k <= 24; k++) {
            final float yaw = -12f + k;
            step(() -> { lock(x0 + 8.5, y + 2.2, z0 - 5.5, yaw, 12f); wait(1); });
        }
        final BufferedImage[] moving = new BufferedImage[1];
        step(() -> shot("rtx-" + label + "-turning", img -> moving[0] = img));
        step(() -> wait(90));
        step(() -> shot("rtx-" + label + "-settled", img -> {
            double g = diff(moving[0], img);
            if (label.equals("base")) { rtxGhost = g; line(String.format(Locale.ROOT, "base: %.3f average difference between the picture mid-turn and settled (the denoiser's own lag)", g)); return; }
            double limit = Math.max(0.06, rtxGhost * 1.5);
            check(g < limit, label + ": no ghosting while turning", String.format(Locale.ROOT, "%.3f average difference mid-turn against settled (base %.3f, limit %.3f)", g, rtxGhost, limit));
        }));
    }

    /** DLSS jitter and motion signs: still sharpness for the jitter, ghosting while turning for the motion vectors. */
    private void rtxSigns() {
        final int y = FLOOR_Y + 60, x0 = 700, z0 = 0;
        final double[] sharp = new double[4];
        final String[][] jit = {{"1", "1"}, {"-1", "1"}, {"1", "-1"}, {"-1", "-1"}};
        step(() -> {
            PathTracer pt = PathTracer.INSTANCE;
            if (!pt.dlssActive && !com.mrmcclean.betapt.render.VkBridge.dlssReady()) { line("DLSS sign check skipped: DLSS isn't running"); steps.removeIf(r -> r instanceof SignStep); return; }
            pt.upscaler = PathTracer.UPSCALER_DLSS; pt.renderScale = 0.67f; pt.lowLatency = 0; pt.ser = false; pt.omm = false;
            com.mrmcclean.betapt.render.VkBridge.reopen();
            lock(x0 + 8.5, y + 2.2, z0 - 5.5, 0f, 12f);
            wait(60);
        });
        for (int i = 0; i < 4; i++) {
            final int k = i;
            step(new SignStep(() -> { System.setProperty("betapt.dlss.jitterX", jit[k][0]); System.setProperty("betapt.dlss.jitterY", jit[k][1]); wait(90); }));
            step(new SignStep(() -> shot("rtx-dlss-jitter-" + jit[k][0] + "_" + jit[k][1], img -> sharp[k] = sharpness(img))));
        }
        final double[] ghost = new double[2];
        final String[] mv = {"1", "-1"};
        for (int i = 0; i < 2; i++) {
            final int k = i;
            step(new SignStep(() -> {
                int best = 0;
                for (int j = 1; j < 4; j++) if (sharp[j] > sharp[best]) best = j;
                System.setProperty("betapt.dlss.jitterX", jit[best][0]); System.setProperty("betapt.dlss.jitterY", jit[best][1]);
                System.setProperty("betapt.dlss.mvecX", mv[k]); System.setProperty("betapt.dlss.mvecY", mv[k]);
                lock(x0 + 8.5, y + 2.2, z0 - 5.5, -12f, 12f); wait(60);
            }));
            for (int s = 0; s <= 24; s++) { final float yaw = -12f + s; step(new SignStep(() -> { lock(x0 + 8.5, y + 2.2, z0 - 5.5, yaw, 12f); wait(1); })); }
            final BufferedImage[] moving = new BufferedImage[1];
            step(new SignStep(() -> shot("rtx-dlss-mvec-" + mv[k] + "-turning", img -> moving[0] = img)));
            step(new SignStep(() -> wait(90)));
            step(new SignStep(() -> shot("rtx-dlss-mvec-" + mv[k] + "-settled", img -> ghost[k] = diff(moving[0], img))));
        }
        step(new SignStep(() -> {
            int best = 0;
            for (int j = 1; j < 4; j++) if (sharp[j] > sharp[best]) best = j;
            line(String.format(Locale.ROOT, "DLSS jitter signs, still-picture sharpness: +x+y %.4f, -x+y %.4f, +x-y %.4f, -x-y %.4f", sharp[0], sharp[1], sharp[2], sharp[3]));
            line(String.format(Locale.ROOT, "DLSS motion signs, ghosting while turning: + %.4f, - %.4f", ghost[0], ghost[1]));
            boolean jitDefault = best == 0 || sharp[0] >= sharp[best] * 0.97;
            boolean mvDefault = ghost[0] <= ghost[1] * 1.03;
            String flags = (jitDefault ? "" : "-Dbetapt.dlss.jitterX=" + jit[best][0] + " -Dbetapt.dlss.jitterY=" + jit[best][1] + " ")
                    + (mvDefault ? "" : "-Dbetapt.dlss.mvecX=-1 -Dbetapt.dlss.mvecY=-1");
            if (flags.isEmpty()) pass("DLSS sign conventions", "the defaults are the best of the ones tried");
            else warn("DLSS sign conventions", "add to the instance's JVM arguments: " + flags.trim());
            for (String p : new String[]{"betapt.dlss.jitterX", "betapt.dlss.jitterY", "betapt.dlss.mvecX", "betapt.dlss.mvecY"}) System.clearProperty(p);
        }));
    }

    /** Marks the sign-check steps, so they can be dropped when DLSS isn't running. */
    private static final class SignStep implements Runnable {
        final Runnable r;
        SignStep(Runnable r) { this.r = r; }
        public void run() { r.run(); }
    }

    /** As diff, over the lower part of the picture only (the ground, below the horizon). */
    private static double diffGround(BufferedImage a, BufferedImage b) {
        if (a == null || b == null) return 1;
        double d = 0; int n = 0;
        for (int gy = 16; gy < 36; gy++) for (int gx = 1; gx < 64; gx++) {
            int x = gx * a.getWidth() / 64, y = gy * a.getHeight() / 36;
            d += Math.abs(lum(average(a, x, y, 1)) - lum(average(b, x, y, 1))); n++;
        }
        return d / n;
    }

    /** Average size of the luminance's second derivative in the middle of the picture: higher is sharper. */
    private static double sharpness(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        double s = 0; int n = 0;
        for (int y = h / 4; y < h * 3 / 4; y += 2) for (int x = w / 4; x < w * 3 / 4; x += 2) {
            double c = lumAt(img, x, y) * 4 - lumAt(img, x - 1, y) - lumAt(img, x + 1, y) - lumAt(img, x, y - 1) - lumAt(img, x, y + 1);
            s += Math.abs(c); n++;
        }
        return s / Math.max(1, n);
    }

    private static double lumAt(BufferedImage img, int x, int y) {
        int c = img.getRGB(Math.max(0, Math.min(img.getWidth() - 1, x)), Math.max(0, Math.min(img.getHeight() - 1, y)));
        return (0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255)) / 255.0;
    }

    /** What changed against base, 8 times brighter (black = the same). */
    private void writeDiff(String name, BufferedImage a, BufferedImage b) {
        int w = Math.min(a.getWidth(), b.getWidth()), h = Math.min(a.getHeight(), b.getHeight());
        BufferedImage d = new BufferedImage(w / 2, h / 2, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h / 2; y++) for (int x = 0; x < w / 2; x++) {
            int p = a.getRGB(x * 2, y * 2), q = b.getRGB(x * 2, y * 2), r = 0;
            for (int s = 0; s < 24; s += 8) r |= Math.min(255, Math.abs(((p >> s) & 255) - ((q >> s) & 255)) * 8) << s;
            d.setRGB(x, y, r);
        }
        savePng(d, new File(dir, "rtx-diff-" + name + ".png"));
    }

    /** Every setting's picture on one sheet, labelled. */
    private void rtxSheet() {
        if (rtxShots.isEmpty()) return;
        int n = rtxShots.size(), cols = 4, rows = (n + cols - 1) / cols, tw = 480, th = 270;
        BufferedImage sheet = new BufferedImage(cols * tw, rows * (th + 20), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        int i = 0;
        for (Map.Entry<String, BufferedImage> e : rtxShots.entrySet()) {
            int x = (i % cols) * tw, y = (i / cols) * (th + 20);
            g.drawImage(e.getValue(), x, y + 20, tw, th, null);
            g.setColor(Color.WHITE);
            g.drawString(e.getKey(), x + 6, y + 15);
            i++;
        }
        g.dispose();
        savePng(sheet, new File(dir, "rtx-compare.png"));
    }


    /** report.html next to report.txt: the report coloured by result, then every picture, so a run can be read in a browser. */
    private void writeHtml() {
        StringBuilder h = new StringBuilder("<!doctype html><meta charset=utf-8><title>Tekkit path tracer test</title><style>body{background:#111;color:#ddd;font:13px monospace;margin:16px}"
                + ".p{color:#7c7}.f{color:#f66;font-weight:bold}.w{color:#fc6}.h{color:#8cf;font-size:15px;margin-top:10px}.g{display:flex;flex-wrap:wrap;gap:8px}"
                + "figure{margin:0;width:480px}figure img{width:480px;border:1px solid #333}figcaption{font-size:11px;color:#aaa}</style>");
        h.append(String.format(Locale.ROOT, "<h2>%d passed, <span class=f>%d failed</span>, <span class=w>%d warnings</span></h2><div>", pass, fail, warn));
        for (String l : report.toString().split("\n")) {
            String e = l.replace("&", "&amp;").replace("<", "&lt;");
            String cls = l.startsWith("PASS") ? "p" : l.startsWith("FAIL") ? "f" : l.startsWith("WARN") ? "w" : l.startsWith("== ") ? "h" : "";
            h.append("<div class=\"").append(cls).append("\">").append(e.isEmpty() ? "&nbsp;" : e).append("</div>");
        }
        h.append("</div><h2>Pictures</h2><div class=g>");
        File[] pics = dir.listFiles((d, n) -> n.endsWith(".png"));
        if (pics != null) {
            Arrays.sort(pics, Comparator.comparingLong(File::lastModified));
            for (File f : pics) h.append("<figure><a href=\"").append(f.getName()).append("\"><img loading=lazy src=\"").append(f.getName())
                    .append("\"></a><figcaption>").append(f.getName()).append("</figcaption></figure>");
        }
        h.append("</div>");
        try { java.nio.file.Files.write(new File(dir, "report.html").toPath(), h.toString().getBytes("UTF-8")); } catch (Exception ignored) {}
    }

    // ---- performance: where a frame's time goes (CPU per part of the tracer, GPU per stage, the Vulkan hand-off, and a
    // sampling profile of the game's thread), traced at full and half size and with Minecraft's renderer alone

    private boolean accOn;
    private double accFrame, accVkGpu, accWait, accCall, accSend; private int accN;
    private void accSample() {
        if (!accOn) return;
        accFrame += PathTracer.INSTANCE.frameMs; accVkGpu += com.mrmcclean.betapt.render.VkBridge.liveGpuMs;
        accWait += com.mrmcclean.betapt.render.VkBridge.liveWaitMs; accCall += com.mrmcclean.betapt.render.VkBridge.liveTraceCallMs;
        accSend += com.mrmcclean.betapt.render.VkBridge.liveSendMs; accN++;
    }

    private volatile String profileText;

    private void perfPart(Minecraft mc) {
        final int y = FLOOR_Y + 60, x0 = 700, z0 = 0;
        // name, traced, render scale, hand-off (0 GPU semaphores, 1 CPU waits), frame pacing (true: the old wait for the GPU every frame)
        final Object[][] cases = {
                {"BEFORE (waits for the GPU every frame), GPU semaphores", true, 1f, 0, true},
                {"BEFORE (waits for the GPU every frame), CPU waits", true, 1f, 1, true},
                {"AFTER (CPU runs a frame ahead), GPU semaphores", true, 1f, 0, false},
                {"AFTER (CPU runs a frame ahead), CPU waits", true, 1f, 1, false},
                {"AFTER, half size, CPU waits", true, 0.5f, 1, false},
                {"Minecraft's renderer alone", false, 1f, 0, false}};
        final boolean[] wasCpu = new boolean[1];
        final float[] saved = new float[2];
        step(() -> {
            line("");
            line("== Performance (where a frame's time goes)");
            PathTracer pt = PathTracer.INSTANCE;
            saved[0] = pt.renderScale; saved[1] = pt.upscaler;
            wasCpu[0] = com.mrmcclean.betapt.render.VkBridge.syncMode().startsWith("CPU");
            pt.upscaler = PathTracer.UPSCALER_FSR;
            lock(x0 + 8.5, y + 2.2, z0 - 5.5, 0f, 12f);
            command("time set 6000");
            wait(60);
        });
        for (Object[] c : cases) {
            final String name = (String) c[0]; final boolean traced = (Boolean) c[1]; final float scale = (Float) c[2]; final boolean cpuSync = (Integer) c[3] == 1; final boolean fence = (Boolean) c[4];
            step(() -> { tracer(traced); PathTracer.INSTANCE.renderScale = scale; PathTracer.INSTANCE.frameFence = fence; com.mrmcclean.betapt.render.VkBridge.forceSync(cpuSync); wait(120); });
            step(() -> { PathTracer.INSTANCE.resetStageWindow(); com.mrmcclean.betapt.render.VkBridge.vkStepSummary(true); accFrame = accVkGpu = accWait = accCall = accSend = 0; accN = 0; accOn = true; profileText = null;
                boolean prof = traced && scale >= 0.99f && (fence ? !cpuSync : cpuSync);
                if (prof) startProfiler(Thread.currentThread(), 6); wait(360); });
            step(() -> waitUntil(() -> profileText != null || !(traced && scale >= 0.99f && (fence ? !cpuSync : cpuSync)), 200));
            step(() -> {
                accOn = false;
                PathTracer pt = PathTracer.INSTANCE;
                double n = Math.max(1, accN), ms = accFrame / n;
                line(String.format(Locale.ROOT, "PERF-DETAIL %s: %.2f ms a frame (%.0f fps) at %dx%d", name, ms, 1000 / Math.max(ms, 0.01), traced ? pt.width : mc.displayWidth, traced ? pt.height : mc.displayHeight));
                if (traced) {
                    line("  GPU (OpenGL) per stage: " + pt.stageWindowSummary());
                    line("  " + pt.cpuWindowSummary());
                    line(String.format(Locale.ROOT, "  Vulkan: GPU %.2f ms, waiting for the GPU %.2f ms, whole call %.2f ms, sending chunks %.2f ms (hand-off: %s)",
                            accVkGpu / n, accWait / n, accCall / n, accSend / n, com.mrmcclean.betapt.render.VkBridge.syncMode()));
                    line("  Vulkan CPU per step: " + com.mrmcclean.betapt.render.VkBridge.vkStepSummary(false));
                    line("  uniforms read back from OpenGL so far (should be 0): " + PathTracer.uniformReadbacks);
                }
                if (profileText != null && traced && scale >= 0.99f && (fence ? !cpuSync : cpuSync)) for (String l : profileText.split("\n")) line("  " + l);
            });
        }
        step(() -> { PathTracer pt = PathTracer.INSTANCE; pt.renderScale = saved[0]; pt.upscaler = (int) saved[1]; pt.frameFence = Boolean.getBoolean("tekkitpt.frameFence"); tracer(true); com.mrmcclean.betapt.render.VkBridge.forceSync(wasCpu[0]); });
    }

    /** Samples the game thread's stack every 2 ms: the methods it was in most (self), and the mods and methods on the stack. */
    private void startProfiler(Thread game, int secs) {
        Thread t = new Thread(() -> {
            Map<String, Integer> self = new HashMap<>(), incl = new HashMap<>();
            int samples = 0;
            long end = System.nanoTime() + secs * 1_000_000_000L;
            while (System.nanoTime() < end) {
                StackTraceElement[] st = game.getStackTrace();
                if (st.length > 0) {
                    samples++;
                    String top = null;
                    for (StackTraceElement el : st) { String c = el.getClassName(); if (!c.startsWith("java.") && !c.startsWith("sun.") && !c.startsWith("jdk.")) { top = c + "." + el.getMethodName(); break; } }
                    if (top == null) top = st[0].getClassName() + "." + st[0].getMethodName();
                    if (top.startsWith("org.lwjgl.")) for (StackTraceElement el : st) { String c = el.getClassName(); if (!c.startsWith("org.lwjgl.") && !c.startsWith("java.")) { top = top.substring(top.lastIndexOf('.', top.lastIndexOf('.') - 1) + 1) + " <- " + c.substring(c.lastIndexOf('.') + 1) + "." + el.getMethodName(); break; } }
                    self.merge(top, 1, Integer::sum);
                    Set<String> seen = new HashSet<>();
                    for (StackTraceElement el : st) {
                        String c = el.getClassName();
                        String m = c.substring(c.lastIndexOf('.') + 1) + "." + el.getMethodName();
                        if (seen.add(m)) incl.merge(m, 1, Integer::sum);
                    }
                }
                try { Thread.sleep(2); } catch (InterruptedException ex) { break; }
            }
            final int n = Math.max(1, samples);
            StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "profile of the game's thread, %d samples:%n", samples));
            out.append("running (self):\n");
            self.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(20).forEach(en -> out.append(String.format(Locale.ROOT, "  %5.1f%%  %s%n", 100.0 * en.getValue() / n, en.getKey())));
            out.append("on the stack (inclusive):\n");
            incl.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(40).forEach(en -> out.append(String.format(Locale.ROOT, "  %5.1f%%  %s%n", 100.0 * en.getValue() / n, en.getKey())));
            profileText = out.toString();
        }, "Tekkit PT test profiler");
        t.setDaemon(true);
        t.start();
    }

    // ---- every mob and every item (the full test): a page at a time, traced next to Minecraft's own picture

    private static final int EPAGE = 24, ECOLS = 6;

    private void everyMob(Minecraft mc) {
        step(() -> {
            line("");
            line("== Every mob");
            List<String> kinds = new ArrayList<>();
            for (net.minecraft.util.ResourceLocation id : net.minecraft.entity.EntityList.getEntityNameList()) {
                Class<? extends Entity> c = net.minecraft.entity.EntityList.getClass(id);
                if (c == null || !net.minecraft.entity.EntityLiving.class.isAssignableFrom(c) || net.minecraft.entity.boss.EntityWither.class.isAssignableFrom(c)
                        || net.minecraft.entity.boss.EntityDragon.class.isAssignableFrom(c)) continue;
                kinds.add(id.toString());
            }
            line(kinds.size() + " kinds of mob");
            for (int p = 0; p * EPAGE < kinds.size(); p++) {
                final List<String> page = kinds.subList(p * EPAGE, Math.min(kinds.size(), (p + 1) * EPAGE));
                final int pg = p;
                entityPage("mobs-" + pg, page.size(), w -> {
                    List<Object> made = new ArrayList<>();
                    for (int i = 0; i < page.size(); i++) {
                        Entity e = null;
                        try { e = net.minecraft.entity.EntityList.createEntityByIDFromName(new net.minecraft.util.ResourceLocation(page.get(i)), w); } catch (Throwable ignored) {}
                        if (e != null) try {
                            e.setLocationAndAngles(EX + (i % ECOLS) * 4 + 0.5, EY, EZ + (i / ECOLS) * 4 + 0.5, 180f, 0f);
                            if (e instanceof net.minecraft.entity.EntityLiving) ((net.minecraft.entity.EntityLiving) e).setNoAI(true);
                            e.setEntityInvulnerable(true); e.setSilent(true);
                            w.spawnEntity(e);
                        } catch (Throwable t) { e = null; }
                        made.add(e == null ? page.get(i) : e);
                    }
                    return made;
                });
            }
        });
    }

    private void everyItem(Minecraft mc) {
        step(() -> {
            line("");
            line("== Every item");
            List<net.minecraft.item.ItemStack> items = new ArrayList<>();
            for (net.minecraft.item.Item it : net.minecraft.item.Item.REGISTRY) {
                if (it == null || it instanceof net.minecraft.item.ItemBlock) continue; // blocks: the gallery
                net.minecraft.util.NonNullList<net.minecraft.item.ItemStack> sub = net.minecraft.util.NonNullList.create();
                try { it.getSubItems(net.minecraft.creativetab.CreativeTabs.SEARCH, sub); } catch (Throwable ignored) {}
                if (sub.isEmpty()) sub.add(new net.minecraft.item.ItemStack(it));
                items.add(sub.get(0)); // one look per item (its first variant)
            }
            line(items.size() + " items (one variant each)");
            for (int p = 0; p * EPAGE < items.size(); p++) {
                final List<net.minecraft.item.ItemStack> page = items.subList(p * EPAGE, Math.min(items.size(), (p + 1) * EPAGE));
                entityPage("items-" + p, page.size(), w -> {
                    List<Object> made = new ArrayList<>();
                    for (int i = 0; i < page.size(); i++) {
                        net.minecraft.entity.item.EntityItem e = new net.minecraft.entity.item.EntityItem(w, EX + (i % ECOLS) * 4 + 0.5, EY, EZ + (i / ECOLS) * 4 + 0.5, page.get(i).copy());
                        e.setInfinitePickupDelay(); e.setNoDespawn(); e.motionX = e.motionY = e.motionZ = 0;
                        w.spawnEntity(e);
                        made.add(e);
                    }
                    return made;
                });
            }
        });
    }

    private static final int EX = 900, EY = FLOOR_Y + 70, EZ = 0;

    /** Minecraft's picture of an entity page; looked at again (up to 3 times) while its floor isn't drawn yet (chunks still building, so mobs are culled too). */
    private java.util.function.Consumer<BufferedImage> entityVanilla(String name, int n, BufferedImage[] van, int tries) {
        return img -> {
            van[0] = img;
            Camera cam = PathTracer.INSTANCE.lastCam;
            if (cam == null || tries >= 5) return;
            int empty = 0, seen = 0;
            for (int i = 0; i < n; i++) { seen++; if (!stoneAt(img, cam, EX + (i % ECOLS) * 4 + 2.0, EY + 0.01, EZ + (i / ECOLS) * 4 + 2.0)) empty++; }
            if (seen > 0 && empty * 4 > seen) {
                try { Minecraft.getMinecraft().renderGlobal.markBlockRangeForRenderUpdate(EX - 4, EY - 1, EZ - 4, EX + ECOLS * 4 + 4, EY + 5, EZ + 20); } catch (Throwable ignored) {}
                if (tries >= 1) try { Minecraft.getMinecraft().renderGlobal.loadRenderers(); } catch (Throwable ignored) {}
                waitUntil(() -> false, 40 + tries * 20); // game ticks: at a high frame rate 90 frames is under a second
                steps.addFirst(() -> shot(name + "-minecraft", entityVanilla(name, n, van, tries + 1)));
            }
        };
    }

    /** One page of mobs or items: placed, Minecraft's picture, the traced one, each compared and put in a sheet. */
    private void entityPage(String name, int n, java.util.function.Function<WorldServer, List<Object>> place) {
        final List<Object>[] made = new List[1];
        final BufferedImage[] van = new BufferedImage[1];
        step(() -> {
            server(w -> {
                for (Entity e : new ArrayList<>(w.loadedEntityList)) if (!(e instanceof net.minecraft.entity.player.EntityPlayer) && e.posX > EX - 10 && e.posX < EX + 40) e.setDead();
                for (int x = EX - 4; x < EX + ECOLS * 4 + 4; x++) for (int z = EZ - 4; z < EZ + 20; z++) {
                    set(w, new BlockPos(x, EY - 1, z), net.minecraft.init.Blocks.STONE.getDefaultState());
                    for (int yy = EY; yy < EY + 5; yy++) set(w, new BlockPos(x, yy, z), net.minecraft.init.Blocks.AIR.getDefaultState());
                }
                made[0] = place.apply(w);
            });
            command("time set 6000");
            lock(EX + (ECOLS - 1) * 2 + 0.5, EY + 9, EZ - 7, 0f, 38f);
            tracer(false);
            try { Minecraft.getMinecraft().renderGlobal.markBlockRangeForRenderUpdate(EX - 4, EY - 1, EZ - 4, EX + ECOLS * 4 + 4, EY + 5, EZ + 20); } catch (Throwable ignored) {}
            wait(30);
        });
        step(() -> shot(name + "-minecraft", entityVanilla(name, n, van, 0)));
        step(() -> { tracer(true); wait(20); });
        step(() -> shot(name + "-traced", tr -> {
            Camera cam = PathTracer.INSTANCE.lastCam;
            if (cam == null || van[0] == null) { fail(name, "no pictures"); return; }
            int tile = 96;
            BufferedImage sheet = new BufferedImage(ECOLS * tile, ((n + ECOLS - 1) / ECOLS) * (tile * 2 + 14), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = sheet.createGraphics();
            int ok = 0, bad = 0, unseen = 0;
            for (int i = 0; i < n; i++) {
                Object o = made[0].get(i);
                String label = o instanceof Entity ? (o instanceof net.minecraft.entity.item.EntityItem ? String.valueOf(((net.minecraft.entity.item.EntityItem) o).getItem().getItem().getRegistryName())
                        : String.valueOf(net.minecraft.entity.EntityList.getKey((Entity) o))) : String.valueOf(o);
                double wx = EX + (i % ECOLS) * 4 + 0.5, wz = EZ + (i / ECOLS) * 4 + 0.5;
                double h = o instanceof Entity ? Math.max(0.4, Math.min(3, ((Entity) o).height)) : 1;
                int[] c = project(cam, wx, EY + h * 0.5, wz, tr.getWidth(), tr.getHeight());
                int[] top = project(cam, wx, EY + h, wz, tr.getWidth(), tr.getHeight());
                if (c == null) continue;
                int half = Math.max(12, top == null ? 30 : (int) (Math.abs(top[1] - c[1]) * 1.6) + 8);
                String problem = null;
                if (!(o instanceof Entity)) problem = "couldn't be made";
                else {
                    // mobs are traced from their model boxes: none means Minecraft draws it over the traced world
                    // the boxes are recorded for the client's copy of the mob (the one made here is the server's)
                    Entity client = Minecraft.getMinecraft().world == null ? null : Minecraft.getMinecraft().world.getEntityByID(((Entity) o).getEntityId());
                    if (!(o instanceof net.minecraft.entity.item.EntityItem) && client == null) { unseen++; line("SKIP " + label + ": not on the client (a dummy, projectile or server-side entity)"); }
                    else if (!(o instanceof net.minecraft.entity.item.EntityItem) && EntityCapture.boxesFor(client) == 0) problem = "not traced (no model boxes: Minecraft draws it)";
                    if (problem == null) {
                        double[] a = average(van[0], c[0], c[1], Math.max(2, half / 5)), b = average(tr, c[0], c[1], Math.max(2, half / 5));
                        // dropped items spin and bob, so the two pictures catch them at different turns: for them only a
                        // missing texture counts; mobs stand still (no AI) and are compared
                        if (!skyish(a) && stoneAt(van[0], cam, wx + 2.0, EY + 0.01, wz + 1.5)) {
                            problem = colourProblem(a, b);
                            if (o instanceof net.minecraft.entity.item.EntityItem && problem != null && !problem.startsWith("purple")) problem = null;
                        } else unseen++;
                        if (problem != null && problem.startsWith("purple") && !checker(tr, c[0], c[1], Math.max(2, half / 5))) problem = null;
                    }
                }
                int tx = (i % ECOLS) * tile, ty = (i / ECOLS) * (tile * 2 + 14);
                g.drawImage(van[0], tx, ty, tx + tile, ty + tile, c[0] - half, c[1] - half, c[0] + half, c[1] + half, null);
                g.drawImage(tr, tx, ty + tile, tx + tile, ty + 2 * tile, c[0] - half, c[1] - half, c[0] + half, c[1] + half, null);
                g.setColor(problem != null ? Color.RED : Color.WHITE);
                if (problem != null) { bad++; g.drawRect(tx, ty, tile - 1, tile * 2 - 1); warn(label, problem); } else ok++;
                String l = label.substring(label.indexOf(':') + 1);
                g.drawString(l.length() > 15 ? l.substring(0, 15) : l, tx + 2, ty + 2 * tile + 11);
            }
            g.dispose();
            savePng(sheet, new File(dir, name + "-compare.png"));
            line(name + ": " + ok + " look right, " + bad + " flagged" + (unseen > 0 ? ", " + unseen + " not drawn by Minecraft (only the traced side checked)" : "") + " (" + name + "-compare.png)");
            if (bad == 0) pass(name, ok + " of " + n); else if (bad > n / 3) fail(name, bad + " of " + n + " flagged"); else warn(name, bad + " of " + n + " flagged");
        }));
    }
}
