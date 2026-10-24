package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.core.PtCore;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The window opens at the monitor's own resolution (2560 x 1440 on a 1440p screen), borderless, instead of the
 * launcher's 854 x 480: "fullscreen windowed". borderless=false in config/betapt.properties keeps the normal window.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow public int displayWidth;
    @Shadow public int displayHeight;
    @Shadow private boolean fullscreen;

    @Inject(method = "setInitialDisplayMode", at = @At("HEAD"))
    private void tekkitpt$screenSize(CallbackInfo ci) {
        if (!PtCore.borderless || fullscreen) return;
        DisplayMode d = Display.getDesktopDisplayMode();
        if (d == null || d.getWidth() < 640 || d.getHeight() < 480) return;
        displayWidth = d.getWidth();
        displayHeight = d.getHeight();
    }
}
