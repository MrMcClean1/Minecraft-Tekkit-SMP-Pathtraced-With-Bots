package com.mrmcclean.betapt.test;

import com.mrmcclean.betapt.BetaPT;
import com.mrmcclean.betapt.render.PathTracer;
import com.mrmcclean.betapt.render.VkBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ScreenShotHelper;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Remote eyes for working on the tracer: while the folder .minecraft/tekkitpt-live exists, the game reads
 * commands.txt there (one command a line), runs them in order and deletes the file; answers go to log.txt and
 * pictures to shot-<name>.png. Nothing happens without that folder.
 *
 * Commands:
 *   shot <name>                 picture of what's on screen now (traced or not, as it is)
 *   both <name>                 Minecraft's own picture, then the traced one, same view (<name>-minecraft, <name>-traced)
 *   tracer on|off               switch the tracer
 *   look <x> <y> <z> <yaw> <pitch>   put the camera there (flying), held until "free"
 *   free                        let go of the camera
 *   wait <frames>               let that many frames render first
 *   cmd <command>               a server command, as an operator (time set 18000, setblock ..., tp ...)
 *   pixel <name> <x> <y> [r]    average colour around a point of an earlier picture
 *   perf                        frame time, GPU time, hand-off and stages
 *   info                        where you are, what you look at, the tracer's state
 *   gui                         close any open screen (pause menu, chat)
 *   quit                        close the game
 *
 * Autostart: a file tekkitpt-live/autostart makes the game go from the title screen straight into the tracer's test
 * world, run the test parts named in it (vulkan if it's empty; any of gallery,lights,mobs,menus,keys,presets,vulkan,dims)
 * and stay there taking commands. The report and the comparison pictures are copied into tekkitpt-live.
 * "world:<save folder>" in it opens that save instead (in the background, as a test runs) and waits for commands: use a
 * copy of a world, since playing it changes it.
 */
public final class LiveProbe {
    public static final LiveProbe INSTANCE = new LiveProbe();
    private LiveProbe() {}

    private final Deque<String> queue = new ArrayDeque<>();
    private final Map<String, BufferedImage> shots = new HashMap<>();
    private int settle, poll;
    private String shotName; private Runnable afterShot;
    private boolean locked; private double lx, ly, lz; private float lyaw, lpitch;
    private double frameSum; private int frames;
    private boolean autostarted;

    private File dir() { return new File(Minecraft.getMinecraft().gameDir, "tekkitpt-live"); }

    /**
     * Off unless switched on for this launch: the folder alone no longer does it (left behind after a test, it kept
     * the game from pausing when alt-tabbed and kept polling). On when a file tekkitpt-live/arm is there at start-up
     * (it's used up, like the test's run file) or when the pack test was armed for this launch.
     */
    private static boolean on;
    public static boolean on() { return on; }
    public static void launch(Minecraft mc) {
        File d = new File(mc.gameDir, "tekkitpt-live"), a = new File(d, "arm");
        boolean armedFile = a.isFile();
        if (armedFile && !a.delete()) a.renameTo(new File(d, "arm-" + System.currentTimeMillis() + ".used"));
        on = d.isDirectory() && (armedFile || PackTest.armedAtLaunch());
        BetaPT.LOGGER.info("Live probe {}", on ? "on for this launch" : "off (testing is off this launch)");
    }

    private void log(String s) {
        BetaPT.LOGGER.info("LIVE {}", s);
        try { Files.write(new File(dir(), "log.txt").toPath(), (s + "\n").getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (Exception ignored) {}
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !on) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (++poll % 10 == 0 && queue.isEmpty()) {
            File d = dir();
            if (!d.isDirectory()) return;
            mc.gameSettings.pauseOnLostFocus = false; // alt-tabbed away, the game keeps running for the commands
            File c = new File(d, "commands.txt");
            if (c.isFile()) try {
                for (String l : Files.readAllLines(c.toPath(), StandardCharsets.UTF_8)) if (!l.trim().isEmpty() && !l.startsWith("#")) queue.add(l.trim());
                if (!c.delete()) c.renameTo(new File(d, "commands-" + System.currentTimeMillis() + ".done"));
                log("-- " + queue.size() + " commands");
            } catch (Exception ex) { log("couldn't read commands.txt: " + ex); }
        }
        // autostart: with tekkitpt-live/autostart there, the game goes from the title screen into the test world, runs
        // the parts named in that file (the Vulkan block check if it's empty) and stays there for commands
        if (!autostarted && mc.currentScreen != null && (mc.currentScreen.getClass().getSimpleName().contains("MainMenu") || mc.currentScreen.getClass().getName().contains("custommainmenu"))) {
            autostarted = true;
            File a = new File(dir(), "autostart");
            if (a.isFile()) try {
                String what = new String(Files.readAllBytes(a.toPath()), StandardCharsets.UTF_8).trim();
                if (what.startsWith("world:")) {
                    String folder = what.substring(6).trim();
                    if (!new File(new File(mc.gameDir, "saves"), folder).isDirectory()) { log("autostart: no save " + folder); return; }
                    PackTest.backgroundOnly();
                    mc.launchIntegratedServer(folder, folder, null);
                    log("autostart: into the save " + folder);
                } else {
                    PackTest.armForLive(what);
                    log("autostart: into the test world");
                }
            } catch (Exception ex) { log("autostart failed: " + ex); }
        }
        if (locked && mc.player != null) { mc.player.setPositionAndRotation(lx, ly, lz, lyaw, lpitch); mc.player.motionX = mc.player.motionY = mc.player.motionZ = 0; }
        if (settle > 0 || shotName != null) return;
        while (!queue.isEmpty() && settle == 0 && shotName == null) {
            String l = queue.poll();
            try { run(mc, l); } catch (Throwable t) { log("ERROR " + l + ": " + t); }
        }
        if (queue.isEmpty() && settle == 0 && shotName == null && poll % 10 == 0 && frames > 0) { /* idle */ }
    }

    private long lastFrameNanos;
    private double realFrameMs;
    @SubscribeEvent
    public void render(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !on) return;
        long nowF = System.nanoTime();
        realFrameMs = lastFrameNanos == 0 ? 0 : (nowF - lastFrameNanos) / 1e6;
        lastFrameNanos = nowF;
        frameSum += realFrameMs; frames++;
        perfRecord();
        if (settle > 0) { settle--; return; }
        if (shotName != null) {
            Minecraft mc = Minecraft.getMinecraft();
            BufferedImage img = ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            shots.put(shotName, img);
            try { ImageIO.write(img, "png", new File(dir(), "shot-" + shotName + ".png")); } catch (Exception ignored) {}
            log("shot " + shotName + " " + img.getWidth() + "x" + img.getHeight() + " saved as shot-" + shotName + ".png");
            shotName = null;
            Runnable r = afterShot; afterShot = null;
            if (r != null) r.run();
        }
    }

    // ---- perf.csv: while the live folder is there, one line every 2 seconds the whole time the game runs
    private long perfStart; private double pSum, pWorst; private int pN;
    private void perfRecord() {
        double ms = realFrameMs;
        if (ms > 0 && ms < 5000) { pSum += ms; pN++; pWorst = Math.max(pWorst, ms); }
        long now = System.nanoTime();
        if (perfStart == 0) { perfStart = now; return; }
        if (now - perfStart < 2_000_000_000L) return;
        perfStart = now;
        File d = dir();
        if (!d.isDirectory() || pN == 0) { pSum = 0; pN = 0; pWorst = 0; return; }
        Minecraft mc = Minecraft.getMinecraft();
        PathTracer pt = PathTracer.INSTANCE;
        File f = new File(d, "perf.csv");
        String head = f.isFile() ? "" : "time,where,fps,avg ms,worst ms,tracer,width,height,scale,vk gpu ms,vk cpu ms,send ms,trace call ms,hand-off,render dist,x,y,z,test part\n";
        String where = mc.world == null ? "menu" : "dim " + mc.world.provider.getDimension();
        String l = String.format(Locale.ROOT, "%s,%s,%.1f,%.2f,%.1f,%s,%d,%d,%.0f%%,%.2f,%.2f,%.2f,%.2f,%s,%d,%.0f,%.0f,%.0f,%s\n",
                new java.text.SimpleDateFormat("HH:mm:ss").format(new Date()), where, 1000 / Math.max(0.01, pSum / pN), pSum / pN, pWorst,
                !pt.enabled ? "off" : pt.vkActive ? "Vulkan" : "OpenGL", pt.width, pt.height, pt.renderScale * 100, VkBridge.liveGpuMs, VkBridge.liveCpuMs, VkBridge.liveSendMs, VkBridge.liveTraceCallMs,
                VkBridge.syncMode(), mc.gameSettings.renderDistanceChunks, mc.player == null ? 0 : mc.player.posX, mc.player == null ? 0 : mc.player.posY, mc.player == null ? 0 : mc.player.posZ,
                PackTest.running() ? PackTest.part() : "");
        try { Files.write(f.toPath(), (head + l).getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (Exception ignored) {}
        pSum = 0; pN = 0; pWorst = 0;
    }

    private void run(Minecraft mc, String l) throws Exception {
        String[] a = l.split("\\s+");
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "shot": shotName = a.length > 1 ? a[1] : "now"; break;
            case "both": {
                String n = a.length > 1 ? a[1] : "view";
                PathTracer.INSTANCE.enabled = false;
                settle = 120; // Minecraft's renderer rebuilds the chunks the tracer had been drawing over
                shotName = n + "-minecraft";
                afterShot = () -> { PathTracer.INSTANCE.enabled = true; queue.addFirst("shot " + n + "-traced"); queue.addFirst("wait 45"); };
                break;
            }
            case "tracer": PathTracer.INSTANCE.enabled = a.length < 2 || !a[1].equalsIgnoreCase("off"); log("tracer " + (PathTracer.INSTANCE.enabled ? "on" : "off")); break;
            case "wait": settle = Integer.parseInt(a[1]); break;
            case "look": {
                lx = Double.parseDouble(a[1]); ly = Double.parseDouble(a[2]); lz = Double.parseDouble(a[3]);
                lyaw = a.length > 4 ? Float.parseFloat(a[4]) : 0; lpitch = a.length > 5 ? Float.parseFloat(a[5]) : 0;
                locked = true;
                server(sv -> { net.minecraft.entity.player.EntityPlayerMP p = sv.getPlayerList().getPlayers().get(0);
                    p.capabilities.allowFlying = true; p.capabilities.isFlying = true; p.sendPlayerAbilities(); p.connection.setPlayerLocation(lx, ly, lz, lyaw, lpitch); });
                settle = 20;
                log("camera at " + l.substring(5));
                break;
            }
            case "free": locked = false; log("camera free"); break;
            case "cmd": {
                String c = l.substring(4).trim();
                server(sv -> sv.getCommandManager().executeCommand(sv, c));
                log("ran /" + c);
                settle = 5;
                break;
            }
            case "pixel": {
                BufferedImage img = shots.get(a[1]);
                if (img == null) { log("no picture " + a[1]); break; }
                int x = Integer.parseInt(a[2]), y = Integer.parseInt(a[3]), r = a.length > 4 ? Integer.parseInt(a[4]) : 2;
                long sr = 0, sg = 0, sb = 0, n = 0;
                for (int yy = Math.max(0, y - r); yy <= Math.min(img.getHeight() - 1, y + r); yy++)
                    for (int xx = Math.max(0, x - r); xx <= Math.min(img.getWidth() - 1, x + r); xx++) { int c = img.getRGB(xx, yy); sr += c >> 16 & 255; sg += c >> 8 & 255; sb += c & 255; n++; }
                log(String.format(Locale.ROOT, "pixel %s %d,%d: #%02X%02X%02X", a[1], x, y, sr / Math.max(1, n), sg / Math.max(1, n), sb / Math.max(1, n)));
                break;
            }
            case "perf": {
                PathTracer pt = PathTracer.INSTANCE;
                log(String.format(Locale.ROOT, "perf: %.1f ms a frame over %d frames, %s, Vulkan %.2f ms GPU %.2f ms CPU (send %.2f, trace call %.2f), hand-off %s, stages %s",
                        frameSum / Math.max(1, frames), frames, pt.vkActive ? "Vulkan" : "OpenGL", VkBridge.liveGpuMs, VkBridge.liveCpuMs, VkBridge.liveSendMs, VkBridge.liveTraceCallMs, VkBridge.syncMode(), pt.stageSummary()));
                frameSum = 0; frames = 0;
                break;
            }
            case "info": {
                EntityPlayerSP p = mc.player;
                String look = mc.objectMouseOver == null ? "nothing" : mc.objectMouseOver.typeOfHit == net.minecraft.util.math.RayTraceResult.Type.BLOCK
                        ? mc.world.getBlockState(mc.objectMouseOver.getBlockPos()) + " at " + mc.objectMouseOver.getBlockPos() : String.valueOf(mc.objectMouseOver.entityHit);
                log(p == null ? "not in a world" : String.format(Locale.ROOT, "at %.1f %.1f %.1f yaw %.0f pitch %.0f dim %d, looking at %s; tracer %s (%s), window %dx%d",
                        p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch, p.dimension, look, PathTracer.INSTANCE.enabled ? "on" : "off", PathTracer.INSTANCE.vkActive ? "Vulkan" : "OpenGL", mc.displayWidth, mc.displayHeight));
                break;
            }
            case "set": { // set <PathTracer field> <value>: a setting of the tracer while it runs (denoise false, renderScale 0.75...)
                java.lang.reflect.Field f = PathTracer.class.getField(a[1]);
                Object v = f.getType() == boolean.class ? (Object) Boolean.parseBoolean(a[2]) : f.getType() == int.class ? (Object) Integer.parseInt(a[2]) : f.getType() == float.class ? (Object) Float.parseFloat(a[2]) : (Object) Double.parseDouble(a[2]);
                f.set(PathTracer.INSTANCE, v);
                log("set " + a[1] + " = " + f.get(PathTracer.INSTANCE));
                break;
            }
            case "profile": { // profile <seconds> [label]: where the game's own thread spends its time (sampled every 2 ms)
                int secs = a.length > 1 ? Integer.parseInt(a[1]) : 8;
                String label = a.length > 2 ? a[2] : "now";
                profile(Thread.currentThread(), secs, label);
                break;
            }
            case "reload": mc.renderGlobal.loadRenderers(); log("chunk renderers reloaded"); break;
            case "glreset": {
                org.lwjgl.opengl.GL20.glUseProgram(0);
                org.lwjgl.opengl.GL30.glBindVertexArray(0);
                org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER, 0);
                org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
                org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
                org.lwjgl.opengl.GL11.glDepthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
                org.lwjgl.opengl.GL11.glDepthMask(true);
                org.lwjgl.opengl.GL11.glColorMask(true, true, true, true);
                log("GL state reset (program, vertex array, buffers, texture unit, depth)");
                break;
            }
            case "glstate": {
                log("GL: program " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_CURRENT_PROGRAM) + ", vertex array " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_VERTEX_ARRAY_BINDING)
                        + ", array buffer " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER_BINDING) + ", texture unit " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE)
                        + ", depth func " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_DEPTH_FUNC) + ", framebuffer " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING)
                        + ", chunks rendered " + mc.renderGlobal.getDebugInfoRenders());
                break;
            }
            case "gui": mc.displayGuiScreen(null); mc.setIngameFocus(); log("screen closed"); break;
            case "quit": log("closing the game"); mc.shutdown(); break;
            default: log("unknown command: " + l);
        }
    }

    /** Public: queue commands (the pack test's autostart adds its profiling run). */
    public void queue(String... commands) { for (String c : commands) queue.add(c); }

    /**
     * A sampling profiler for the game's thread: every 2 ms its stack is read; the report counts, per method, how often
     * it was the one running (self) and, per mod or package, how often it was anywhere on the stack (inclusive), so
     * a frame's cost can be put on Minecraft, a mod or the tracer. Runs beside the game; the game goes on meanwhile.
     */
    private void profile(Thread game, int secs, String label) {
        log("profiling " + secs + " s (" + label + ")...");
        Thread t = new Thread(() -> {
            Map<String, Integer> self = new HashMap<>(), incl = new HashMap<>();
            int samples = 0;
            long end = System.nanoTime() + secs * 1_000_000_000L;
            long f0 = frames; double fs0 = frameSum;
            while (System.nanoTime() < end) {
                StackTraceElement[] st = game.getStackTrace();
                if (st.length > 0) {
                    samples++;
                    String top = null;
                    for (StackTraceElement el : st) {
                        String c = el.getClassName();
                        if (top == null && !c.startsWith("java.") && !c.startsWith("sun.") && !c.startsWith("jdk.")) top = c + "." + el.getMethodName();
                    }
                    if (top == null) top = st[0].getClassName() + "." + st[0].getMethodName();
                    // a native GL call counts with the line that called it
                    if (top.startsWith("org.lwjgl.")) for (StackTraceElement el : st) { if (!el.getClassName().startsWith("org.lwjgl.") && !el.getClassName().startsWith("java.")) { top = top.substring(top.lastIndexOf('.', top.lastIndexOf('.') - 1) + 1) + " <- " + el.getClassName() + "." + el.getMethodName(); break; } }
                    self.merge(top, 1, Integer::sum);
                    Set<String> seen = new HashSet<>();
                    for (StackTraceElement el : st) {
                        String c = el.getClassName();
                        String[] parts = c.split("\\.");
                        String pkg = parts.length >= 3 ? parts[0] + "." + parts[1] + "." + parts[2] : c;
                        if (c.startsWith("net.minecraft.") && parts.length >= 4) pkg = "net.minecraft." + parts[2] + "." + parts[3];
                        if (seen.add(pkg)) incl.merge(pkg, 1, Integer::sum);
                        String m = c.substring(c.lastIndexOf('.') + 1) + "." + el.getMethodName();
                        if (seen.add("m:" + m)) incl.merge("  " + m, 1, Integer::sum);
                    }
                }
                try { Thread.sleep(2); } catch (InterruptedException ex) { break; }
            }
            StringBuilder out = new StringBuilder();
            long fr = frames - f0;
            final int n = samples;
            out.append(String.format(Locale.ROOT, "== profile %s: %d samples over %d s, %d frames (%.1f ms a frame)%n", label, samples, secs, fr, fr > 0 ? (frameSum - fs0) / fr : 0));
            out.append("-- running (self), % of samples\n");
            self.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(30)
                    .forEach(en -> out.append(String.format(Locale.ROOT, "%5.1f%%  %s%n", 100.0 * en.getValue() / Math.max(1, n), en.getKey())));
            out.append("-- on the stack (inclusive): packages, then methods\n");
            incl.entrySet().stream().filter(en -> !en.getKey().startsWith("  ")).sorted((x, y) -> y.getValue() - x.getValue()).limit(25)
                    .forEach(en -> out.append(String.format(Locale.ROOT, "%5.1f%%  %s%n", 100.0 * en.getValue() / Math.max(1, n), en.getKey())));
            incl.entrySet().stream().filter(en -> en.getKey().startsWith("  ")).sorted((x, y) -> y.getValue() - x.getValue()).limit(60)
                    .forEach(en -> out.append(String.format(Locale.ROOT, "%5.1f%%  %s%n", 100.0 * en.getValue() / Math.max(1, n), en.getKey().trim())));
            try { Files.write(new File(dir(), "profile-" + label + ".txt").toPath(), out.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
            log("profile " + label + " written: profile-" + label + ".txt");
        }, "Tekkit PT profiler");
        t.setDaemon(true);
        t.start();
    }

    private void server(java.util.function.Consumer<MinecraftServer> job) {
        MinecraftServer sv = Minecraft.getMinecraft().getIntegratedServer();
        if (sv == null) { log("no single-player server (commands need a single-player world)"); return; }
        try { sv.addScheduledTask(() -> job.accept(sv)).get(); } catch (Exception ex) { log("server: " + ex); }
    }
}
