package com.mrmcclean.betapt;

import com.mrmcclean.betapt.config.BetaPTConfig;
import com.mrmcclean.betapt.render.PathTracer;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The Beta Path Tracer on Minecraft 1.12.2 / Forge (Tekkit SMP). Client only: a server never loads it.
 * The OpenGL side starts when the first frame is drawn (EntityRendererMixin), once the window exists.
 */
@Mod(modid = BetaPT.MOD_ID, name = "Tekkit Path Tracer", version = "2.0.61", clientSideOnly = true, acceptableRemoteVersions = "*",
        guiFactory = "com.mrmcclean.betapt.gui.PtGuis")
public class BetaPT {
    public static final String MOD_ID = "tekkitpt";
    public static final Logger LOGGER = LogManager.getLogger("TekkitPT");
    public static String version = "dev";

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        version = Loader.instance().activeModContainer() != null ? Loader.instance().activeModContainer().getVersion() : "dev";
        BetaPTConfig.load();
        PathTracer.INSTANCE.enabled = BetaPTConfig.startEnabled;
        com.mrmcclean.betapt.config.PtSettings.load();
        try { com.mrmcclean.betapt.gl.GlProbe.probe(); } catch (Throwable t) { LOGGER.warn("OpenGL probe failed", t); }
        com.mrmcclean.betapt.config.BetaPTKeys.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.gui.PtGuis.EVENTS);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.client.PtHooks.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.client.InvTweaks112.INSTANCE);
        com.mrmcclean.betapt.test.PackTest.arm(net.minecraft.client.Minecraft.getMinecraft());
        com.mrmcclean.betapt.test.LiveProbe.launch(net.minecraft.client.Minecraft.getMinecraft());
        com.mrmcclean.betapt.client.HitchWatch.start(net.minecraft.client.Minecraft.getMinecraft());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.test.PackTest.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.test.LiveProbe.INSTANCE);
        LOGGER.info("Tekkit Path Tracer {} loaded.", version);
    }
}
