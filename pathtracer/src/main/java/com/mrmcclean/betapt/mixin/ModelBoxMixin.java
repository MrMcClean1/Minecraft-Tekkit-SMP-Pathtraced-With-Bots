package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.api.PtModelBox;

import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps where each model box's skin sits on the texture (1.12 only keeps the finished quads). */
@Mixin(ModelBox.class)
public abstract class ModelBoxMixin implements PtModelBox {
    @Unique private int tekkitpt$u, tekkitpt$v, tekkitpt$dx, tekkitpt$dy, tekkitpt$dz;
    @Unique private boolean tekkitpt$mirror;
    @Unique private float tekkitpt$delta;

    @Inject(method = "<init>(Lnet/minecraft/client/model/ModelRenderer;IIFFFIIIFZ)V", at = @At("RETURN"))
    private void tekkitpt$init(ModelRenderer renderer, int texU, int texV, float x, float y, float z, int dx, int dy, int dz, float delta, boolean mirror, CallbackInfo ci) {
        tekkitpt$u = texU; tekkitpt$v = texV; tekkitpt$dx = dx; tekkitpt$dy = dy; tekkitpt$dz = dz; tekkitpt$mirror = mirror; tekkitpt$delta = delta;
    }

    @Override public int tekkitpt$u() { return tekkitpt$u; }
    @Override public int tekkitpt$v() { return tekkitpt$v; }
    @Override public int tekkitpt$dx() { return tekkitpt$dx; }
    @Override public int tekkitpt$dy() { return tekkitpt$dy; }
    @Override public int tekkitpt$dz() { return tekkitpt$dz; }
    @Override public boolean tekkitpt$mirror() { return tekkitpt$mirror; }
    @Override public float tekkitpt$delta() { return tekkitpt$delta; }
}
