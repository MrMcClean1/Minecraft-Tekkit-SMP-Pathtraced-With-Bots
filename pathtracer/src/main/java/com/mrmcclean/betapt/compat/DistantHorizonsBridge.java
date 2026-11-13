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
    private static boolean failed, loggedCause;
    private static int failsInARow;
    public static String mode = System.getProperty("betapt.dhMode", "far");

    /** For the pack test: mode, hooks and failures. */
    public static String status() {
        return "mode " + mode + (overrideStatus.isEmpty() ? "" : ", " + overrideStatus) + ", hooks " + (head != null || tail != null ? "found" : "not looked up yet") + (failed ? ", stopped after repeated failures" : failsInARow > 0 ? ", failing " + failsInARow + " frames" : "");
    }

    public static boolean active() {
        if (present == null) present = Loader.isModLoaded("distanthorizons");
        return present && !failed && !"off".equalsIgnoreCase(mode);
    }

    /**
     * DH's far terrain, drawn into the cleared depth before the tracer's picture goes on top (PathTracer.present).
     * Minecraft's lightmap is on while it draws, as it is inside renderBlockLayer (unlit, DH's terrain came out black).
     */
    /**
     * DH takes its camera from ActiveRenderInfo, which Minecraft fills right after the tracer has run: called at the
     * start of the tracer's frame (PtHooks.traceWorld), while OpenGL holds exactly the camera Minecraft just set up.
     * (Read later, inside the tracer's picture, the matrices were no longer the camera's and DH's land was drawn in
     * the wrong place; never read, they were last frame's, or missing on the first frame.)
     */
    public static void captureCamera() {
        if (!active()) return;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.getRenderViewEntity() == null) return;
        net.minecraft.client.renderer.ActiveRenderInfo.updateRenderInfo(mc.getRenderViewEntity(), mc.gameSettings.thirdPersonView == 2);
    }

    // ---- DH settings that don't fit a traced world, overridden (not saved to DH's config) only while the tracer draws:
    //  vanillaFadeMode: DH fades Minecraft's chunks into its terrain after Minecraft's terrain passes; with the tracer
    //    there are none, and the fade put dithered patches of far terrain into the traced sky.
    //  ditherDhFade: DH's own terrain dithered away near the camera: the leftover dots of near LOD trees floated in the sky.
    //  enableCloudRendering: DH's clouds are drawn colour-only behind the traced picture, then Minecraft's clouds on
    //    top of them, so both showed cut into each other. Minecraft's clouds stay (they match the cloud shadows).
    private static boolean overridden, overrideFailed;
    private static final java.util.Map<String, Object> ORIGINAL = new java.util.HashMap<>();
    private static final String[][] OVERRIDES = {
            {"com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Quality", "vanillaFadeMode", "enum:com.seibel.distanthorizons.api.enums.config.EDhApiMcRenderingFadeMode:NONE"},
            {"com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Quality", "ditherDhFade", "false"},
            {"com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$GenericRendering", "enableCloudRendering", "false"}};
    /** The pack test's sky check: the overrides stay on for Minecraft's own picture too (else DH's clouds are in it as a second layer). */
    public static boolean hold;
    /** What the overrides did, for the pack test. */
    public static String overrideStatus = "";

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void overrides(boolean tracing) {
        tracing |= hold;
        if (overrideFailed || tracing == overridden || !active() || Boolean.getBoolean("betapt.dhKeepSettings")) return;
        overridden = tracing;
        StringBuilder s = new StringBuilder();
        for (String[] o : OVERRIDES) {
            try {
                Object entry = Class.forName(o[0]).getField(o[1]).get(null);
                Object v = null;
                if (tracing) {
                    if (o[2].startsWith("enum:")) { String[] e = o[2].split(":"); v = Enum.valueOf((Class) Class.forName(e[1]), e[2]); }
                    else v = Boolean.valueOf(o[2]);
                }
                boolean api = (Boolean) entry.getClass().getMethod("getAllowApiOverride").invoke(entry);
                if (api) entry.getClass().getMethod("setApiValue", Object.class, String.class).invoke(entry, v, "tekkitpt");
                else {
                    // not open to the API: set without saving, and the player's own value put back afterwards
                    if (tracing) ORIGINAL.put(o[1], entry.getClass().getMethod("get").invoke(entry));
                    Object back = tracing ? v : ORIGINAL.get(o[1]);
                    if (back != null) entry.getClass().getMethod("setWithoutSaving", Object.class).invoke(entry, back);
                }
                s.append(o[1]).append(tracing ? "=" + v : " restored").append(' ');
            } catch (Throwable t) {
                s.append(o[1]).append(" failed (").append(t.getClass().getSimpleName()).append(") ");
                if (t instanceof ClassNotFoundException || t instanceof NoSuchFieldException || t instanceof NoSuchMethodException) overrideFailed = true;
            }
        }
        overrideStatus = s.toString().trim();
        com.mrmcclean.betapt.BetaPT.LOGGER.info("Distant Horizons settings while path tracing: {}", overrideStatus);
    }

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
        if (failed) return;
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
            failsInARow = 0;
        } catch (Throwable e) {
            // DH isn't ready for the first frames after joining a world: skip the frame, try again, and only give
            // up when it keeps failing (a few seconds' worth of frames)
            Throwable c = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            if (!loggedCause) { loggedCause = true; com.mrmcclean.betapt.BetaPT.LOGGER.warn("Distant Horizons far terrain skipped a frame while path tracing (trying again)", c); }
            if (++failsInARow > 600) {
                failed = true;
                com.mrmcclean.betapt.BetaPT.LOGGER.warn("Distant Horizons far terrain stopped while path tracing: {}", c.toString());
            }
        }
    }
}
