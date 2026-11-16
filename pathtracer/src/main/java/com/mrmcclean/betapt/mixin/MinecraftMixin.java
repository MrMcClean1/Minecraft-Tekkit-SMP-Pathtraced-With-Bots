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
 * The window opens filling the screen (a normal window with its title bar, sized to the desktop minus the taskbar:
 * about 2544 x 1353 on a 1440p screen) instead of the launcher's 854 x 480. windowFit=false in
 * config/betapt.properties keeps the launcher's size; borderless=true makes it frameless at the full resolution.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow public int displayWidth;
    @Shadow public int displayHeight;
    @Shadow private boolean fullscreen;
    private static final boolean CLEANROOM = cleanroom();
    private static boolean cleanroom() {
        try { Class.forName("com.cleanroommc.common.CleanroomVersion", false, MinecraftMixin.class.getClassLoader()); return true; } catch (Throwable t) {}
        return System.getProperty("java.specification.version", "1.8").compareTo("9") >= 0 && !System.getProperty("java.specification.version").startsWith("1.");
    }

    /** Closing: Vulkan first, while the window and OpenGL are still there (see VkBridge.shutdown). */
    @Inject(method = "shutdownMinecraftApplet", at = @At("HEAD"))
    private void tekkitpt$shutdown(CallbackInfo ci) {
        com.mrmcclean.betapt.render.VkBridge.shutdown();
    }

    /** Frame Generation: the finished frame (world and GUI) goes out through Vulkan too, just before OpenGL's own swap. */
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void tekkitpt$present(CallbackInfo ci) {
        com.mrmcclean.betapt.render.VkBridge.presentFrame((Minecraft) (Object) this);
    }

    /** A test in the background: clicks and keys in the world are dropped (no block broken or placed, no key acted on). */
    @Inject(method = "runTickMouse", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$noMouse(CallbackInfo ci) {
        if (!com.mrmcclean.betapt.test.PackTest.background()) return;
        while (org.lwjgl.input.Mouse.next()) {}
        ci.cancel();
    }

    @Inject(method = "runTickKeyboard", at = @At("HEAD"), cancellable = true)
    private void tekkitpt$noKeys(CallbackInfo ci) {
        if (!com.mrmcclean.betapt.test.PackTest.background()) return;
        while (org.lwjgl.input.Keyboard.next()) {}
        ci.cancel();
    }

    @Inject(method = "setInitialDisplayMode", at = @At("HEAD"))
    private void tekkitpt$screenSize(CallbackInfo ci) {
        // a test armed for this launch keeps the launcher's small window: PackTest moves it to a corner behind the others
        if (!PtCore.windowFit || fullscreen || PtCore.testLaunch) return;
        // Cleanroom (Java 21+): its SDL window puts the title bar above y = 0 when placed by hand, hiding minimize and
        // maximize. There the window opens at the launcher size and Cleanroom's own WINDOW_START_MAXIMIZED fills the screen.
        if (CLEANROOM) return;
        DisplayMode d = Display.getDesktopDisplayMode();
        if (d == null || d.getWidth() < 640 || d.getHeight() < 480) return;
        int w = d.getWidth(), h = d.getHeight(), x = 0, y = 0;
        if (!PtCore.borderless) {
            try { // the screen minus the taskbar, then minus the window's frame (title bar 31, borders 8)
                java.awt.Rectangle work = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                if (work.width >= 640 && work.height >= 480 && work.width <= w && work.height <= h) { w = work.width; h = work.height; x = work.x; y = work.y; }
            } catch (Throwable ignored) {}
            w -= 16; h -= 39;
        }
        displayWidth = w;
        displayHeight = h;
        Display.setLocation(x, y);
    }
}
