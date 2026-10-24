package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.render.VoxelWorld;
import net.minecraft.block.state.IBlockState;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A block changed in a client chunk, or a chunk arrived from the server: re-read it. Renderer notices alone
 * (RenderGlobalMixin) miss changes when a mod replaces the chunk renderer (Nothirium in Tekkit).
 */
@Mixin(Chunk.class)
public abstract class ChunkMixin {
    @Shadow public abstract net.minecraft.world.World getWorld();

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void tekkitpt$set(BlockPos pos, IBlockState state, CallbackInfoReturnable<IBlockState> cir) {
        if (cir.getReturnValue() != null && getWorld() != null && getWorld().isRemote) VoxelWorld.markDirty((Chunk) (Object) this);
    }

    @Inject(method = "read", at = @At("RETURN"))
    private void tekkitpt$read(PacketBuffer buf, int availableSections, boolean groundUpContinuous, CallbackInfo ci) {
        VoxelWorld.markDirty((Chunk) (Object) this);
    }
}
