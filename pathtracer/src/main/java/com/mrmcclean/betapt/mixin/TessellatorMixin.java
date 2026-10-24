package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.EntityCapture;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Geometry drawn without model boxes (tile entity renderers that draw quads themselves, Forge's fast ones, items,
 * paintings, falling blocks): during the dry capture pass its quads go to EntityCapture as thin boxes.
 */
@Mixin(Tessellator.class)
public abstract class TessellatorMixin {
    @Shadow @Final private BufferBuilder buffer;

    @Inject(method = "draw", at = @At("HEAD"))
    private void tekkitpt$draw(CallbackInfo ci) {
        if (EntityCapture.active) EntityCapture.tessellatorDraw(buffer);
    }
}
