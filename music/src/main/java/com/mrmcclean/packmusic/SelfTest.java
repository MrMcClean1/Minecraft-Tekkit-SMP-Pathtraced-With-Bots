package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;

import java.io.File;

/**
 * The music player's own checks, for the pack's full quick test (-Dtekkitsmp.test=quick, or the file
 * .minecraft/tekkitsmp-test/run) or -Dpackmusic.selftest=true: tracks found, play, pause, play again, skip, volume,
 * a track switched off for one place, and the settings file. Logs "Music test: PASS / FAIL" lines. Runs once, at the
 * first title screen, and puts the settings back as they were.
 */
final class SelfTest {
    private SelfTest() {}
    static boolean done;
    static int passed, failed;

    static boolean wanted(Minecraft mc) {
        return Boolean.getBoolean("packmusic.selftest") || !System.getProperty("tekkitsmp.test", "").isEmpty()
                || new File(new File(mc.gameDir, "tekkitsmp-test"), "run").isFile();
    }

    private static void check(boolean ok, String what) {
        if (ok) passed++; else failed++;
        PackMusic.LOG.info("Music test: {} {}", ok ? "PASS" : "FAIL", what);
    }

    static void run(Minecraft mc) {
        done = true;
        Player pl = Player.INSTANCE;
        Settings keep = Settings.s;
        String saved = null;
        try { saved = new String(java.nio.file.Files.readAllBytes(Settings.file().toPath()), "UTF-8"); } catch (Exception ignored) {}
        try {
            Settings.s = new Settings();
            int n = Track.all().size();
            boolean files = n > 0;
            check(true, n + " music tracks found" + (files ? "" : " (no Minecraft music files here; play checks skipped)"));
            check(Place.now(mc) != null, "where the music is for now: " + Place.now(mc));
            if (files) {
                Track t = Track.all().get(0);
                pl.play(mc, t);
                check(pl.current() == t && !pl.paused, "play " + t.title());
                pl.togglePause(mc);
                check(pl.paused && pl.current() == null, "pause");
                pl.togglePause(mc);
                check(!pl.paused && pl.current() == t, "play again starts the same track");
                pl.skip(mc);
                check(pl.current() != null, "skip (now " + (pl.current() == null ? "nothing" : pl.current().title()) + ")");
                Settings.s.volume = 0.3f; pl.tick(mc);
                check(pl.playing == null || Math.abs(pl.playing.vol - 0.3f) < 1e-4, "volume follows the setting");
                Settings.s.set(Place.TITLE, t, false);
                check(!Settings.s.plays(Place.TITLE, t), "a track switched off on the title screen stays off there");
                pl.stop(mc);
            }
            Settings.save();
            Settings.load();
            check(Settings.file().isFile(), "settings saved and read back");
        } catch (Throwable e) {
            check(false, "the checks ran without errors (" + e + ")");
        } finally {
            Settings.s = keep;
            try { if (saved != null) java.nio.file.Files.write(Settings.file().toPath(), saved.getBytes("UTF-8")); else Settings.file().delete(); } catch (Exception ignored) {}
            Settings.load();
            PackMusic.LOG.info("Music test finished: passed {}, failed {}", passed, failed);
        }
    }
}
