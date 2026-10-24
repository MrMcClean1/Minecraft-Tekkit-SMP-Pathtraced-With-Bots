package com.mrmcclean.betapt.render;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/** 1.12 values Beta's code read directly but 1.12 keeps private (by reflection, names for dev and the real game). */
public final class Mc {
    private Mc() {}
    private static Field cloudTicks, fogR, fogG, fogB;
    private static boolean tried;

    private static void find() {
        if (tried) return;
        tried = true;
        try { cloudTicks = ReflectionHelper.findField(net.minecraft.client.renderer.RenderGlobal.class, "cloudTickCounter", "field_72773_u"); } catch (Throwable ignored) {}
        try {
            fogR = ReflectionHelper.findField(net.minecraft.client.renderer.EntityRenderer.class, "fogColorRed", "field_175080_Q");
            fogG = ReflectionHelper.findField(net.minecraft.client.renderer.EntityRenderer.class, "fogColorGreen", "field_175082_R");
            fogB = ReflectionHelper.findField(net.minecraft.client.renderer.EntityRenderer.class, "fogColorBlue", "field_175081_S");
        } catch (Throwable ignored) { fogR = null; }
    }

    /** RenderGlobal's cloud clock (ticks), which the clouds drift by. */
    public static int cloudTicks(Minecraft mc) {
        find();
        try { return cloudTicks != null ? cloudTicks.getInt(mc.renderGlobal) : (int) mc.world.getTotalWorldTime(); } catch (Throwable t) { return 0; }
    }

    /** This frame's fog colour as EntityRenderer worked it out (sky, view direction, rain, water), or the world's. */
    public static Vec3d fogColor(Minecraft mc, float tickDelta) {
        find();
        if (fogR != null) try { return new Vec3d(fogR.getFloat(mc.entityRenderer), fogG.getFloat(mc.entityRenderer), fogB.getFloat(mc.entityRenderer)); } catch (Throwable ignored) {}
        return mc.world.getFogColor(tickDelta);
    }

    /** The framebuffer Minecraft draws the world into (its own one unless Fast Render / no FBO). */
    public static int framebuffer() {
        Minecraft mc = Minecraft.getMinecraft();
        return net.minecraft.client.renderer.OpenGlHelper.isFramebufferEnabled() && mc.getFramebuffer() != null ? mc.getFramebuffer().framebufferObject : 0;
    }

    /** The GL texture of a resource (loaded on first use). */
    public static int texture(Minecraft mc, String path) {
        ResourceLocation r = new ResourceLocation(path);
        net.minecraft.client.renderer.texture.ITextureObject t = mc.getTextureManager().getTexture(r);
        if (t == null) { mc.getTextureManager().bindTexture(r); t = mc.getTextureManager().getTexture(r); }
        return t == null ? 0 : t.getGlTextureId();
    }
}
