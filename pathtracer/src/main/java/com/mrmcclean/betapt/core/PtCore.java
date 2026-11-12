package com.mrmcclean.betapt.core;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;
import zone.rong.mixinbooter.IEarlyMixinLoader;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Loads the mixins into Minecraft's own classes (early, through MixinBooter). */
@IFMLLoadingPlugin.Name("TekkitPT")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
public final class PtCore implements IFMLLoadingPlugin, IEarlyMixinLoader {
    @Override public List<String> getMixinConfigs() { return Collections.singletonList("mixins.tekkitpt.json"); }
    @Override public String[] getASMTransformerClass() { return new String[0]; }
    @Override public String getModContainerClass() { return null; }
    @Override public String getSetupClass() { return null; }
    /** Window sized to fill the screen (config/betapt.properties windowFit=true, the default); borderless=true drops its frame. */
    public static boolean windowFit = true, borderless = false;
    /** A pack test is armed for this launch (as PackTest.arm will find it): the window isn't made to fill the screen. */
    public static boolean testLaunch;

    /** Runs before Minecraft makes its window: LWJGL only drops the window's borders if told before it exists. */
    @Override public void injectData(Map<String, Object> data) {
        Object dir = data.get("mcLocation");
        String prop = System.getProperty("tekkitpt.test", "");
        testLaunch = (!prop.isEmpty() && !prop.equals("false")) || !System.getProperty("tekkitsmp.test", "").isEmpty();
        if (dir instanceof java.io.File) {
            java.io.File gameDir = (java.io.File) dir;
            testLaunch |= new java.io.File(new java.io.File(gameDir, "tekkitpt-test"), "run").isFile()
                    || new java.io.File(new java.io.File(gameDir, "tekkitsmp-test"), "run").isFile();
            java.io.File f = new java.io.File(new java.io.File(gameDir, "config"), "betapt.properties");
            if (f.isFile()) try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                java.util.Properties p = new java.util.Properties();
                p.load(in);
                windowFit = !"false".equalsIgnoreCase(p.getProperty("windowFit", "true").trim());
                borderless = "true".equalsIgnoreCase(p.getProperty("borderless", "false").trim());
                testLaunch |= "true".equalsIgnoreCase(p.getProperty("modtest", "false").trim());
            } catch (Exception ignored) {}
        }
        if (borderless) System.setProperty("org.lwjgl.opengl.Window.undecorated", "true");
    }
    @Override public String getAccessTransformerClass() { return null; }
}
