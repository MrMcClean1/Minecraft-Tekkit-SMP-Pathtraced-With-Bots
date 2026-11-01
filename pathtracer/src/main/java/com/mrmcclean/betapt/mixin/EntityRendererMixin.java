package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.client.PtHooks;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The core hook: swaps 1.12's sky and terrain for the path tracer. The rest of the frame runs as normal: right after
 * the camera is set up the tracer draws the world with that exact camera and fills the depth buffer from its own ray
 * hits, then Minecraft draws entities, tile entities, particles, the block outline, rain, clouds and your hand, which
 * sort in front of or behind the traced blocks because the depth is real.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    /** The first clear wipes colour and depth before the world is drawn: the path tracer fills both itself. */
    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;clear(I)V", ordinal = 0))
    private void tekkitpt$clear(int mask) {
        if (!PtHooks.active()) GlStateManager.clear(mask);
    }

    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;setupCameraTransform(FI)V", shift = At.Shift.AFTER))
    private void tekkitpt$trace(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
        PtHooks.dryPass(partialTicks);
        PtHooks.traceWorld(partialTicks);
    }

    /** Minecraft's own entity pass (after the tracer): mob and tile entity models are skipped when the tracer drew them. */
    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderEntities(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/renderer/culling/ICamera;F)V"))
    private void tekkitpt$entities(RenderGlobal rg, Entity view, net.minecraft.client.renderer.culling.ICamera camera, float partialTicks) {
        com.mrmcclean.betapt.render.EntityCapture.suppressModels = PtHooks.active() && com.mrmcclean.betapt.render.PathTracer.INSTANCE.tracesMobs();
        try {
            rg.renderEntities(view, camera, partialTicks);
        } finally {
            com.mrmcclean.betapt.render.EntityCapture.suppressModels = false;
        }
    }

    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderSky(FI)V"))
    private void tekkitpt$sky(RenderGlobal rg, float partialTicks, int pass) {
        if (!PtHooks.active()) rg.renderSky(partialTicks, pass);
    }

    /** Minecraft's terrain layers (solid, cutout, translucent): skipped, the path tracer drew the world. */
    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderBlockLayer(Lnet/minecraft/util/BlockRenderLayer;DILnet/minecraft/entity/Entity;)I"))
    private int tekkitpt$terrain(RenderGlobal rg, BlockRenderLayer layer, double partialTicks, int pass, Entity entity) {
        if (!PtHooks.active()) return rg.renderBlockLayer(layer, partialTicks, pass, entity);
        // Distant Horizons' far terrain is drawn by the tracer, under its picture (DistantHorizonsBridge.renderBehind)
        return 0;
    }

    // ---- your hand and held item: Minecraft draws them over the traced picture, so they get the traced light
    @Shadow @Final private int[] lightmapColors;
    @Shadow @Final private DynamicTexture lightmapTexture;
    private final int[] tekkitpt$lightmap = new int[256];
    private boolean tekkitpt$handLit;

    /**
     * Minecraft lights the hand from the world's light levels through its 16x16 lightmap. While it draws the hand,
     * every lightmap entry becomes the traced light where the hand is (the probe in front of the camera), so a held
     * pickaxe is as bright as the wall next to it: dim in a cave the tracer shows dim, warm by a torch, not the
     * flat light-level look. The real lightmap goes back right after.
     */
    @Inject(method = "renderHand", at = @At("HEAD"))
    private void tekkitpt$handStart(float partialTicks, int pass, CallbackInfo ci) {
        com.mrmcclean.betapt.render.PathTracer pt = com.mrmcclean.betapt.render.PathTracer.INSTANCE;
        tekkitpt$handLit = PtHooks.active() && pt.handLightValid && !pt.tracesHand(net.minecraft.client.Minecraft.getMinecraft())
                && lightmapColors != null && lightmapColors.length >= 256;
        if (!tekkitpt$handLit) return;
        System.arraycopy(lightmapColors, 0, tekkitpt$lightmap, 0, 256);
        int r = Math.round(Math.min(1f, pt.handLight[0]) * 255), g = Math.round(Math.min(1f, pt.handLight[1]) * 255), b = Math.round(Math.min(1f, pt.handLight[2]) * 255);
        int c = 0xFF000000 | r << 16 | g << 8 | b;
        java.util.Arrays.fill(lightmapColors, 0, 256, c);
        lightmapTexture.updateDynamicTexture();
    }

    @Inject(method = "renderHand", at = @At("RETURN"))
    private void tekkitpt$handEnd(float partialTicks, int pass, CallbackInfo ci) {
        if (!tekkitpt$handLit) return;
        tekkitpt$handLit = false;
        System.arraycopy(tekkitpt$lightmap, 0, lightmapColors, 0, 256);
        lightmapTexture.updateDynamicTexture();
    }

    @Inject(method = "updateCameraAndRender", at = @At("HEAD"))
    private void tekkitpt$frameStart(float partialTicks, long nanoTime, CallbackInfo ci) { PtHooks.frameStart(); }

    @Inject(method = "updateCameraAndRender", at = @At("RETURN"))
    private void tekkitpt$frameEnd(float partialTicks, long nanoTime, CallbackInfo ci) { PtHooks.frameEnd(); }
}
