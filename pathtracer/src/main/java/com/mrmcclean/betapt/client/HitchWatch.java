package com.mrmcclean.betapt.client;

import com.mrmcclean.betapt.BetaPT;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Finds what a hitch is: when the game's world (the built-in server) hasn't ticked for a second, or the picture
 * hasn't changed for half a second, what that thread is doing is written to .minecraft/tekkitpt-hitches.log (once per
 * hitch, a few samples while it lasts). Costs nothing otherwise: a background thread looks twice a tenth of a second.
 * -Dtekkitpt.hitchWatch=false turns it off.
 */
public final class HitchWatch {
    public static final HitchWatch INSTANCE = new HitchWatch();
    private HitchWatch() {}

    private volatile long lastFrame = System.nanoTime();
    private volatile int lastTick = -1;
    private volatile long lastTickChange = System.nanoTime();
    private Thread client, server;
    private File out;

    public static void start(Minecraft mc) {
        if ("false".equals(System.getProperty("tekkitpt.hitchWatch"))) return;
        INSTANCE.out = new File(mc.gameDir, "tekkitpt-hitches.log");
        INSTANCE.client = Thread.currentThread();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(INSTANCE);
        Thread t = new Thread(INSTANCE::watch, "tekkitpt-hitch-watch");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    @SubscribeEvent
    public void frame(TickEvent.RenderTickEvent e) { if (e.phase == TickEvent.Phase.END) lastFrame = System.nanoTime(); }

    private void watch() {
        long clientHitch = 0, serverHitch = 0; int clientSamples = 0, serverSamples = 0;
        while (true) {
            try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            try {
                Minecraft mc = Minecraft.getMinecraft();
                long now = System.nanoTime();
                boolean playing = mc.world != null && mc.player != null && !mc.isGamePaused();
                // the picture
                long since = now - lastFrame;
                if (playing && since > 500_000_000L && clientSamples < 4 && (clientHitch == 0 || now - clientHitch > 400_000_000L)) {
                    if (clientHitch == 0) write("game (client) froze for " + since / 1_000_000 + " ms so far", client);
                    else write("  ...still frozen at " + since / 1_000_000 + " ms", client);
                    clientHitch = now; clientSamples++;
                } else if (since < 100_000_000L) { if (clientHitch != 0) write("game unfroze", null); clientHitch = 0; clientSamples = 0; }
                // the world
                MinecraftServer sv = mc.getIntegratedServer();
                if (sv == null || !playing) { lastTick = -1; serverHitch = 0; serverSamples = 0; continue; }
                if (server == null || !server.isAlive()) for (Thread th : Thread.getAllStackTraces().keySet()) if ("Server thread".equals(th.getName())) server = th;
                int tick = sv.getTickCounter();
                if (tick != lastTick) {
                    if (serverHitch != 0) write("world ticking again after " + (now - lastTickChange) / 1_000_000 + " ms", null);
                    lastTick = tick; lastTickChange = now; serverHitch = 0; serverSamples = 0;
                    continue;
                }
                long stuck = now - lastTickChange;
                if (stuck > 1_000_000_000L && server != null && serverSamples < 5 && (serverHitch == 0 || now - serverHitch > 1_000_000_000L)) {
                    write((serverHitch == 0 ? "world (server) stopped ticking: " : "  ...still stopped: ") + stuck / 1_000_000 + " ms", server);
                    serverHitch = now; serverSamples++;
                }
            } catch (Throwable ignored) {}
        }
    }

    private void write(String what, Thread th) {
        StringBuilder s = new StringBuilder(new SimpleDateFormat("HH:mm:ss.SSS").format(new Date())).append(' ').append(what).append('\n');
        if (th != null) {
            StackTraceElement[] st = th.getStackTrace();
            for (int i = 0; i < Math.min(40, st.length); i++) s.append("    at ").append(st[i]).append('\n');
        }
        BetaPT.LOGGER.info("Hitch: {}", what);
        try { Files.write(out.toPath(), s.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (Exception ignored) {}
    }
}
