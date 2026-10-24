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
@Mod(modid = BetaPT.MOD_ID, name = "Tekkit Path Tracer", version = "0.1.0", clientSideOnly = true, acceptableRemoteVersions = "*")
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
        com.mrmcclean.betapt.config.BetaPTKeys.register();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(com.mrmcclean.betapt.client.PtHooks.INSTANCE);
        if (com.mrmcclean.betapt.test.QuickTest.ON) net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new com.mrmcclean.betapt.test.QuickTest());
        LOGGER.info("Tekkit Path Tracer {} loaded.", version);
    }
}
