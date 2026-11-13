package com.mrmcclean.betapt.config;

import com.mrmcclean.betapt.BetaPT;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Settings read from .minecraft/config/betapt.properties at startup (the window settings windowFit and borderless are
 * read even earlier, by core.PtCore). Missing file or keys fall back to the defaults below. Keys from the Beta tracer's
 * benchmark and multiplayer tests (autotest*, modtest.server, test.server) are no longer read.
 */
public final class BetaPTConfig {
    public static boolean startEnabled = true;
    /** The pack test at the next title screen (Effects > "Test at title screen", or modtest=true in the file). */
    public static boolean modtest = false, modtestQuick = false;
    /** modtest.once: switch the test back off once it has started (tests started from the menu) */
    public static boolean modtestOnce = false;

    private BetaPTConfig() {}

    public static Path gameDir() {
        return net.minecraft.client.Minecraft.getMinecraft().gameDir.toPath();
    }

    public static void load() {
        Path file = gameDir().resolve("config").resolve("betapt.properties");
        if (!Files.exists(file)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        } catch (IOException e) {
            BetaPT.LOGGER.error("Could not read {}", file, e);
            return;
        }
        startEnabled = bool(p, "enabled", startEnabled);
        modtest = bool(p, "modtest", modtest);
        modtestQuick = bool(p, "modtest.quick", modtestQuick);
        modtestOnce = bool(p, "modtest.once", modtestOnce);
        BetaPT.LOGGER.info("Loaded {}", file);
    }

    // ------------------------------------------------------------------ the menu's test switch

    public enum TestMode { OFF("Off"), QUICK("Quick"), FULL("Full");
        public final String label; TestMode(String l) { label = l; } }

    /** The test that runs at the next title screen, as the menu shows it. */
    public static TestMode testMode() {
        if (!modtest) return TestMode.OFF;
        return modtestQuick ? TestMode.QUICK : TestMode.FULL;
    }

    /**
     * Sets the test for the next title screen (Quick: a few minutes; Full: everything) and writes it to
     * betapt.properties. Started from the menu, a test runs once: it switches itself back off when it starts.
     */
    public static void setTestMode(TestMode m) {
        modtest = m != TestMode.OFF;
        modtestQuick = m == TestMode.QUICK;
        modtestOnce = true;
        java.util.Map<String, String> v = new java.util.LinkedHashMap<>();
        v.put("modtest", Boolean.toString(modtest));
        v.put("modtest.quick", Boolean.toString(modtestQuick));
        v.put("modtest.once", "true");
        setProperties(v);
    }

    /** Changes (or adds) these keys in betapt.properties, keeping every other line and comment as it is. */
    public static void setProperties(java.util.Map<String, String> values) {
        Path file = gameDir().resolve("config").resolve("betapt.properties");
        try {
            java.util.List<String> lines = Files.exists(file) ? new java.util.ArrayList<>(Files.readAllLines(file)) : new java.util.ArrayList<>();
            java.util.Set<String> done = new java.util.HashSet<>();
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i).trim();
                if (l.startsWith("#") || !l.contains("=")) continue;
                String k = l.substring(0, l.indexOf('=')).trim();
                if (values.containsKey(k)) { lines.set(i, k + "=" + values.get(k)); done.add(k); }
            }
            for (var e : values.entrySet()) if (!done.contains(e.getKey())) lines.add(e.getKey() + "=" + e.getValue());
            Files.createDirectories(file.getParent());
            Files.write(file, lines);
        } catch (IOException e) {
            BetaPT.LOGGER.error("Could not write {}", file, e);
        }
    }

    private static boolean bool(Properties p, String key, boolean def) {
        return Boolean.parseBoolean(p.getProperty(key, Boolean.toString(def)).trim());
    }
}
