package com.mrmcclean.betapt.mixin;

import com.mrmcclean.betapt.config.BetaPTKeys;
import com.mrmcclean.betapt.render.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentString;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Config-driven, pixel-aligned F5 third-person camera for 1.12.2.
 * Redirects the exact normal third-person GlStateManager.translate(0, 0, -d3) (ordinal 2) so
 * BOTH OpenGL and Path Tracing share the exact same GL_MODELVIEW_MATRIX using vanilla's live
 * wall-clipped distance (-z) and configurable shoulder/aim-convergence settings in config/camera.properties.
 */
@Mixin(EntityRenderer.class)
public abstract class F5CameraAlignMixin {
    @Shadow private Minecraft mc;
    @Unique private static double tekkitpt$smoothReach = -1.0;

    @Inject(method = "orientCamera", at = @At("HEAD"))
    private void tekkitpt$pollCameraKey(float partialTicks, CallbackInfo ci) {
        if (this.mc == null) return;
        Camera.ensureConfigLoaded(this.mc);
        if (tekkitpt$smoothReach < 0.0) tekkitpt$smoothReach = Camera.defaultAimDistance;

        while (BetaPTKeys.F5_STYLE.isPressed()) {
            Camera.cycleThirdPersonStyle();
            String label = Camera.thirdPersonStyle == 0 ? "Centered (Aligned)"
                    : (Camera.thirdPersonStyle == 1 ? "Shoulder Right (Aligned)" : "Shoulder Left (Aligned)");
            if (this.mc.ingameGUI != null) {
                this.mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString("[F5 Camera] " + label));
            }
        }
    }

    @Redirect(method = "orientCamera", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 2))
    private void tekkitpt$applyAlignedShoulder(float x, float y, float z, float partialTicks) {
        if (this.mc == null || this.mc.gameSettings == null || this.mc.gameSettings.thirdPersonView != 1) {
            GlStateManager.translate(x, y, z);
            return;
        }
        Camera.ensureConfigLoaded(this.mc);
        if (Camera.thirdPersonStyle == 0) {
            double camDist = Math.min(-z, Camera.centeredDistance);
            GlStateManager.translate(x, y, (float) (-camDist));
            return;
        }
        Entity e = this.mc.getRenderViewEntity();
        if (e == null || this.mc.world == null) {
            GlStateManager.translate(x, y, z);
            return;
        }

        double camDist = Math.min(-z, Camera.shoulderDistance);
        double sideSign = (Camera.thirdPersonStyle == 1) ? 1.0 : -1.0;
        double wantSide = sideSign * Camera.shoulderOffset;
        double wantLift = Camera.shoulderLiftY;
        double pad = Camera.wallClipPadding;

        float yaw = e.prevRotationYaw + (e.rotationYaw - e.prevRotationYaw) * partialTicks;
        float pitch = e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * partialTicks;
        float rad = (float) Math.PI / 180.0F;
        double sinY = MathHelper.sin(yaw * rad);
        double cosY = MathHelper.cos(yaw * rad);
        double sinP = MathHelper.sin(pitch * rad);
        double cosP = MathHelper.cos(pitch * rad);

        double backX = sinY * cosP;
        double backY = sinP;
        double backZ = -cosY * cosP;
        double rightX = -cosY;
        double rightZ = -sinY;
        double upX = -sinY * sinP;
        double upY = cosP;
        double upZ = cosY * sinP;

        double ex = e.prevPosX + (e.posX - e.prevPosX) * partialTicks;
        double ey = e.prevPosY + (e.posY - e.prevPosY) * partialTicks + e.getEyeHeight();
        double ez = e.prevPosZ + (e.posZ - e.prevPosZ) * partialTicks;

        double bx = ex + backX * camDist;
        double by = ey + backY * camDist;
        double bz = ez + backZ * camDist;
        double actualSide = wantSide;
        double actualLift = wantLift;
        if (Math.abs(wantSide) > 0.001 || Math.abs(wantLift) > 0.001) {
            Vec3d from = new Vec3d(bx, by, bz);
            Vec3d to = new Vec3d(bx + rightX * wantSide + upX * wantLift, by + upY * wantLift, bz + rightZ * wantSide + upZ * wantLift);
            RayTraceResult sideHit = this.mc.world.rayTraceBlocks(from, to);
            if (sideHit != null && sideHit.hitVec != null) {
                double fullLen = Math.sqrt(wantSide * wantSide + wantLift * wantLift);
                double sd = sideHit.hitVec.distanceTo(from);
                double frac = fullLen > 1e-4 ? Math.max(0.0, (sd - pad) / fullLen) : 0.0;
                actualSide = wantSide * frac;
                actualLift = wantLift * frac;
            }
        }

        float convergeYaw = 0.0F;
        float convergePitch = 0.0F;
        if (Camera.aimConvergenceEnabled && (Math.abs(actualSide) > 0.001 || Math.abs(actualLift) > 0.001)) {
            double targetDist = Camera.defaultAimDistance;
            RayTraceResult aim = this.mc.objectMouseOver;
            if (aim != null && aim.hitVec != null) {
                double d = aim.hitVec.distanceTo(new Vec3d(ex, ey, ez));
                targetDist = Math.max(Camera.minAimDistance, Math.min(Camera.maxAimDistance, d));
            }
            tekkitpt$smoothReach += (targetDist - tekkitpt$smoothReach) * Camera.aimConvergeSmoothing;
            double depth = camDist + tekkitpt$smoothReach;
            convergeYaw = (float) Math.toDegrees(Math.atan2(actualSide, depth));
            convergePitch = (float) Math.toDegrees(Math.atan2(actualLift, Math.hypot(actualSide, depth)));
        }

        // Apply convergence BEFORE eye-space translation so the live target sits dead-center on crosshair (+)
        if (Math.abs(convergePitch) > 0.001F) GlStateManager.rotate(convergePitch, 1.0F, 0.0F, 0.0F);
        if (Math.abs(convergeYaw) > 0.001F) GlStateManager.rotate(-convergeYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.translate((float) (-actualSide), (float) (-actualLift), (float) (-camDist));
    }
}
