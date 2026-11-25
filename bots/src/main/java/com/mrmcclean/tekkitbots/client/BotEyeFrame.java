package com.mrmcclean.tekkitbots.client;

import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.*;
import org.lwjgl.opengl.GL11;

import java.awt.image.BufferedImage;

/** A small independent raster pass for the test lane. Uses the loaded world's baked blocks and
 * entity models. No world renderer recursion, player input, view-entity swap or path tracer state. */
public final class BotEyeFrame {
    private BotEyeFrame() {}
    public static BufferedImage capture(Minecraft mc, EntityLivingBase bot, Vec3d eye, float yaw, float pitch) {
        final int width = 256, height = 192, radius = 12;
        BlockPos center = new BlockPos(eye);
        boolean shadows = mc.getRenderManager().isRenderShadow();
        int previousFramebuffer = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        int activeTexture = GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        int mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(GL11.GL_ALL_CLIENT_ATTRIB_BITS);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.matrixMode(GL11.GL_TEXTURE);
        GlStateManager.pushMatrix();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GL11.glFrustum(-0.08, 0.08, -0.06, 0.06, 0.08, 24);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        Framebuffer fb = null;
        try {
            fb = new Framebuffer(width, height, true);
            Vec3d sky = mc.world.getSkyColor(bot, 1);
            fb.setFramebufferColor((float)sky.x, (float)sky.y, (float)sky.z, 1);
            fb.framebufferClear();
            fb.bindFramebuffer(true);
            GlStateManager.loadIdentity();
            GlStateManager.rotate(pitch, 1, 0, 0);
            GlStateManager.rotate(yaw + 180, 0, 1, 0);
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.enableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableFog();
            GlStateManager.color(1, 1, 1, 1);
            mc.entityRenderer.enableLightmap();
            mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            Tessellator tess = Tessellator.getInstance();
            BufferBuilder buf = tess.getBuffer();
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
            buf.setTranslation(-eye.x, -eye.y, -eye.z);
            try {
                for (BlockPos pos : BlockPos.getAllInBoxMutable(center.add(-radius,-5,-radius), center.add(radius,5,radius))) {
                    if (!mc.world.isBlockLoaded(pos)) continue;
                    IBlockState state = mc.world.getBlockState(pos);
                    if (state.getRenderType() == net.minecraft.util.EnumBlockRenderType.MODEL) mc.getBlockRendererDispatcher().renderBlock(state,pos,mc.world,buf);
                }
            } finally {
                buf.setTranslation(0,0,0);
                tess.draw();
            }
            mc.getRenderManager().setRenderShadow(false);
            for (EntityLivingBase entity : mc.world.getEntitiesWithinAABB(EntityLivingBase.class,bot.getEntityBoundingBox().grow(radius))) {
                if (entity == bot || entity.isInvisible() || !entity.isEntityAlive()) continue;
                int light = entity.getBrightnessForRender();
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,light & 65535,light >> 16);
                mc.getRenderManager().renderEntity(entity,entity.posX-eye.x,entity.posY-eye.y,entity.posZ-eye.z,entity.rotationYaw,1,false);
            }
            return ScreenShotHelper.createScreenshot(width,height,fb);
        } finally {
            mc.getRenderManager().setRenderShadow(shadows);
            mc.entityRenderer.disableLightmap();
            if (fb != null) fb.deleteFramebuffer();
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.matrixMode(GL11.GL_TEXTURE);
            GlStateManager.popMatrix();
            GlStateManager.setActiveTexture(activeTexture);
            GlStateManager.matrixMode(mode);
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }
}
