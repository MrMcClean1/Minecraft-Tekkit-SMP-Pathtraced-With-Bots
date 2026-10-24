package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.VoxelWorld;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every block change Minecraft redraws (one block, a light update, a chunk from the server) re-reads those chunks. */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    @Inject(method = "markBlocksForUpdate", at = @At("HEAD"))
    private void tekkitpt$changed(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean updateImmediately, CallbackInfo ci) {
        VoxelWorld.markDirty(minX, minZ, maxX, maxZ);
    }
}
