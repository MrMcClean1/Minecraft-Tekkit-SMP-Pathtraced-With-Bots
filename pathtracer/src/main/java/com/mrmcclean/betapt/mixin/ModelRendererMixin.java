package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.api.PtModelBox;

import com.mrmcclean.betapt.render.EntityCapture;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Model parts while the path tracer traces mobs: in the dry pass each box is recorded (EntityCapture) with the part's
 * transform, as ModelRenderer.render would apply it, and the children follow; in Minecraft's real entity pass the
 * models aren't drawn (the tracer drew them). Anything that isn't a model part (items, name tags, arrows) still draws.
 */
@Mixin(ModelRenderer.class)
public abstract class ModelRendererMixin {
    @Shadow public boolean isHidden;
    @Shadow public boolean showModel;
    @Shadow public float rotationPointX, rotationPointY, rotationPointZ, rotateAngleX, rotateAngleY, rotateAngleZ, offsetX, offsetY, offsetZ;
    @Shadow public List<ModelBox> cubeList;
    @Shadow public List<ModelRenderer> childModels;
    @Shadow public float textureWidth, textureHeight;

    @Inject(method = "render(F)V", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$render(float scale, CallbackInfo ci) {
        if (EntityCapture.suppressModels && !EntityCapture.active) { ci.cancel(); return; }
        if (!EntityCapture.active) return;
        ci.cancel();
        if (isHidden || !showModel) return;
        GlStateManager.pushMatrix();
        GlStateManager.translate(offsetX, offsetY, offsetZ);
        GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
        if (rotateAngleZ != 0) GlStateManager.rotate(rotateAngleZ * (180F / (float) Math.PI), 0, 0, 1);
        if (rotateAngleY != 0) GlStateManager.rotate(rotateAngleY * (180F / (float) Math.PI), 0, 1, 0);
        if (rotateAngleX != 0) GlStateManager.rotate(rotateAngleX * (180F / (float) Math.PI), 1, 0, 0);
        if (cubeList != null) for (ModelBox b : cubeList) {
            PtModelBox t = (PtModelBox) b;
            // the overlay layers (hat, jacket, sleeves, trousers) are grown by delta; 1.12 keeps the box ungrown, so
            // without it they sat exactly on the skin under them and the two flickered through each other
            float g = t.tekkitpt$delta();
            EntityCapture.addModelBox(b.posX1 - g, b.posY1 - g, b.posZ1 - g, b.posX2 + g, b.posY2 + g, b.posZ2 + g, scale,
                    t.tekkitpt$u(), t.tekkitpt$v(), t.tekkitpt$dx(), t.tekkitpt$dy(), t.tekkitpt$dz(), t.tekkitpt$mirror(),
                    Math.round(textureWidth), Math.round(textureHeight));
        }
        if (childModels != null) for (ModelRenderer c : childModels) c.render(scale);
        GlStateManager.popMatrix();
    }
}
