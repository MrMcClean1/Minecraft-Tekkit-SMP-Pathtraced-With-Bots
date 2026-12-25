package com.mrmcclean.betapt.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentString;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * Aligned F5 third-person camera for 1.12.2 with F8 cycling across:
 *   0 = Behind-the-Back (Centered, 100% collinear with crosshair)
 *   1 = Shoulder Right (Aim-Converged onto live crosshair target)
 *   2 = Shoulder Left  (Aim-Converged onto live crosshair target)
 */
@Mixin(EntityRenderer.class)
public abstract class F5CameraAlignMixin {
    @Shadow private Minecraft mc;
    @Unique private static int tekkitpt$f5Style = 0; // 0=Centered (default), 1=Shoulder Right, 2=Shoulder Left
    @Unique private static boolean tekkitpt$f5Loaded = false;
    @Unique private static boolean tekkitpt$f8Held = false;
    @Unique private static double tekkitpt$smoothReach = 5.0;

    @Unique
    private static void tekkitpt$loadF5(Minecraft mc) {
        if (tekkitpt$f5Loaded) return;
        tekkitpt$f5Loaded = true;
        try {
            File f = new File(new File(mc.gameDir, "config"), "camera.properties");
            if (f.isFile()) {
                Properties p = new Properties();
                try (FileInputStream in = new FileInputStream(f)) { p.load(in); }
                tekkitpt$f5Style = Math.max(0, Math.min(2, Integer.parseInt(p.getProperty("f5Style", "0").trim())));
            }
        } catch (Throwable ignored) {}
    }

    @Unique
    private static void tekkitpt$saveF5(Minecraft mc) {
        try {
            File f = new File(new File(mc.gameDir, "config"), "camera.properties");
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            Properties p = new Properties();
            p.setProperty("f5Style", Integer.toString(tekkitpt$f5Style));
            try (FileOutputStream out = new FileOutputStream(f)) { p.store(out, "F5 Third-Person Camera Style (0=Centered, 1=Shoulder Right, 2=Shoulder Left; F8 cycles)"); }
        } catch (Throwable ignored) {}
    }

    @Inject(method = "orientCamera", at = @At("HEAD"))
    private void tekkitpt$pollF8(float partialTicks, CallbackInfo ci) {
        if (this.mc == null) return;
        tekkitpt$loadF5(this.mc);
        boolean f8 = this.mc.currentScreen == null && Keyboard.isKeyDown(Keyboard.KEY_F8);
        if (f8 && !tekkitpt$f8Held) {
            tekkitpt$f5Style = (tekkitpt$f5Style + 1) % 3;
            tekkitpt$saveF5(this.mc);
            String label = tekkitpt$f5Style == 0 ? "Centered (Aligned)"
                    : (tekkitpt$f5Style == 1 ? "Shoulder Right (Aligned)" : "Shoulder Left (Aligned)");
            if (this.mc.ingameGUI != null) this.mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString("[F5 Camera] " + label));
        }
        tekkitpt$f8Held = f8;
    }

    @Inject(method = "orientCamera", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 1, shift = At.Shift.AFTER))
    private void tekkitpt$applyAlignedShoulder(float partialTicks, CallbackInfo ci) {
        if (this.mc == null || this.mc.gameSettings == null || this.mc.gameSettings.thirdPersonView != 1) return;
        if (tekkitpt$f5Style == 0) return;
        Entity e = this.mc.getRenderViewEntity();
        if (e == null || this.mc.world == null) return;

        double sideSign = (tekkitpt$f5Style == 1) ? 1.0 : -1.0;
        double wantSide = sideSign * 0.55;
        float yaw = e.prevRotationYaw + (e.rotationYaw - e.prevRotationYaw) * partialTicks;
        float rad = (float) Math.PI / 180.0F;
        double rightX = -MathHelper.cos(yaw * rad);
        double rightZ = -MathHelper.sin(yaw * rad);
        double ex = e.prevPosX + (e.posX - e.prevPosX) * partialTicks;
        double ey = e.prevPosY + (e.posY - e.prevPosY) * partialTicks + e.getEyeHeight();
        double ez = e.prevPosZ + (e.posZ - e.prevPosZ) * partialTicks;

        double actualSide = wantSide;
        RayTraceResult sideHit = this.mc.world.rayTraceBlocks(
                new Vec3d(ex, ey, ez), new Vec3d(ex + rightX * wantSide, ey, ez + rightZ * wantSide));
        if (sideHit != null && sideHit.hitVec != null) {
            double sd = sideHit.hitVec.distanceTo(new Vec3d(ex, ey, ez));
            actualSide = sideSign * Math.max(0.0, sd - 0.18);
        }

        double targetDist = 5.5;
        RayTraceResult aim = this.mc.objectMouseOver;
        if (aim != null && aim.hitVec != null) {
            targetDist = Math.max(2.0, Math.min(16.0, aim.hitVec.distanceTo(new Vec3d(ex, ey, ez))));
        }
        tekkitpt$smoothReach += (targetDist - tekkitpt$smoothReach) * 0.25;
        float convergeYaw = (float) Math.toDegrees(Math.atan2(actualSide, 4.0 + tekkitpt$smoothReach));

        GlStateManager.rotate(-convergeYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.translate((float) (-actualSide), -0.10F, 0.0F);
    }
}
