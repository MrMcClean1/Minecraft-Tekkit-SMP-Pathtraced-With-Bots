package com.mrmcclean.betapt.client;

import com.mrmcclean.betapt.BetaPT;
import com.mrmcclean.betapt.config.BetaPTKeys;
import com.mrmcclean.betapt.config.PtSettings;
import com.mrmcclean.betapt.render.PathTracer;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

/** What the mixins call, and the keys (read once per client tick). */
public final class PtHooks {
    public static final PtHooks INSTANCE = new PtHooks();
    private boolean keysChecked;
    private String movedKeys;
    private PtHooks() {}

    /** True while the path tracer draws the world (the mixins skip Minecraft's sky and terrain then). */
    public static boolean active() {
        Minecraft mc = Minecraft.getMinecraft();
        return PathTracer.INSTANCE.active() && mc.world != null && mc.getRenderViewEntity() != null;
    }

    private static com.mrmcclean.betapt.render.Camera frameCam;

    /**
     * Camera matrices are set (EntityRenderer.setupCameraTransform): trace the world with exactly that camera, filling
     * the colour and depth buffers. Every bit of OpenGL state the tracer touches is put back, because 1.12 keeps its
     * own copy of it (GlStateManager) and carries on drawing entities, particles, clouds and the hand straight after.
     */
    public static void traceWorld(float partialTicks) {
        com.mrmcclean.betapt.compat.DistantHorizonsBridge.captureCamera(); // before anything else touches the matrices
        com.mrmcclean.betapt.compat.DistantHorizonsBridge.overrides(active());
        if (!active()) { frameCam = null; return; }
        Minecraft mc = Minecraft.getMinecraft();
        com.mrmcclean.betapt.render.PhotoMode.applyTime(mc); // photo mode's own time of day, held every frame
        com.mrmcclean.betapt.render.Camera cam = frameCam;
        frameCam = null;
        int fbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int arrayBuf = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int active = GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(GL11.GL_ALL_CLIENT_ATTRIB_BITS);
        try {
            PathTracer.INSTANCE.renderFrame(mc, partialTicks, cam);
        } catch (Throwable t) {
            BetaPT.LOGGER.error("Path tracer frame failed: back to Minecraft's renderer", t);
            PathTracer.INSTANCE.broken = true;
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
            GL20.glUseProgram(program);
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuf);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            org.lwjgl.opengl.GL13.glActiveTexture(active);
        }
    }

    /**
     * Before the trace: every mob and tile entity near you drawn once with nothing reaching the screen, so their
     * model boxes are recorded for the tracer (EntityCapture).
     */
    public static void dryPass(float partialTicks) {
        if (!active()) { frameCam = null; return; }
        Minecraft mc = Minecraft.getMinecraft();
        // Capture this frame's camera BEFORE dryPass so EntityCapture.setView() uses THIS frame's pose,
        // never last frame's (prevents 1-frame jitter on mobs, bots, chests, pipes and machines while moving).
        frameCam = com.mrmcclean.betapt.render.Camera.fromGl(mc.getRenderViewEntity(), partialTicks);
        if (!PathTracer.INSTANCE.tracesMobs()) return;
        com.mrmcclean.betapt.render.EntityCapture.begin();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        net.minecraft.client.renderer.GlStateManager.pushMatrix();
        net.minecraft.client.renderer.GlStateManager.colorMask(false, false, false, false);
        net.minecraft.client.renderer.GlStateManager.depthMask(false);
        try {
            com.mrmcclean.betapt.render.EntityCapture.renderDry(mc, partialTicks);
        } catch (Throwable t) {
            BetaPT.LOGGER.warn("Mob capture failed this frame: {}", t.toString());
        } finally {
            net.minecraft.client.renderer.GlStateManager.colorMask(true, true, true, true);
            net.minecraft.client.renderer.GlStateManager.depthMask(true);
            net.minecraft.client.renderer.GlStateManager.popMatrix();
            GL11.glPopAttrib();
            com.mrmcclean.betapt.render.EntityCapture.end();
        }
    }

    public static void frameStart() {
        com.mrmcclean.betapt.render.TimeLapse.beforeFrame(Minecraft.getMinecraft()); // a recording time-lapse sets the camera
        PathTracer.INSTANCE.beginFrame();
    }

    public static void frameEnd() {
        Minecraft mc = Minecraft.getMinecraft();
        com.mrmcclean.betapt.render.Quality.frame(mc);
        PathTracer.INSTANCE.endFrame();
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (!keysChecked && mc.gameSettings != null) {
            keysChecked = true;
            java.util.List<String> moved = BetaPTKeys.resolveClashes(mc.gameSettings);
            if (!moved.isEmpty()) movedKeys = "Path tracer keys moved (another mod uses them): " + String.join(", ", moved);
        }
        if (movedKeys != null && mc.ingameGUI != null && mc.world != null) {
            mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString(movedKeys));
            movedKeys = null;
        }
        // each dimension can have its own settings: put them on screen when the player changes dimension
        if (mc.world != null && mc.world.provider != null)
            PtSettings.onDimension(mc.world.provider.getDimension(), PtSettings.dimensionName(mc.world.provider), false);
        PathTracer pt = PathTracer.INSTANCE;
        while (BetaPTKeys.TOGGLE.isPressed()) pt.enabled = !pt.enabled;
        while (BetaPTKeys.VIEW.isPressed()) {
            PathTracer.View[] views = PathTracer.View.values();
            pt.view = views[(pt.view.ordinal() + 1) % views.length];
        }
        while (BetaPTKeys.DENOISER.isPressed()) pt.denoise = !pt.denoise;
        while (BetaPTKeys.KEYFRAME.isPressed()) {
            String m = com.mrmcclean.betapt.render.TimeLapse.enabled ? com.mrmcclean.betapt.render.TimeLapse.addKey(mc)
                    : "Time-lapse is off: Path Tracer > Effects... > Photo, time-lapse...";
            if (mc.ingameGUI != null) mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString(m));
        }
        while (BetaPTKeys.PHOTO.isPressed()) {
            if (!com.mrmcclean.betapt.render.PhotoMode.enabled) {
                if (mc.ingameGUI != null) mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString("Photo mode is off: Path Tracer > Effects... > Photo, time-lapse..."));
            } else if (active() && pt.pathView() && mc.currentScreen == null) mc.displayGuiScreen(new com.mrmcclean.betapt.gui.PhotoScreen());
        }
        while (BetaPTKeys.LOOK.isPressed()) {
            float r = Math.round(pt.realism * 4f) / 4f + 0.25f;
            pt.realism = r > 1.001f ? 0f : r;
            PtSettings.save();
        }
        while (BetaPTKeys.PRESET.isPressed()) {
            PathTracer.Preset p = pt.preset();
            PathTracer.Preset[] all = PathTracer.Preset.values();
            PathTracer.Preset next = p == null ? PathTracer.Preset.FAITHFUL : all[(p.ordinal() + 1) % all.length];
            pt.apply(next);
            PtSettings.save();
            if (mc.ingameGUI != null) {
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < all.length; i++) {
                    if (i > 0) list.append(", ");
                    list.append(all[i] == next ? "[" + all[i].label + "]" : all[i].label);
                }
                mc.ingameGUI.getChatGUI().printChatMessage(new TextComponentString("Path tracer preset: " + next.label
                        + (next == PathTracer.Preset.OFF ? " (Minecraft's renderer)" : "")
                        + " | Presets (F4): " + list));
            }
        }
    }
}
