package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.EntityCapture;
import net.minecraft.client.renderer.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Display lists, for EntityCapture: renderers that draw their quads once into a list (Energy Control's timer) and
 * call it each frame. While a list is made, its quads and matrix calls are followed; when the dry pass calls it,
 * its quads become boxes.
 */
@Mixin(GlStateManager.class)
public abstract class GlStateManagerMixin {
    @Inject(method = "glNewList", at = @At("HEAD"))
    private static void tekkitpt$newList(int list, int mode, CallbackInfo ci) { if (mode == 4864) EntityCapture.listStart(list); } // GL_COMPILE
    @Inject(method = "glEndList", at = @At("HEAD"))
    private static void tekkitpt$endList(CallbackInfo ci) { EntityCapture.listEnd(); }
    @Inject(method = "callList", at = @At("HEAD"))
    private static void tekkitpt$callList(int list, CallbackInfo ci) { if (EntityCapture.active) EntityCapture.callList(list); }
    @Inject(method = "pushMatrix", at = @At("HEAD"))
    private static void tekkitpt$push(CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listPush(); }
    @Inject(method = "popMatrix", at = @At("HEAD"))
    private static void tekkitpt$pop(CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listPop(); }
    @Inject(method = "loadIdentity", at = @At("HEAD"))
    private static void tekkitpt$identity(CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listIdentity(); }
    @Inject(method = "translate(FFF)V", at = @At("HEAD"))
    private static void tekkitpt$translateF(float x, float y, float z, CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listMatrix(EntityCapture.translation(x, y, z)); }
    @Inject(method = "translate(DDD)V", at = @At("HEAD"))
    private static void tekkitpt$translateD(double x, double y, double z, CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listMatrix(EntityCapture.translation(x, y, z)); }
    @Inject(method = "scale(FFF)V", at = @At("HEAD"))
    private static void tekkitpt$scaleF(float x, float y, float z, CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listMatrix(EntityCapture.scaling(x, y, z)); }
    @Inject(method = "scale(DDD)V", at = @At("HEAD"))
    private static void tekkitpt$scaleD(double x, double y, double z, CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listMatrix(EntityCapture.scaling(x, y, z)); }
    @Inject(method = "rotate(FFFF)V", at = @At("HEAD"))
    private static void tekkitpt$rotate(float a, float x, float y, float z, CallbackInfo ci) { if (EntityCapture.compiling()) EntityCapture.listMatrix(EntityCapture.rotation(a, x, y, z)); }
}
