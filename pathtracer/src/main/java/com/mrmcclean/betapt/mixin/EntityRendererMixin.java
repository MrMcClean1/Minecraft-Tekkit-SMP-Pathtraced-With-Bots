package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.client.PtHooks;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockRenderLayer;
import org.spongepowered.asm.mixin.Mixin;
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
        // Distant Horizons' far terrain behind the traced world (its own hooks, without Minecraft's terrain)
        if (com.mrmcclean.betapt.compat.DistantHorizonsBridge.active()) com.mrmcclean.betapt.compat.DistantHorizonsBridge.render(rg, layer, partialTicks, pass, entity);
        return 0;
    }

    @Inject(method = "updateCameraAndRender", at = @At("HEAD"))
    private void tekkitpt$frameStart(float partialTicks, long nanoTime, CallbackInfo ci) { PtHooks.frameStart(); }

    @Inject(method = "updateCameraAndRender", at = @At("RETURN"))
    private void tekkitpt$frameEnd(float partialTicks, long nanoTime, CallbackInfo ci) { PtHooks.frameEnd(); }
}
