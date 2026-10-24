package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.EntityCapture;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One mob's boxes start and end around its renderer (the dry pass only records while EntityCapture.active). */
@Mixin(RenderManager.class)
public abstract class RenderManagerMixin {
    @Inject(method = "renderEntity", at = @At("HEAD"))
    private void tekkitpt$begin(Entity e, double x, double y, double z, float yaw, float partial, boolean debug, CallbackInfo ci) {
        if (EntityCapture.active) EntityCapture.beginEntity(e, partial, x, y, z);
    }

    @Inject(method = "renderEntity", at = @At("RETURN"))
    private void tekkitpt$end(Entity e, double x, double y, double z, float yaw, float partial, boolean debug, CallbackInfo ci) {
        if (EntityCapture.active) EntityCapture.endEntity();
    }
}
