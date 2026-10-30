package com.mrmcclean.betapt.compat;

import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraftforge.fml.common.Loader;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;

/**
 * Distant Horizons with the path tracer: the tracer draws everything inside the render distance (and writes its
 * depth), and DH's far terrain is drawn behind it, filling in out to DH's distance where the tracer sees only sky.
 * DH draws its terrain from inside RenderGlobal.renderBlockLayer, which the tracer skips (it draws the world
 * itself), so its two handlers there are called directly, without Minecraft's or Nothirium's own terrain.
 * Option (betapt.properties dhMode): far (default), off, or trace (path trace DH's terrain too: not built yet,
 * falls back to far).
 */
public final class DistantHorizonsBridge {
    private DistantHorizonsBridge() {}
    private static Boolean present;
    private static Method head, tail;
    private static boolean failed;
    public static String mode = System.getProperty("betapt.dhMode", "far");

    public static boolean active() {
        if (present == null) present = Loader.isModLoaded("distanthorizons");
        return present && !failed && !"off".equalsIgnoreCase(mode);
    }

    /**
     * DH's far terrain, drawn into the cleared depth before the tracer's picture goes on top (PathTracer.present).
     * Minecraft's lightmap is on while it draws, as it is inside renderBlockLayer (unlit, DH's terrain came out black).
     */
    public static void renderBehind(float partial) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.renderGlobal == null || mc.getRenderViewEntity() == null) return;
        mc.entityRenderer.enableLightmap();
        try {
            render(mc.renderGlobal, BlockRenderLayer.SOLID, partial, 2, mc.getRenderViewEntity());
            render(mc.renderGlobal, BlockRenderLayer.TRANSLUCENT, partial, 2, mc.getRenderViewEntity());
        } finally {
            mc.entityRenderer.disableLightmap();
        }
    }

    /** DH's part of renderBlockLayer for this layer. */
    public static void render(RenderGlobal rg, BlockRenderLayer layer, double partial, int pass, Entity view) {
        try {
            if (head == null && tail == null) {
                for (Method m : RenderGlobal.class.getDeclaredMethods()) {
                    String n = m.getName();
                    if (m.getParameterCount() != 5) continue;
                    if (n.endsWith("renderChunkLayerHead")) { m.setAccessible(true); head = m; }
                    if (n.endsWith("renderChunkLayerTail")) { m.setAccessible(true); tail = m; }
                }
                if (head == null && tail == null) { failed = true; com.mrmcclean.betapt.BetaPT.LOGGER.warn("Distant Horizons is installed but its terrain hooks weren't found; no far terrain while path tracing"); return; }
                com.mrmcclean.betapt.BetaPT.LOGGER.info("Distant Horizons: far terrain drawn behind the path traced world");
            }
            if (head != null) head.invoke(rg, layer, partial, pass, view, new CallbackInfoReturnable<Integer>("renderBlockLayer", true, 0));
            if (tail != null) tail.invoke(rg, layer, partial, pass, view, new CallbackInfoReturnable<Integer>("renderBlockLayer", true, 0));
        } catch (Throwable e) {
            failed = true;
            com.mrmcclean.betapt.BetaPT.LOGGER.warn("Distant Horizons far terrain stopped while path tracing: {}", e.toString());
        }
    }
}
