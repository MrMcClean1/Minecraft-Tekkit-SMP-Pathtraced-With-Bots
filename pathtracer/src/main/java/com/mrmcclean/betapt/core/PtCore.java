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
    /** Borderless window at the monitor's resolution (config/betapt.properties borderless=true, the default). */
    public static boolean borderless = true;

    /** Runs before Minecraft makes its window: LWJGL only drops the window's borders if told before it exists. */
    @Override public void injectData(Map<String, Object> data) {
        Object dir = data.get("mcLocation");
        if (dir instanceof java.io.File) {
            java.io.File f = new java.io.File(new java.io.File((java.io.File) dir, "config"), "betapt.properties");
            if (f.isFile()) try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                java.util.Properties p = new java.util.Properties();
                p.load(in);
                borderless = !"false".equalsIgnoreCase(p.getProperty("borderless", "true").trim());
            } catch (Exception ignored) {}
        }
        if (borderless) System.setProperty("org.lwjgl.opengl.Window.undecorated", "true");
    }
    @Override public String getAccessTransformerClass() { return null; }
}
