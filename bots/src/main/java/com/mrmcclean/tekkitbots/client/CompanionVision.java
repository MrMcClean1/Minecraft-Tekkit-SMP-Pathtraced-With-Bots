package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.*;
import com.mrmcclean.tekkitbots.social.LocalModel;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.Vec3d;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;

/** Integrated client only. Reserve the single slot before queuing any capture or inference. */
public final class CompanionVision {
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final AtomicBoolean recording = new AtomicBoolean();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r,"Companion vision");
        t.setDaemon(true);
        return t;
    });
    private CompanionVision() {}

    /** Called on the integrated server. A file requests a recorded frame without inference. */
    public static void request(Bot b, File output) {
        Minecraft mc = Minecraft.getMinecraft();
        MinecraftServer server = b.entity.getServer();
        AtomicBoolean slot = output == null ? busy : recording;
        if (server == null || server.isDedicatedServer() || !slot.compareAndSet(false,true)) return;
        final net.minecraft.entity.player.EntityPlayerMP original = b.entity;
        final long start = System.nanoTime();
        final int dimension = b.dim();
        final Vec3d eye = b.entity.getPositionEyes(1), look = b.entity.getLookVec();
        final float yaw = b.entity.rotationYaw, pitch = b.entity.rotationPitch;
        mc.addScheduledTask(() -> {
            try {
                if (mc.getIntegratedServer() != server || mc.world == null || mc.world.provider.getDimension() != dimension) {
                    slot.set(false);
                    return;
                }
                EntityPlayer camera = mc.world.getPlayerEntityByUUID(b.uuid);
                if (camera == null || !net.minecraft.client.renderer.OpenGlHelper.isFramebufferEnabled()) { slot.set(false); return; }
                net.minecraft.entity.Entity playerView = mc.getRenderViewEntity();
                BufferedImage frame = BotEyeFrame.capture(mc,camera,eye,yaw,pitch);
                if (mc.getRenderViewEntity() != playerView) throw new IllegalStateException("Render view changed during bot capture");
                Executor executor = output == null ? worker : ForkJoinPool.commonPool();
                executor.execute(() -> {
                    try {
                        if (output != null) { ImageIO.write(frame,"png",output); return; }
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        ImageIO.write(frame,"png",bytes);
                        String result = LocalModel.describeImage(Base64.getEncoder().encodeToString(bytes.toByteArray()));
                        server.addScheduledTask(() -> {
                            boolean fresh = result != null &&
                                    System.nanoTime()-start < 2_000_000_000L && BotManager.INSTANCE.get(b.uuid) == b &&
                                    b.entity == original && original.isEntityAlive() && b.dim() == dimension && b.entity.getPositionEyes(1).squareDistanceTo(eye) < 1 &&
                                    b.entity.getLookVec().dotProduct(look) > 0.94 && LocalModel.ready();
                            if (fresh) {
                                b.visualObservation = result;
                                b.visualUntil = b.entity.world.getTotalWorldTime()+10;
                            }
                            if (com.mrmcclean.tekkitbots.test.BotTest.running()) TekkitBots.LOG.info(
                                    "Bot-eye inference {} {} ms {} {}", b.name, (System.nanoTime()-start)/1_000_000,
                                    fresh ? "accepted" : "discarded", result);
                        });
                    } catch (IOException ex) { TekkitBots.LOG.warn("Bot-eye frame failed",ex); }
                    finally { slot.set(false); }
                });
            } catch (RuntimeException ex) {
                slot.set(false);
                TekkitBots.LOG.warn("Bot-eye capture failed",ex);
            }
        });
    }
}
