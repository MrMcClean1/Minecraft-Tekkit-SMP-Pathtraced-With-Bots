package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.test.PackTest;
import net.minecraft.util.MouseHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A test in the background never grabs (hides and holds) the mouse, and the mouse never turns its camera. */
@Mixin(MouseHelper.class)
public abstract class MouseHelperMixin {
    @Shadow public int deltaX;
    @Shadow public int deltaY;

    @Inject(method = "grabMouseCursor", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$noGrab(CallbackInfo ci) {
        if (PackTest.background()) ci.cancel();
    }

    @Inject(method = "mouseXYChange", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$noTurn(CallbackInfo ci) {
        if (PackTest.background()) { deltaX = 0; deltaY = 0; ci.cancel(); }
    }
}
