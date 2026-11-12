package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.test.PackTest;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A test in the background: clicks and keys on a menu (the title screen, the test's own menu checks) are dropped. */
@Mixin(GuiScreen.class)
public abstract class GuiScreenMixin {
    @Inject(method = "handleInput", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$noInput(CallbackInfo ci) {
        if (!PackTest.background()) return;
        if (Mouse.isCreated()) while (Mouse.next()) {}
        if (Keyboard.isCreated()) while (Keyboard.next()) {}
        ci.cancel();
    }
}
