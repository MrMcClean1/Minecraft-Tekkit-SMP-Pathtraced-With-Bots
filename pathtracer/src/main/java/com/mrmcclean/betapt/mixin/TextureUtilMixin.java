package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.EntityCapture;
import net.minecraft.client.renderer.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A texture deleted (a player leaving, a resource reload): its skin layer is freed, as its number comes back later. */
@Mixin(TextureUtil.class)
public abstract class TextureUtilMixin {
    @Inject(method = "deleteTexture", at = @At("HEAD"))
    private static void tekkitpt$delete(int id, CallbackInfo ci) { EntityCapture.forgetTexture(id); }

    @Inject(method = "allocateTextureImpl", at = @At("HEAD"))
    private static void tekkitpt$alloc(int id, int levels, int w, int h, CallbackInfo ci) { EntityCapture.forgetTexture(id); }
}
