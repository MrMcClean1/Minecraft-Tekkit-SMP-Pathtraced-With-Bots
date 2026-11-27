package com.mrmcclean.betapt.render;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL43;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.GlStateManager;

/**
 * M6: mobs in the path-traced world.
 *
 * Every Beta mob is a handful of boxes (ModelPart): head, body, legs. Each frame, before the
 * path tracer runs, Beta's entity pass is run once "dry" (nothing drawn to the screen) and
 * ModelPartMixin reports each box as it would be drawn, together with OpenGL's current
 * transform, which already has the walk animation, body turn, creeper swell and so on baked
 * in. We turn that into a box floating in the world (centre, axes, size) plus where its skin
 * sits on the mob's texture, and the path tracer draws, lights and shadows those boxes like
 * the rest of the world. Beta's own drawing of the boxes is then switched off.
 *
 * Boxes are grouped per entity with a bounding box around each group, so a ray only looks
 * at a mob's parts if it passes near that mob at all.
 */
public final class EntityCapture {
    private EntityCapture() {}

    public static boolean active;               // true only during the dry capture pass
    public static boolean suppressModels;       // true during Beta's real entity pass: boxes are path traced instead
    private static final int MAX_ENTITIES = 1024, MAX_BOXES = 16384; // VkLive.MAX_MOB_BOXES must match
    private static final double MAX_DISTANCE = 160;
    /** Tile entities (chests, machines) are drawn again each frame to record them: only the ones near, and in front. */
    private static final double TE_DISTANCE = 48, MOB_DISTANCE = 96;
    /** Time the record pass took (for the Perf line). */
    public static long dryNanos; public static int dryFrames;

    // this frame's camera, set by PathTracer when it reads Beta's matrices
    private static final double[] viewRows = new double[9];  // rows of the view rotation R
    private static final double[] viewT = new double[3];
    private static double camX, camY, camZ;                   // camera entity position the matrices are relative to

    // collected boxes: centre (world), inverse axes (9), half size (3), albedo (3),
    // skin layer, texture offset u/v, mirror flag, box size in texels (packed)
    private static final double[][] boxes = new double[MAX_BOXES][];
    private static int boxCount;
    private static final int[] entFirst = new int[MAX_ENTITIES], entCount = new int[MAX_ENTITIES];
    private static int entityCount;
    private static boolean inEntity;
    // M8d: motion. Each mob is matched to itself last frame (by object identity; the hand is key -1),
    // and how far the middle of its boxes moved goes to the denoiser and FSR.
    private static final int[] entKey = new int[MAX_ENTITIES];
    private static int nextKey;
    private static java.util.HashMap<Integer, double[]> lastCentres = new java.util.HashMap<>();
    private static final float[] entMotion = new float[MAX_ENTITIES * 4];
    /** Entities that are block entities (engines): fixed in place, so they get no motion (see end()). */
    private static final boolean[] entBer = new boolean[MAX_ENTITIES];
    private static boolean nextBer;
    private static int motionCount, motionBuffer;
    private static final int[] lastBoxEntity = new int[MAX_BOXES];

    // finished list from the previous frame, ready to upload
    private static final double[][] readyBoxes = new double[MAX_BOXES][];
    private static int readyBoxCount, readyEntityCount;
    private static final int[] readyFirst = new int[MAX_ENTITIES], readyCount = new int[MAX_ENTITIES];

    private static final FloatBuffer mvBuf = BufferUtils.createFloatBuffer(16);
    private static final Map<Integer, float[]> albedoCache = new HashMap<>();
    private static int boxBuffer, entityBuffer;

    /** Called from Camera.fromGl with the view matrix it just read. */
    public static void setView(float[] m, double entX, double entY, double entZ) {
        viewRows[0] = m[0]; viewRows[1] = m[4]; viewRows[2] = m[8];
        viewRows[3] = m[1]; viewRows[4] = m[5]; viewRows[5] = m[9];
        viewRows[6] = m[2]; viewRows[7] = m[6]; viewRows[8] = m[10];
        viewT[0] = m[12]; viewT[1] = m[13]; viewT[2] = m[14];
        camX = entX; camY = entY; camZ = entZ;
    }

    /** Start of Beta's entity pass. */
    public static void begin() {
        skinFrame++;
        boxCount = 0;
        entityCount = 0;
        active = true;
    }

    /**
     * The dry pass (nothing reaches the screen, EntityRendererMixin): every mob and every tile entity near the camera
     * drawn through Minecraft's own renderers, so ModelRendererMixin records each model box with the transform it
     * would be drawn with (walk cycle, head turn, chest lid and all) and the texture bound for it. Off-screen ones
     * too: they can still cast a shadow into view.
     */
    public static void renderDry(net.minecraft.client.Minecraft mc, float partial) {
        if (!active || mc.world == null) return;
        net.minecraft.entity.Entity cam = mc.getRenderViewEntity();
        if (cam == null) return;
        double ox = cam.lastTickPosX + (cam.posX - cam.lastTickPosX) * partial, oy = cam.lastTickPosY + (cam.posY - cam.lastTickPosY) * partial,
                oz = cam.lastTickPosZ + (cam.posZ - cam.lastTickPosZ) * partial;
        net.minecraft.client.renderer.entity.RenderManager rm = mc.getRenderManager();
        rm.cacheActiveRenderInfo(mc.world, mc.fontRenderer, cam, mc.pointedEntity, mc.gameSettings, partial);
        rm.setRenderPosition(ox, oy, oz);
        net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher td = net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance;
        td.prepare(mc.world, mc.getTextureManager(), mc.fontRenderer, cam, mc.objectMouseOver, partial);
        net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.staticPlayerX = ox;
        net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.staticPlayerY = oy;
        net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.staticPlayerZ = oz;
        net.minecraft.client.renderer.RenderHelper.enableStandardItemLighting();
        // every model here is drawn relative to (ox, oy, oz): its boxes go back into the world from that same point.
        // From the camera's matrix position (read at another moment of the frame) a still chest, sign or engine moved by
        // the camera's motion between the two, a little every frame: the jiggle.
        // Still jiggled: the GL modelview here and the view read in Camera.fromGl are taken at different moments of the
        // frame (view bobbing, the turn since), so R^T(M q - t) left a small rotation error that grows with distance.
        // Draw from an identity view instead: then a box's world position is just (ox, oy, oz) + M q, whatever the camera.
        double keepX = camX, keepY = camY, keepZ = camZ;
        double[] keepRows = viewRows.clone(), keepT = viewT.clone();
        camX = ox; camY = oy; camZ = oz;
        for (int i = 0; i < 9; i++) viewRows[i] = (i % 4 == 0) ? 1 : 0;
        viewT[0] = viewT[1] = viewT[2] = 0;
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        long t0 = System.nanoTime();
        // EntityCulling (Meldexun) skips a tile entity's renderer when its own culling says it's hidden, and for a bed,
        // chest or sign its boxes come only from that renderer: it said "hidden" for beds in plain view (its culling
        // follows Minecraft's terrain pass, which the tracer replaces) and the bed vanished. Off for this pass.
        boolean cullWas = cullingOff();
        try { dryEntities(mc, cam, partial, ox, oy, oz, rm, td); } finally { cullingRestore(cullWas); }
        net.minecraft.client.renderer.RenderHelper.disableStandardItemLighting();
        camX = keepX; camY = keepY; camZ = keepZ;
        System.arraycopy(keepRows, 0, viewRows, 0, 9);
        System.arraycopy(keepT, 0, viewT, 0, 3);
        dryNanos += System.nanoTime() - t0; dryFrames++;
    }

    private static java.lang.reflect.Field cullEnabled;
    private static boolean cullLooked;
    /** EntityCulling's switch turned off; returns what it was (true also when it isn't installed: nothing to put back). */
    private static boolean cullingOff() {
        if (!cullLooked) {
            cullLooked = true;
            try { cullEnabled = Class.forName("meldexun.entityculling.config.EntityCullingConfig").getField("enabled"); } catch (Throwable ignored) {}
        }
        if (cullEnabled == null) return true;
        try { boolean was = cullEnabled.getBoolean(null); cullEnabled.setBoolean(null, false); return was; } catch (Throwable t) { return true; }
    }
    private static void cullingRestore(boolean was) {
        if (cullEnabled != null) try { cullEnabled.setBoolean(null, was); } catch (Throwable ignored) {}
    }

    private static void dryEntities(net.minecraft.client.Minecraft mc, net.minecraft.entity.Entity cam, float partial, double ox, double oy, double oz,
                                    net.minecraft.client.renderer.entity.RenderManager rm, net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher td) {
        boolean third = mc.gameSettings.thirdPersonView != 0;
        net.minecraft.util.math.Vec3d look = cam.getLook(partial);
        java.util.List<net.minecraft.entity.Entity> ents = new java.util.ArrayList<>(mc.world.loadedEntityList);
        ents.sort((a, b2) -> Double.compare(a.getDistanceSq(ox, oy, oz), b2.getDistanceSq(ox, oy, oz)));
        for (net.minecraft.entity.Entity e : ents) {
            if (e == cam && !third) continue; // you, in first person: your own model would sit in the camera
            double dx = e.posX - ox, dy = e.posY - oy, dz = e.posZ - oz;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > MOB_DISTANCE * MOB_DISTANCE || e.isInvisible()) continue;
            if (d2 > 24 * 24 && dx * look.x + dy * look.y + dz * look.z < 0) continue; // well behind you
            try { rm.renderEntityStatic(e, partial, false); } catch (Throwable ignored) { endEntity(); }
        }
        // nearest first, the ones in front of you before the ones behind: when a busy base (pipes, engines, tanks all
        // drawn by their own renderers) fills the lists, it's the far ones that go, not the chest at your feet
        java.util.List<net.minecraft.tileentity.TileEntity> tes = new java.util.ArrayList<>();
        java.util.Map<net.minecraft.tileentity.TileEntity, Double> rank = new java.util.IdentityHashMap<>();
        for (net.minecraft.tileentity.TileEntity te : new java.util.ArrayList<>(mc.world.loadedTileEntityList)) {
            if (te.isInvalid()) continue;
            double dx = te.getPos().getX() + 0.5 - ox, dy = te.getPos().getY() + 0.5 - oy, dz = te.getPos().getZ() + 0.5 - oz;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > TE_DISTANCE * TE_DISTANCE) continue;
            boolean behind = dx * look.x + dy * look.y + dz * look.z < 0;
            if (d2 > 12 * 12 && behind) continue; // behind you
            if (td.getRenderer(te) == null) continue;
            tes.add(te); rank.put(te, d2 + (behind && d2 > 9 ? 1e6 : 0));
        }
        tes.sort((a, b2) -> Double.compare(rank.get(a), rank.get(b2)));
        for (net.minecraft.tileentity.TileEntity te : tes) {
            if (entityCount >= MAX_ENTITIES || boxCount >= MAX_BOXES) { overflow++; break; }
            double dx = te.getPos().getX() + 0.5 - ox, dy = te.getPos().getY() + 0.5 - oy, dz = te.getPos().getZ() + 0.5 - oz;
            nextKey = System.identityHashCode(te);
            nextBer = true;
            beginEntity(dx, dy, dz);
            try { td.render(te, partial, -1); } catch (Throwable ignored) {}
            endEntity();
        }
        if (overflow > 0 && System.nanoTime() - overflowLogged > 60_000_000_000L) {
            overflowLogged = System.nanoTime();
            com.mrmcclean.betapt.BetaPT.LOGGER.info("Traced models full ({} of {} models, {} of {} boxes): the farthest weren't traced ({} frames so far)",
                    entityCount, MAX_ENTITIES, boxCount, MAX_BOXES, overflow);
        }
    }
    private static long overflow, overflowLogged;
    /** Frames where the model lists filled up (the farthest tile entities left out), for the pack test. */
    public static long overflowFrames() { return overflow; }

    /** End of Beta's entity pass: hand the list to the next frame. */
    public static void end() {
        active = false;
        java.util.HashMap<Integer, double[]> centres = new java.util.HashMap<>();
        for (int e = 0; e < entityCount; e++) {
            double cx = 0, cy = 0, cz = 0;
            int n = 0;
            for (int k = entFirst[e]; k < entFirst[e] + entCount[e]; k++) {
                if (boxes[k][18] < -1.5) continue; // flash overlays repeat a box
                cx += boxes[k][0]; cy += boxes[k][1]; cz += boxes[k][2]; n++;
            }
            if (n > 0) { cx /= n; cy /= n; cz /= n; }
            double[] was = entKey[e] != 0 ? lastCentres.get(entKey[e]) : null;
            // An engine stays where it is; only its piston moves. The boxes' average position follows the piston, and as the
            // whole engine's motion it made the still parts reproject from the wrong place and shimmer. No motion for them.
            boolean ok = !entBer[e] && was != null && Math.abs(was[0] - cx) + Math.abs(was[1] - cy) + Math.abs(was[2] - cz) < 4; // not a teleport
            entMotion[e * 4] = ok ? (float) (cx - was[0]) : 0f;
            entMotion[e * 4 + 1] = ok ? (float) (cy - was[1]) : 0f;
            entMotion[e * 4 + 2] = ok ? (float) (cz - was[2]) : 0f;
            if (entKey[e] != 0) centres.put(entKey[e], new double[]{cx, cy, cz});
        }
        lastCentres = centres;
        java.util.HashMap<Integer, Integer> per = new java.util.HashMap<>();
        for (int e = 0; e < entityCount; e++) if (entKey[e] != 0) per.merge(entKey[e], entCount[e], Integer::sum);
        lastPerEntity = per;
        motionCount = entityCount;
        for (int i = 0; i < boxCount; i++) readyBoxes[i] = boxes[i];
        readyBoxCount = boxCount;
        System.arraycopy(entFirst, 0, readyFirst, 0, entityCount);
        System.arraycopy(entCount, 0, readyCount, 0, entityCount);
        readyEntityCount = entityCount;
        readyHand = 0;
        for (int e = 0; e < entityCount; e++) if (entKey[e] == -1) readyHand = e + 1;
    }

    private static int readyHand;
    /** 1 + the first-person hand's index among the mobs handed to the tracer (upload), or 0 when it isn't traced. */
    public static int handEntity() { return readyHand; }

    private static boolean hurtFlash;
    private static float entityBrightness = 1f;
    private static final FloatBuffer colorBuf = BufferUtils.createFloatBuffer(16);

    /**
     * Start of one mob (RenderManager.renderEntity). 1.12 lights mobs with the lightmap, so the drawing colour is
     * the mob's own tint (dyed wool, the red hurt flash), kept as it is.
     */
    public static void beginEntity(net.minecraft.entity.Entity entity, float tickDelta, double x, double y, double z) {
        entityBrightness = 1f;
        nextKey = entity == null ? 0 : System.identityHashCode(entity);
        pendingItem = entity instanceof net.minecraft.entity.item.EntityItem || entity instanceof net.minecraft.entity.item.EntityItemFrame;
        beginEntity(x, y, z);
        if (entity instanceof net.minecraft.entity.EntityLivingBase) {
            net.minecraft.entity.EntityLivingBase living = (net.minecraft.entity.EntityLivingBase) entity;
            hurtFlash = living.hurtTime > 0 || living.deathTime > 0;
        }
    }

    public static void beginEntity(double x, double y, double z) {
        inEntity = false;
        hurtFlash = false;
        itemEntity = pendingItem; pendingItem = false; // tile entities come straight here: not items
        boolean ber = nextBer;
        nextBer = false;
        if (!active || entityCount >= MAX_ENTITIES) return;
        // x, y, z are relative to the camera; skip far-away mobs
        if (x * x + y * y + z * z > MAX_DISTANCE * MAX_DISTANCE) return;
        entFirst[entityCount] = boxCount;
        entCount[entityCount] = 0;
        entKey[entityCount] = nextKey;
        entBer[entityCount] = ber;
        nextKey = 0;
        inEntity = true;
    }

    public static void endEntity() {
        if (!inEntity) return;
        inEntity = false;
        if (entCount[entityCount] > 0) entityCount++;
    }

    /**
     * One model box being drawn. (x0..x1 etc.) is the box in model units, scale is Beta's
     * 1/16, pivot and angles are the part's own, exactly as ModelPart.render applies them.
     */
    public static void addPart(float x0, float y0, float z0, float x1, float y1, float z1, float scale,
                               float px, float py, float pz, float pitch, float yaw, float roll,
                               int texU, int texV, int sx, int sy, int sz, boolean mirror) {
        addPart(x0, y0, z0, x1, y1, z1, scale, px, py, pz, pitch, yaw, roll, texU, texV, sx, sy, sz, mirror, 32);
    }

    /** As above, for a model whose texture coordinates run over texHeight rows (32 in Beta; 64 for MojangFix's
     *  player model, made for today's 64 x 64 skins). */
    public static void addPart(float x0, float y0, float z0, float x1, float y1, float z1, float scale,
                               float px, float py, float pz, float pitch, float yaw, float roll,
                               int texU, int texV, int sx, int sy, int sz, boolean mirror, int texHeight) {
        if (!inEntity || boxCount >= MAX_BOXES) return;
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf);
        double[] m = new double[16];
        for (int i = 0; i < 16; i++) m[i] = mvBuf.get(i);
        // M = MV * T(pivot * scale) * Rz(roll) * Ry(yaw) * Rx(pitch) * S(scale), same order as ModelPart.render
        m = mul(m, translate(px * scale, py * scale, pz * scale));
        if (roll != 0) m = mul(m, rotZ(roll));
        if (yaw != 0) m = mul(m, rotY(yaw));
        if (pitch != 0) m = mul(m, rotX(pitch));
        m = mul(m, scaleM(scale));
        addBox(m, x0, y0, z0, x1, y1, z1, texU, texV, sx, sy, sz, mirror, -1, texHeight);
    }

    /**
     * One 1.12 model box (ModelRendererMixin), the modelview already at the part's own place and turn: the box in
     * model units times scale. texW/texH: the model's texture size its coordinates use (only 64-wide skins map onto
     * a skin layer; other sizes are drawn in the texture's average colour).
     */
    public static void addModelBox(float x0, float y0, float z0, float x1, float y1, float z1, float scale,
                                   int texU, int texV, int sx, int sy, int sz, boolean mirror, int texW, int texH) {
        if (!inEntity || boxCount >= MAX_BOXES) return;
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf);
        double[] m = new double[16];
        for (int i = 0; i < 16; i++) m[i] = mvBuf.get(i);
        m = mul(m, scaleM(scale));
        addBox(m, x0, y0, z0, x1, y1, z1, texU, texV, sx, sy, sz, mirror, texW == 64 ? -1 : -4, texH);
    }

    /** One box given the matrix from its own units to eye space (as OpenGL's modelview); layerOverride >= 0 forces a skin layer. */
    private static void addBox(double[] m, double x0, double y0, double z0, double x1, double y1, double z1,
                               int texU, int texV, int sx, int sy, int sz, boolean mirror, int layerOverride) {
        addBox(m, x0, y0, z0, x1, y1, z1, texU, texV, sx, sy, sz, mirror, layerOverride, 0);
    }

    /** texHeight: the rows the model's texture coordinates run over (0: they're the layer's own rows). */
    private static void addBox(double[] m, double x0, double y0, double z0, double x1, double y1, double z1,
                               int texU, int texV, int sx, int sy, int sz, boolean mirror, int layerOverride, int texHeight) {
        // into the world: worldRel = R^T (M q - t); A = R^T * M3 maps box directions into the world
        double[] a = new double[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
            double s = 0;
            for (int k = 0; k < 3; k++) s += viewRows[k * 3 + r] * m[c * 4 + k];
            a[r * 3 + c] = s;
        }
        double cx = (x0 + x1) * 0.5, cy = (y0 + y1) * 0.5, cz = (z0 + z1) * 0.5;
        double[] mc = new double[3];
        for (int k = 0; k < 3; k++) mc[k] = m[k] * cx + m[4 + k] * cy + m[8 + k] * cz + m[12 + k] - viewT[k];
        double wx = camX, wy = camY, wz = camZ;
        for (int k = 0; k < 3; k++) {
            wx += viewRows[k * 3] * mc[k];
            wy += viewRows[k * 3 + 1] * mc[k];
            wz += viewRows[k * 3 + 2] * mc[k];
        }
        double[] inv = invert3(a);
        if (inv == null) return;
        // the drawing colour, with Beta's lighting divided back out (dyed wool, hurt flash, creeper flash)
        GL11.glGetFloat(GL11.GL_CURRENT_COLOR, colorBuf);
        double tr = Math.min(1.0, colorBuf.get(0) / entityBrightness), tg = Math.min(1.0, colorBuf.get(1) / entityBrightness),
                tb = Math.min(1.0, colorBuf.get(2) / entityBrightness), alpha = colorBuf.get(3);
        tr = Math.pow(tr, 2.2); tg = Math.pow(tg, 2.2); tb = Math.pow(tb, 2.2);
        boolean textured = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        double layer = -1, cr, cg, cb;
        if (layerOverride >= 0) {
            layer = layerOverride; cr = 1; cg = 1; cb = 1;
        } else if (layerOverride == -4 && textured && texHeight > 0 && (layer = skinLayerOfBoundTexture()) >= 0) {
            // a texture laid out for another width (a double chest's 128 x 64): it's scaled into a 64-wide layer, so its
            // u and v both shrink by the same amount
            cr = tr; cg = tg; cb = tb;
        } else if ((layerOverride == -3 || layerOverride == -4) && textured) { // a texture laid out for another size: its average colour
            float[] alb = albedoOfBoundTexture();
            layer = -1; cr = alb[0] * tr; cg = alb[1] * tg; cb = alb[2] * tb;
        } else if (!textured) {
            // an untextured overlay drawn over the mob (red hurt flash, white creeper flash): a tint, not a box of its own
            layer = -2; cr = tr; cg = tg; cb = tb;
        } else {
            layer = skinLayerOfBoundTexture();
            if (layer < 0) {
                float[] alb = albedoOfBoundTexture();
                cr = alb[0] * tr; cg = alb[1] * tg; cb = alb[2] * tb;
            } else {
                cr = tr; cg = tg; cb = tb; // multiplies the skin's own colours
            }
        }
        // texture rows to layer rows: the texture fills the layer's width and as many rows as its shape gives
        // (32 for a 64 x 32 mob skin, 64 for a 64 x 64 player skin); a model's v runs over texHeight rows of it.
        // Carried in the mirror slot: its size, negative for a mirrored part.
        double vScale = layer >= 0 && texHeight > 0 && layerOverride == -1 ? (double) skinRows[(int) layer] / texHeight : 1;
        // over 8: u and v both scaled by (value - 8)
        if (layer >= 0 && layerOverride == -4) vScale = 8 + (double) skinRows[(int) layer] / texHeight;
        boxes[boxCount++] = new double[]{wx, wy, wz, inv[0], inv[1], inv[2], inv[3], inv[4], inv[5], inv[6], inv[7], inv[8],
                Math.abs(x1 - x0) * 0.5, Math.abs(y1 - y0) * 0.5, Math.abs(z1 - z0) * 0.5, cr, cg, cb,
                layer, texU, texV, mirror ? -vScale : vScale, sx + sy * 256 + sz * 65536, alpha};
        entCount[entityCount]++;
        if (hurtFlash && layer != -2 && boxCount < MAX_BOXES) {
            double[] flash = boxes[boxCount - 1].clone();
            flash[15] = 1; flash[16] = 0; flash[17] = 0;
            flash[18] = -2; flash[23] = 0.3;
            boxes[boxCount++] = flash;
            entCount[entityCount]++;
        }
    }

    /**
     * Upload last frame's boxes, positioned relative to this frame's camera block.
     * Box buffer: 6 vec4 per box (centre + half x, inverse axes rows + half y/z, albedo + skin
     * layer, texture u/v + mirror + packed size).
     * Entity buffer: 2 vec4 per entity (bounding box min + first box, max + box count).
     */
    public static int upload(int camBlockX, int camBlockY, int camBlockZ) {
        if (boxBuffer == 0) { boxBuffer = GL15.glGenBuffers(); entityBuffer = GL15.glGenBuffers(); }
        // the same direct buffers every frame (new ones each frame were garbage the GC had to chase)
        FloatBuffer b = upB = room(upB, Math.max(1, readyBoxCount) * 24);
        FloatBuffer e = upE = room(upE, Math.max(1, readyEntityCount) * 8);
        if (lastBoxes.length < readyBoxCount * 24) lastBoxes = new float[Math.max(readyBoxCount, 64) * 24 * 2];
        for (int i = 0; i < readyBoxCount; i++) {
            double[] x = readyBoxes[i];
            b.put((float) (x[0] - camBlockX)).put((float) (x[1] - camBlockY)).put((float) (x[2] - camBlockZ)).put((float) x[12]);
            b.put((float) x[3]).put((float) x[4]).put((float) x[5]).put((float) x[13]);
            b.put((float) x[6]).put((float) x[7]).put((float) x[8]).put((float) x[14]);
            b.put((float) x[9]).put((float) x[10]).put((float) x[11]).put((float) x[23]); // .w: overlay opacity
            b.put((float) x[15]).put((float) x[16]).put((float) x[17]).put((float) x[18]);
            b.put((float) x[19]).put((float) x[20]).put((float) x[21]).put((float) x[22]);
        }
        for (int i = 0; i < readyEntityCount; i++) {
            double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
            for (int k = readyFirst[i]; k < readyFirst[i] + readyCount[i]; k++) {
                double[] x = readyBoxes[k];
                // a box's reach along each world axis: |A| * half size, where A is the inverse of the stored inverse
                double r = Math.sqrt(x[12] * x[12] + x[13] * x[13] + x[14] * x[14]) / minScale(x);
                for (int c = 0; c < 3; c++) { lo[c] = Math.min(lo[c], x[c] - r); hi[c] = Math.max(hi[c], x[c] + r); }
            }
            e.put((float) (lo[0] - camBlockX)).put((float) (lo[1] - camBlockY)).put((float) (lo[2] - camBlockZ)).put(readyFirst[i]);
            e.put((float) (hi[0] - camBlockX)).put((float) (hi[1] - camBlockY)).put((float) (hi[2] - camBlockZ)).put(readyCount[i]);
        }
        b.flip();
        b.get(lastBoxes, 0, readyBoxCount * 24);
        for (int i = 0; i < readyEntityCount; i++)
            for (int k = readyFirst[i]; k < readyFirst[i] + readyCount[i]; k++) lastBoxEntity[k] = i;
        if (motionBuffer == 0) motionBuffer = GL15.glGenBuffers();
        FloatBuffer mb = upM = room(upM, Math.max(1, motionCount) * 4);
        mb.put(entMotion, 0, Math.max(1, motionCount) * 4).flip();
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, motionBuffer);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, mb, GL15.GL_STREAM_DRAW);
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        lastBoxCount = readyBoxCount;
        b.rewind();
        e.flip();
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, boxBuffer);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, b, GL15.GL_STREAM_DRAW);
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, entityBuffer);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, e, GL15.GL_STREAM_DRAW);
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        return readyEntityCount;
    }

    public static int boxBuffer() { return boxBuffer; }

    private static FloatBuffer upB, upE, upM;
    /** A reusable direct buffer with room for n floats, cleared and limited to n. */
    private static FloatBuffer room(FloatBuffer f, int n) {
        if (f == null || f.capacity() < n) f = BufferUtils.createFloatBuffer(Math.max(n, 256) * 3 / 2);
        f.clear(); f.limit(n);
        return f;
    }

    // M8c: the same boxes for the Vulkan tracer (24 floats each, as in the box buffer)
    private static float[] lastBoxes = new float[64 * 24];
    private static int lastBoxCount;
    public static float[] lastBoxes() { return lastBoxes; }
    public static int lastUploadedCount() { return lastBoxCount; }
    private static java.util.Map<Integer, Integer> lastPerEntity = new java.util.HashMap<>();
    /** How many model boxes this entity gave the tracer in the last frame (0: not traced, Beta drew it). */
    public static int boxesFor(Object e) { return e == null ? 0 : lastPerEntity.getOrDefault(System.identityHashCode(e), 0); }
    public static int skinCount() { return skinCount; }
    /** Per box: which mob it belongs to (index into this frame's mob list), for the Vulkan tracer's motion. */
    public static int[] lastBoxEntity() { return lastBoxEntity; }
    /** How far each mob moved since last frame (vec4 per mob), and how many. */
    public static int motionBuffer() { return motionBuffer; }
    public static int motionCount() { return motionCount; }
    /** Goes up whenever a skin layer changes (new mob skin, different held item). */
    public static int skinVersion() { return skinVersion; }
    private static int skinVersion;

    private static final java.util.BitSet dirtySkins = new java.util.BitSet();
    private static int[] cachedSkins = new int[0];
    private static java.nio.ByteBuffer skinReadback;

    /** Keep the CPU mirror across Vulkan restarts. Only changed GL layers need a readback. */
    public static int[] skinPixels() {
        int layers = heldLayerUsed ? skinCap : skinCount;
        int pixels = SKIN_W * SKIN_H;
        if (cachedSkins.length < layers * pixels)
            cachedSkins = java.util.Arrays.copyOf(cachedSkins, layers * pixels);
        for (int first = dirtySkins.nextSetBit(0); first >= 0; first = dirtySkins.nextSetBit(first)) {
            int end = dirtySkins.nextClearBit(first);
            int bytes = (end - first) * pixels * 4;
            if (skinReadback == null || skinReadback.capacity() < bytes)
                skinReadback = BufferUtils.createByteBuffer(bytes);
            skinReadback.clear();
            skinReadback.limit(bytes);
            GlSafe.pack(1);
            org.lwjgl.opengl.GL45.glGetTextureSubImage(skinArray, 0, 0, 0, first, SKIN_W, SKIN_H,
                    end - first, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, skinReadback);
            for (int i = 0; i < bytes; i += 4)
                cachedSkins[first * pixels + i / 4] = (skinReadback.get(i + 3) & 255) << 24
                        | (skinReadback.get(i) & 255) << 16 | (skinReadback.get(i + 1) & 255) << 8
                        | (skinReadback.get(i + 2) & 255);
            dirtySkins.clear(first, end);
        }
        return cachedSkins;
    }
    public static int skinArray() { return skinArray; }

    // ---- skins: every mob texture copied into one texture array the tracer can read ----
    // 64 x 64 layers: Beta's 64 x 32 mob skins fill the top half, today's 64 x 64 player skins (MojangFix) all of it
    /**
     * Room for mob textures: one 64 x 64 layer each in a texture array made once (16 KB a layer, so 1024 of them is
     * 16 MB of video memory). The array's size is fixed when it's made, which is why there's a limit at all; 1024
     * (or the most the graphics card allows) is far more than even Tekkit's mobs, armour and overlays need, and
     * when they do run out the layer unused longest is reused. VkLive.MAX_SKINS must match.
     */
    private static final int SKIN_W = 64, SKIN_H = 64, MAX_SKINS = 1024;
    private static int skinCap = MAX_SKINS;
    // which texture each layer holds and the frame it was last drawn with: when all layers are taken, the one unused
    // longest goes to the new texture (Tekkit has hundreds of mob, armour and overlay textures)
    private static final int[] layerTex = new int[MAX_SKINS], layerLastUse = new int[MAX_SKINS];
    private static int skinFrame;
    private static int skinArray, skinCount;
    private static final Map<Integer, Integer> skinLayers = new HashMap<>(); // GL texture -> layer (-1: not a skin)
    private static final int[] skinRows = new int[MAX_SKINS];              // rows of its layer each texture fills
    private static final java.util.ArrayDeque<Integer> freeLayers = new java.util.ArrayDeque<>();

    /**
     * Beta deleted a texture or loaded a new picture into it (a player's skin arriving, a texture pack change, a
     * player leaving): its layer is copied again next time, or freed, as the texture's number can come back for
     * something else.
     */
    public static void forgetTexture(int tex) {
        Integer layer = skinLayers.remove(tex);
        albedoCache.remove(tex);
        texPixels.remove(tex);
        skipTexture.remove(tex);
        if (layer != null && layer >= 0) freeLayers.add(layer);
    }

    /** Layer of the texture Beta has bound right now (copied in the first time), or -1 if it isn't a 64 x 32 skin. */
    private static void ensureSkinArray() {
        if (skinArray != 0) return;
            skinArray = GL11.glGenTextures();
            int bound = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_TEXTURE_BINDING_2D_ARRAY);
            GL11.glBindTexture(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, skinArray);
            skinCap = Math.max(64, Math.min(MAX_SKINS, GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_MAX_ARRAY_TEXTURE_LAYERS)));
            org.lwjgl.opengl.GL42.glTexStorage3D(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, 1, GL11.GL_RGBA8, SKIN_W, SKIN_H, skinCap);
            GL11.glTexParameteri(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glBindTexture(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, bound);
    }

    private static int skinLayerOfBoundTexture() {
        int tex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        Integer known = skinLayers.get(tex);
        if (known != null) { if (known >= 0) layerLastUse[known] = skinFrame; return known; }
        int layer = -1;
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        // any size: Beta maps a model's texture coordinates onto the whole texture, so a bigger one (an HD pack, the
        // Aether's whale) is the same layout scaled up, and copySkin scales it back down to a layer
        boolean skinShaped = w > 0 && h > 0 && w <= 1024 && h <= 1024 && h * 4 >= w;
        if (skinShaped && freeLayers.isEmpty() && skinCount >= skinCap - 1) {
            // all taken: reuse the layer unused longest, if it hasn't been drawn for a second or so
            int old = -1;
            for (int i = 0; i < skinCap - 1; i++) if (skinFrame - layerLastUse[i] > 30 && (old < 0 || layerLastUse[i] < layerLastUse[old])) old = i;
            if (old < 0) return -1; // every layer is on screen right now: flat colour this frame, tried again next
            skinLayers.remove(layerTex[old]);
            freeLayers.add(old);
        }
        if (skinShaped && (!freeLayers.isEmpty() || skinCount < skinCap - 1)) { // the last layer is the held item's
            ensureSkinArray();
            layer = !freeLayers.isEmpty() ? freeLayers.poll() : skinCount++;
            layerTex[layer] = tex; layerLastUse[layer] = skinFrame;
            skinVersion++;
            skinRows[layer] = Math.max(1, Math.min(SKIN_H, Math.round(SKIN_W * (float) h / w)));
            copySkin(tex, layer, skinRows[layer]);
            dirtySkins.set(layer);
        }
        skinLayers.put(tex, layer);
        return layer;
    }
    private static int skinReadFbo, skinDrawFbo;

    /** Skin texture -> array layer with a framebuffer blit (works whatever internal format the skin was loaded with). */
    private static void copySkin(int tex, int layer, int rows) {
        if (skinReadFbo == 0) { skinReadFbo = org.lwjgl.opengl.GL30.glGenFramebuffers(); skinDrawFbo = org.lwjgl.opengl.GL30.glGenFramebuffers(); }
        int prevRead = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, skinReadFbo);
        org.lwjgl.opengl.GL30.glFramebufferTexture2D(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, skinDrawFbo);
        org.lwjgl.opengl.GL30.glFramebufferTextureLayer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0, skinArray, 0, layer);
        // the whole texture, scaled to a skin layer: HD packs and mods with bigger mob textures (the Aether's whale)
        // keep the same layout at a higher resolution
        int[] size = {org.lwjgl.opengl.GL45.glGetTextureLevelParameteri(tex, 0, GL11.GL_TEXTURE_WIDTH),
                org.lwjgl.opengl.GL45.glGetTextureLevelParameteri(tex, 0, GL11.GL_TEXTURE_HEIGHT)};
        int sw = size[0] > 0 ? size[0] : SKIN_W, sh = size[1] > 0 ? size[1] : rows;
        // a reused layer may still hold an old skin below this one: clear it first
        org.lwjgl.opengl.GL30.glClearBuffer(GL11.GL_COLOR, 0, (java.nio.FloatBuffer) BufferUtils.createFloatBuffer(4).put(new float[]{0, 0, 0, 0}).flip());
        org.lwjgl.opengl.GL30.glBlitFramebuffer(0, 0, sw, sh, 0, 0, SKIN_W, rows, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, prevRead);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
    }

    public static int entityBuffer() { return entityBuffer; }

    // ---- M8d: the first-person hand and held item as traced boxes ----
    /** True while the hand is being captured (HeldItemRendererMixin hands the held item over instead of drawing it). */
    public static boolean capturingHand;
    private static final double[] savedViewT = new double[3];
    private static double savedCamX, savedCamY, savedCamZ;

    /** The hand is drawn in eye space (modelview starts at identity): place it at the eye, same view rotation. */
    public static void beginHand() {
        if (!active) return;
        double ex = camX, ey = camY, ez = camZ;
        for (int k = 0; k < 3; k++) { // eye = camera entity - R^T t
            ex -= viewRows[k * 3] * viewT[k]; ey -= viewRows[k * 3 + 1] * viewT[k]; ez -= viewRows[k * 3 + 2] * viewT[k];
        }
        System.arraycopy(viewT, 0, savedViewT, 0, 3);
        savedCamX = camX; savedCamY = camY; savedCamZ = camZ;
        viewT[0] = viewT[1] = viewT[2] = 0;
        camX = ex; camY = ey; camZ = ez;
        entityBrightness = 1f;
        nextKey = -1; // the hand: always the same "mob"
        beginEntity(0, 0, 0);
        capturingHand = true;
    }

    public static void endHand() {
        if (!capturingHand) return;
        capturingHand = false;
        endEntity();
        System.arraycopy(savedViewT, 0, viewT, 0, 3);
        camX = savedCamX; camY = savedCamY; camZ = savedCamZ;
    }

    private static boolean heldLayerUsed;
    /** The entity being recorded is a dropped item or an item frame: its item drawn texel by texel. */
    private static boolean itemEntity, pendingItem;

    /** The block an item places, or null. */
    public static net.minecraft.block.Block heldBlock(int itemId) {
        net.minecraft.item.Item it = net.minecraft.item.Item.getItemById(itemId);
        net.minecraft.block.Block b = it == null ? null : net.minecraft.block.Block.getBlockFromItem(it);
        return b == net.minecraft.init.Blocks.AIR ? null : b;
    }

    public static int lastBoxCount() { return readyBoxCount; }

    /** Smallest stretch of the inverse axes, i.e. 1 / largest world size per local unit (for a safe bounding box). */
    private static double minScale(double[] x) {
        double s = Double.MAX_VALUE;
        for (int r = 0; r < 3; r++) {
            double l = Math.sqrt(x[3 + r * 3] * x[3 + r * 3] + x[4 + r * 3] * x[4 + r * 3] + x[5 + r * 3] * x[5 + r * 3]);
            s = Math.min(s, l);
        }
        return Math.max(s, 1e-6);
    }

    /** Average colour of the mob's skin (linear light), worked out once per texture. */

    // ---- quads drawn through the Tessellator (TessellatorMixin) ----

    private static final int MAX_QUADS_PER_DRAW = 192;
    private static final Map<Integer, Boolean> skipTexture = new HashMap<>();
    private static final Map<Integer, int[]> texPixels = new HashMap<>(); // {w, h, ARGB...} of small textures
    private static final Map<Integer, float[]> tileColour = new HashMap<>();
    /** Quads that became boxes since the game started (the pack test reports it). */
    public static long quadBoxes;
    /** The block atlas was rebuilt: its tiles moved. */
    public static void forgetTiles() { tileColour.clear(); }

    /**
     * One Tessellator draw in the dry pass: each quad becomes a thin box in its texture's colour (the part of the
     * texture it shows), so a tile entity renderer or item drawn with quads casts shadows and shows in reflections.
     * Minecraft still draws them on screen. Quads drawn with no texture (name tag backgrounds), shadows under mobs,
     * enchantment glint and text are left out.
     */
    public static void tessellatorDraw(net.minecraft.client.renderer.BufferBuilder buf) {
        if (compiling == 0 && (!active || !inEntity || boxCount >= MAX_BOXES)) return;
        try {
            if (buf.getDrawMode() != GL11.GL_QUADS) return;
            int n = buf.getVertexCount();
            if (n < 4) return;
            net.minecraft.client.renderer.vertex.VertexFormat f = buf.getVertexFormat();
            int pos = -1, uv = -1, col = -1;
            for (int i = 0; i < f.getElementCount(); i++) {
                net.minecraft.client.renderer.vertex.VertexFormatElement e = f.getElement(i);
                if (e.getUsage() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumUsage.POSITION && e.getType() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumType.FLOAT) pos = f.getOffset(i);
                else if (e.getUsage() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumUsage.UV && e.getIndex() == 0 && e.getType() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumType.FLOAT) uv = f.getOffset(i);
                else if (e.getUsage() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumUsage.COLOR && e.getType() == net.minecraft.client.renderer.vertex.VertexFormatElement.EnumType.UBYTE) col = f.getOffset(i);
            }
            if (pos < 0 || uv < 0) return;
            ByteBuffer bb = buf.getByteBuffer();
            int stride = f.getSize();
            int quads = Math.min(n / 4, MAX_QUADS_PER_DRAW);
            if (compiling != 0) { // a display list being made: keep its quads for when it's called during the dry pass
                java.util.List<float[]> list = lists.computeIfAbsent(compiling, k -> new java.util.ArrayList<>());
                for (int q = 0; q < quads && list.size() < MAX_QUADS_PER_DRAW * 4; q++) list.add(readQuad(bb, q, stride, pos, uv, col, listM));
                return;
            }
            if (!GL11.glIsEnabled(GL11.GL_TEXTURE_2D)) return;
            double[] mv = modelview();
            for (int q = 0; q < quads && boxCount < MAX_BOXES; q++) emitQuad(mv, readQuad(bb, q, stride, pos, uv, col, null));
        } catch (Throwable ignored) {
        }
    }

    /** One quad as {4 corners x, y, z, mean u, v, u0, v0, u1, v1, r, g, b, a}, corners through m if given. */
    private static float[] readQuad(ByteBuffer bb, int q, int stride, int pos, int uv, int col, double[] m) {
        float[] out = new float[30];
        float u0 = 1e9f, v0 = 1e9f, u1 = -1e9f, v1 = -1e9f, us = 0, vs = 0, r = 0, g = 0, b = 0, a = 0;
        for (int k = 0; k < 4; k++) {
            int o = (q * 4 + k) * stride;
            double x = bb.getFloat(o + pos), y = bb.getFloat(o + pos + 4), z = bb.getFloat(o + pos + 8);
            if (m != null) {
                double tx = m[0] * x + m[4] * y + m[8] * z + m[12], ty = m[1] * x + m[5] * y + m[9] * z + m[13], tz = m[2] * x + m[6] * y + m[10] * z + m[14];
                x = tx; y = ty; z = tz;
            }
            out[k * 3] = (float) x; out[k * 3 + 1] = (float) y; out[k * 3 + 2] = (float) z;
            float u = bb.getFloat(o + uv), v = bb.getFloat(o + uv + 4);
            out[22 + k * 2] = u; out[23 + k * 2] = v;
            us += u / 4; vs += v / 4;
            u0 = Math.min(u0, u); v0 = Math.min(v0, v); u1 = Math.max(u1, u); v1 = Math.max(v1, v);
            if (col >= 0) { r += (bb.get(o + col) & 255) / 1020f; g += (bb.get(o + col + 1) & 255) / 1020f; b += (bb.get(o + col + 2) & 255) / 1020f; a += (bb.get(o + col + 3) & 255) / 1020f; }
            else { r += 0.25f; g += 0.25f; b += 0.25f; a += 0.25f; }
        }
        out[12] = us; out[13] = vs; out[14] = u0; out[15] = v0; out[16] = u1; out[17] = v1;
        out[18] = r; out[19] = g; out[20] = b; out[21] = a;
        return out;
    }

    private static double[] modelview() {
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf);
        double[] mv = new double[16];
        for (int i = 0; i < 16; i++) mv[i] = mvBuf.get(i);
        return mv;
    }

    /** One captured quad as a thin textured box (atlas or custom skin layer), falling back to a flat box if needed. */
    private static void emitQuad(double[] mv, float[] p) {
        int tex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        if (skipped(tex)) return;
        boolean atlas = tex == net.minecraft.client.Minecraft.getMinecraft().getTextureMapBlocks().getGlTextureId();
        GL11.glGetFloat(GL11.GL_CURRENT_COLOR, colorBuf);
        float cr0 = colorBuf.get(0), cg0 = colorBuf.get(1), cb0 = colorBuf.get(2), ca0 = colorBuf.get(3);
        // the quad's edges from its first corner, and their lengths in the world (the modelview's scale)
        double ex = p[3] - p[0], ey = p[4] - p[1], ez = p[5] - p[2], fx = p[9] - p[0], fy = p[10] - p[1], fz = p[11] - p[2];
        double el = Math.sqrt(ex * ex + ey * ey + ez * ez), fl = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (el < 1e-6 || fl < 1e-6) return;
        double nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx, nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-9) return;
        double worldE = el * colLen(mv, ex / el, ey / el, ez / el), worldF = fl * colLen(mv, fx / fl, fy / fl, fz / fl);
        if (Math.max(worldE, worldF) < 0.03) return; // text, sparks: too small to matter
        float[] c = atlas ? atlasColour(p[12], p[13]) : regionColour(tex, p[14], p[15], p[16], p[17]);
        if (c == null || c[3] < 0.1) return; // all see-through there
        double nWorld = colLen(mv, nx / nl, ny / nl, nz / nl);
        double t = (1 / 64.0) / Math.max(1e-6, nWorld);
        // the box's own frame: x along the first edge, y along the second, z across, from the first corner
        double[] frame = {ex / el, ey / el, ez / el, 0, fx / fl, fy / fl, fz / fl, 0, nx / nl, ny / nl, nz / nl, 0, p[0], p[1], p[2], 1};
        double[] m = mul(mv, frame);
        double tintR = Math.pow(Math.min(1, p[18] * cr0), 2.2), tintG = Math.pow(Math.min(1, p[19] * cg0), 2.2), tintB = Math.pow(Math.min(1, p[20] * cb0), 2.2);
        double alpha = Math.min(1, p[21] * ca0 * c[3]);
        if (atlas) {
            int tile = Atlas.tileAtUV(p[12], p[13]);
            float[] r = Atlas.tileUv(tile);
            if (tile >= 0 && r != null && r[2] > r[0] && r[3] > r[1]) {
                double[] q = new double[4];
                boolean ok = true;
                for (int k = 0; k < 4; k++) {
                    double lu = (p[22 + k * 2] - r[0]) / (r[2] - r[0]);
                    double lv = (p[23 + k * 2] - r[1]) / (r[3] - r[1]);
                    if (lu < -0.1 || lu > 1.1 || lv < -0.1 || lv > 1.1) { ok = false; break; }
                    q[k] = packQuadUv(lu, lv);
                }
                if (ok) {
                    addTexturedQuadBox(m, 0, 0, -t / 2, el, fl, t / 2, tintR, tintG, tintB, alpha, -(100 + tile), q[0], q[1], q[2], q[3]);
                    quadBoxes++;
                    return;
                }
            }
        } else {
            int sl = skinLayerOfBoundTexture();
            if (sl >= 0) {
                double vScale = (double) skinRows[sl] / SKIN_H;
                double[] q = new double[4];
                boolean ok = true;
                for (int k = 0; k < 4; k++) {
                    double lu = p[22 + k * 2], lv = p[23 + k * 2];
                    if (lu < -0.1 || lu > 1.1 || lv < -0.1 || lv > 1.1) { ok = false; break; }
                    q[k] = packQuadUv(lu, lv * vScale);
                }
                if (ok) {
                    addTexturedQuadBox(m, 0, 0, -t / 2, el, fl, t / 2, tintR, tintG, tintB, alpha, -(70000 + sl), q[0], q[1], q[2], q[3]);
                    quadBoxes++;
                    return;
                }
            }
        }
        addFlatBox(m, 0, 0, -t / 2, el, fl, t / 2, tintR * c[0], tintG * c[1], tintB * c[2], alpha);
        quadBoxes++;
    }

    private static double packQuadUv(double u, double v) {
        int iu = Math.max(0, Math.min(1024, (int) Math.round(u * 1024.0)));
        int iv = Math.max(0, Math.min(1024, (int) Math.round(v * 1024.0)));
        return iu + iv * 2048;
    }

    /**
     * A quad showing a sprite with see-through parts (an item's face: a sword, a torch, a sapling): one thin box
     * per run of solid texels along each row, each in its own colour, so the traced item has the sprite's shape
     * and colours instead of a solid square in its average colour. False when the quad can't be read that way.
     */
    private static boolean cutout(double[] mv, float[] p, double el, double fl, double nx, double ny, double nz, double nWorld, float cr, float cg, float cb, float ca) {
        int tile = Atlas.tileAtUV(p[12], p[13]);
        float[] r = Atlas.tileUv(tile);
        int[] px = BlockPalette.ATLAS;
        if (r == null || px == null || r[2] <= r[0] || r[3] <= r[1]) return false;
        int ts = Atlas.TILE;
        // corners 0, 1, 3 in sprite texels; position = corner 0 + s * edge e + t * edge f, so solve texel -> (s, t)
        double u0 = (p[22] - r[0]) / (r[2] - r[0]) * ts, v0 = (p[23] - r[1]) / (r[3] - r[1]) * ts;
        double u1 = (p[24] - r[0]) / (r[2] - r[0]) * ts, v1 = (p[25] - r[1]) / (r[3] - r[1]) * ts;
        double u3 = (p[28] - r[0]) / (r[2] - r[0]) * ts, v3 = (p[29] - r[1]) / (r[3] - r[1]) * ts;
        double au = u1 - u0, av = v1 - v0, bu = u3 - u0, bv = v3 - v0, det = au * bv - av * bu;
        if (Math.abs(det) < 1) return false; // less than a texel: the average colour is right
        int tx0 = (int) Math.floor(Math.max(0, Math.min(Math.min(u0, u1), u3) + 1e-3)), tx1 = (int) Math.ceil(Math.min(ts, Math.max(Math.max(u0, u1), u3) - 1e-3));
        int ty0 = (int) Math.floor(Math.max(0, Math.min(Math.min(v0, v1), v3) + 1e-3)), ty1 = (int) Math.ceil(Math.min(ts, Math.max(Math.max(v0, v1), v3) - 1e-3));
        int gx = (tile & (Atlas.COLS - 1)) * ts, gy = (tile >> Atlas.SHIFT) * ts;
        double t = (1 / 64.0) / Math.max(1e-6, nWorld);
        double[] frame = {(p[3] - p[0]) / el, (p[4] - p[1]) / el, (p[5] - p[2]) / el, 0, (p[9] - p[0]) / fl, (p[10] - p[1]) / fl, (p[11] - p[2]) / fl, 0, nx, ny, nz, 0, p[0], p[1], p[2], 1};
        double[] m = mul(mv, frame);
        // texel by texel, runs of the same colour as one box; a busy texture (a block's face) merges near colours,
        // and dense opaque faces keep a reduced texture instead of losing their pattern.
        int tol = 8;
        for (; tol <= 64; tol *= 2) if (runs(px, gx, gy, tx0, tx1, ty0, ty1, tol) <= 72) break;
        int cell = 1;
        if (tol > 64) {
            // Transported block items often have noisy opaque textures (stone, ore, planks).
            // Keep at most 8 x 8 patches per face without filling transparent holes.
            for (int y = ty0; y < ty1; y++) for (int x = tx0; x < tx1; x++)
                if ((px[(gy + y) * BlockPalette.ATLAS_W + gx + x] >>> 24) < 255) return false;
            cell = Math.max(2, (Math.max(tx1 - tx0, ty1 - ty0) + 7) / 8);
        }
        int boxes0 = boxCount;
        for (int y = ty0; y < ty1; y += cell) {
            int y2 = Math.min(y + cell, ty1);
            int x = tx0;
            while (x < tx1) {
                int c = px[(gy + y) * BlockPalette.ATLAS_W + gx + x];
                if ((c >>> 24) < 128) { x++; continue; }
                // a run of solid texels close in colour
                int x2 = Math.min(x + cell, tx1);
                while (cell == 1 && x2 < tx1) { int d = px[(gy + y) * BlockPalette.ATLAS_W + gx + x2]; if ((d >>> 24) < 128 || near(c, d) > tol) break; x2++; }
                double lr = 0, lg = 0, lb = 0;
                for (int row = y; row < y2; row++) for (int k = x; k < x2; k++) { int d = px[(gy + row) * BlockPalette.ATLAS_W + gx + k]; lr += Math.pow((d >> 16 & 255) / 255.0, 2.2); lg += Math.pow((d >> 8 & 255) / 255.0, 2.2); lb += Math.pow((d & 255) / 255.0, 2.2); }
                int n = (x2 - x) * (y2 - y);
                // the run's texel rectangle -> (s, t) on the quad
                double sMin = 1e9, sMax = -1e9, tMin = 1e9, tMax = -1e9;
                for (int k = 0; k < 4; k++) {
                    double du = ((k & 1) == 0 ? x : x2) - u0, dv = ((k & 2) == 0 ? y : y2) - v0;
                    double s = (du * bv - dv * bu) / det, tt = (au * dv - av * du) / det;
                    sMin = Math.min(sMin, s); sMax = Math.max(sMax, s); tMin = Math.min(tMin, tt); tMax = Math.max(tMax, tt);
                }
                if (boxCount >= MAX_BOXES) return true;
                addFlatBox(m, Math.max(0, sMin) * el, Math.max(0, tMin) * fl, -t / 2, Math.min(1, sMax) * el, Math.min(1, tMax) * fl, t / 2,
                        Math.pow(Math.min(1, p[18] * cr), 2.2) * lr / n, Math.pow(Math.min(1, p[19] * cg), 2.2) * lg / n, Math.pow(Math.min(1, p[20] * cb), 2.2) * lb / n,
                        Math.min(1, p[21] * ca));
                x = x2;
            }
        }
        return boxCount > boxes0;
    }

    private static int runs(int[] px, int gx, int gy, int tx0, int tx1, int ty0, int ty1, int tol) {
        int n = 0;
        for (int y = ty0; y < ty1; y++)
            for (int x = tx0; x < tx1; ) {
                int c = px[(gy + y) * BlockPalette.ATLAS_W + gx + x];
                if ((c >>> 24) < 128) { x++; continue; }
                int x2 = x + 1;
                while (x2 < tx1) { int d = px[(gy + y) * BlockPalette.ATLAS_W + gx + x2]; if ((d >>> 24) < 128 || near(c, d) > tol) break; x2++; }
                n++; x = x2;
            }
        return n;
    }

    private static int near(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
    }

    // ---- display lists (a renderer that draws its quads once into a list and calls the list each frame) ----

    private static int compiling;
    private static double[] listM;
    private static final java.util.ArrayDeque<double[]> listStack = new java.util.ArrayDeque<>();
    private static final Map<Integer, java.util.List<float[]>> lists = new HashMap<>();

    public static void listStart(int list) { compiling = list; listM = identity(); listStack.clear(); lists.remove(list); }
    public static void listEnd() { compiling = 0; }
    public static boolean compiling() { return compiling != 0; }
    /** Matrix calls made while a list is compiled only go into the list: follow them here. */
    public static void listMatrix(double[] m) { if (compiling != 0) listM = mul(listM, m); }
    public static void listPush() { if (compiling != 0) listStack.push(listM.clone()); }
    public static void listPop() { if (compiling != 0 && !listStack.isEmpty()) listM = listStack.pop(); }
    public static void listIdentity() { if (compiling != 0) listM = identity(); }
    public static double[] rotation(float angle, float x, float y, float z) {
        double l = Math.sqrt(x * x + y * y + z * z);
        if (l < 1e-9) return identity();
        double a = Math.toRadians(angle), c = Math.cos(a), s = Math.sin(a), ux = x / l, uy = y / l, uz = z / l, t = 1 - c;
        return new double[]{t * ux * ux + c, t * ux * uy + s * uz, t * ux * uz - s * uy, 0,
                t * ux * uy - s * uz, t * uy * uy + c, t * uy * uz + s * ux, 0,
                t * ux * uz + s * uy, t * uy * uz - s * ux, t * uz * uz + c, 0, 0, 0, 0, 1};
    }
    public static double[] translation(double x, double y, double z) { return translate(x, y, z); }
    public static double[] scaling(double x, double y, double z) { return new double[]{x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0, 0, 0, 0, 1}; }
    private static double[] identity() { return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}; }

    /** A display list called during the dry pass: its quads, if it was made with the Tessellator, as boxes. */
    public static void callList(int list) {
        if (!active || !inEntity || compiling != 0) return;
        java.util.List<float[]> qs = lists.get(list);
        if (qs == null || qs.isEmpty()) return;
        try {
            if (!GL11.glIsEnabled(GL11.GL_TEXTURE_2D)) return;
            double[] mv = modelview();
            for (float[] q : qs) { if (boxCount >= MAX_BOXES) break; emitQuad(mv, q); }
        } catch (Throwable ignored) {}
    }

    /** Length in the world of a direction in the modelview's units (the camera rotation keeps lengths). */
    private static double colLen(double[] m, double x, double y, double z) {
        double a = m[0] * x + m[4] * y + m[8] * z, b = m[1] * x + m[5] * y + m[9] * z, c = m[2] * x + m[6] * y + m[10] * z;
        return Math.sqrt(a * a + b * b + c * c);
    }

    /** A box in one flat colour (linear), already in its own units given the modelview-style matrix m. */
    private static void addFlatBox(double[] m, double x0, double y0, double z0, double x1, double y1, double z1, double r, double g, double b, double alpha) {
        addTexturedQuadBox(m, x0, y0, z0, x1, y1, z1, r, g, b, alpha, -1, 0, 0, 1, 0);
    }

    /** A thin quad box with either a flat colour (layerCode == -1) or packed 4-corner UVs on uAtlas / uSkins. */
    private static void addTexturedQuadBox(double[] m, double x0, double y0, double z0, double x1, double y1, double z1,
                                           double r, double g, double b, double alpha, double layerCode,
                                           double m0, double m1, double m2, double m3) {
        double[] a = new double[9];
        for (int row = 0; row < 3; row++) for (int c = 0; c < 3; c++) {
            double s = 0;
            for (int k = 0; k < 3; k++) s += viewRows[k * 3 + row] * m[c * 4 + k];
            a[row * 3 + c] = s;
        }
        double cx = (x0 + x1) * 0.5, cy = (y0 + y1) * 0.5, cz = (z0 + z1) * 0.5;
        double[] mc = new double[3];
        for (int k = 0; k < 3; k++) mc[k] = m[k] * cx + m[4 + k] * cy + m[8 + k] * cz + m[12 + k] - viewT[k];
        double wx = camX, wy = camY, wz = camZ;
        for (int k = 0; k < 3; k++) {
            wx += viewRows[k * 3] * mc[k];
            wy += viewRows[k * 3 + 1] * mc[k];
            wz += viewRows[k * 3 + 2] * mc[k];
        }
        double[] inv = invert3(a);
        if (inv == null) return;
        boxes[boxCount++] = new double[]{wx, wy, wz, inv[0], inv[1], inv[2], inv[3], inv[4], inv[5], inv[6], inv[7], inv[8],
                Math.abs(x1 - x0) * 0.5, Math.abs(y1 - y0) * 0.5, Math.abs(z1 - z0) * 0.5, r, g, b,
                layerCode, m0, m1, m2, m3, alpha};
        entCount[entityCount]++;
    }

    /** Textures whose quads aren't things: the round shadow under mobs, enchantment glint, fonts. */
    private static boolean skipped(int tex) {
        Boolean s = skipTexture.get(tex);
        if (s != null) return s;
        boolean skip = false;
        try {
            net.minecraft.client.renderer.texture.TextureManager tm = net.minecraft.client.Minecraft.getMinecraft().getTextureManager();
            Map<net.minecraft.util.ResourceLocation, net.minecraft.client.renderer.texture.ITextureObject> all =
                    net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(net.minecraft.client.renderer.texture.TextureManager.class, tm, "field_110585_a");
            for (Map.Entry<net.minecraft.util.ResourceLocation, net.minecraft.client.renderer.texture.ITextureObject> e : all.entrySet()) {
                if (e.getValue() == null || e.getValue().getGlTextureId() != tex) continue;
                String path = e.getKey().getPath();
                skip = path.contains("misc/shadow") || path.contains("glint") || path.contains("font/") || path.contains("particle");
                break;
            }
        } catch (Throwable ignored) {}
        skipTexture.put(tex, skip);
        return skip;
    }

    /** The average colour (linear) and coverage of the block atlas tile at this texture position. */
    private static float[] atlasColour(double u, double v) {
        int tile = Atlas.tileAtUV(u, v);
        if (tile < 0) return new float[]{0.5f, 0.5f, 0.5f, 1};
        float[] c = tileColour.get(tile);
        if (c != null) return c;
        c = new float[]{0.5f, 0.5f, 0.5f, 1};
        int[] px = BlockPalette.ATLAS;
        int ts = Atlas.TILE;
        if (px != null) {
            int x0 = (tile & (Atlas.COLS - 1)) * ts, y0 = (tile >> Atlas.SHIFT) * ts;
            c = average(px, 0, BlockPalette.ATLAS_W, BlockPalette.ATLAS_H, x0, y0, x0 + ts, y0 + ts);
        }
        tileColour.put(tile, c);
        return c;
    }

    /** The average colour (linear) and coverage of a small texture over a texture-coordinate rectangle. */
    private static float[] regionColour(int tex, double u0, double v0, double u1, double v1) {
        int[] t = texPixels.get(tex);
        if (t == null) {
            t = new int[]{0, 0};
            try {
                int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
                int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
                if (w > 0 && h > 0 && w * h <= 1024 * 1024) {
                    IntBuffer px = BufferUtils.createIntBuffer(w * h);
                    GlSafe.pack(1);
                    GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, px);
                    t = new int[2 + w * h];
                    t[0] = w; t[1] = h;
                    px.get(t, 2, w * h);
                }
            } catch (Throwable ignored) {}
            texPixels.put(tex, t);
        }
        int w = t[0], h = t[1];
        if (w == 0) { float[] a = albedoOfBoundTexture(); return new float[]{a[0], a[1], a[2], 1}; }
        int x0 = (int) Math.floor(Math.max(0, Math.min(1, u0)) * w), x1 = (int) Math.ceil(Math.max(0, Math.min(1, u1)) * w);
        int y0 = (int) Math.floor(Math.max(0, Math.min(1, v0)) * h), y1 = (int) Math.ceil(Math.max(0, Math.min(1, v1)) * h);
        if (x1 <= x0) x1 = Math.min(w, x0 + 1);
        if (y1 <= y0) y1 = Math.min(h, y0 + 1);
        return average(t, 2, w, h, x0, y0, x1, y1);
    }

    private static float[] average(int[] px, int off, int w, int h, int x0, int y0, int x1, int y1) {
        double r = 0, g = 0, b = 0, n = 0, all = 0;
        int step = Math.max(1, (int) Math.sqrt((double) (x1 - x0) * (y1 - y0) / 1024));
        for (int y = Math.max(0, y0); y < Math.min(h, y1); y += step)
            for (int x = Math.max(0, x0); x < Math.min(w, x1); x += step) {
                int c = px[off + y * w + x];
                all++;
                if ((c >>> 24) < 128) continue;
                r += Math.pow((c >> 16 & 255) / 255.0, 2.2); g += Math.pow((c >> 8 & 255) / 255.0, 2.2); b += Math.pow((c & 255) / 255.0, 2.2);
                n++;
            }
        if (n == 0) return new float[]{0, 0, 0, 0};
        return new float[]{(float) (r / n), (float) (g / n), (float) (b / n), (float) (n / all)};
    }

    private static float[] albedoOfBoundTexture() {
        int tex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float[] cached = albedoCache.get(tex);
        if (cached != null) return cached;
        float[] out = {0.5f, 0.5f, 0.5f};
        try {
            int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            if (w > 0 && h > 0 && w * h <= 1024 * 1024) {
                ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
                GlSafe.pack(1);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, px);
                double r = 0, g = 0, bl = 0, n = 0;
                for (int i = 0; i < w * h; i++) {
                    int a = px.get(i * 4 + 3) & 255;
                    if (a < 128) continue;
                    bl += Math.pow((px.get(i * 4) & 255) / 255.0, 2.2);
                    g += Math.pow((px.get(i * 4 + 1) & 255) / 255.0, 2.2);
                    r += Math.pow((px.get(i * 4 + 2) & 255) / 255.0, 2.2);
                    n++;
                }
                if (n > 0) out = new float[]{(float) (r / n), (float) (g / n), (float) (bl / n)};
            }
        } catch (Throwable ignored) {
        }
        albedoCache.put(tex, out);
        return out;
    }

    // ---- small matrix helpers (column-major 4x4, like OpenGL) ----
    private static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int c = 0; c < 4; c++) for (int row = 0; row < 4; row++) {
            double s = 0;
            for (int k = 0; k < 4; k++) s += a[k * 4 + row] * b[c * 4 + k];
            r[c * 4 + row] = s;
        }
        return r;
    }
    private static double[] translate(double x, double y, double z) {
        return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, x, y, z, 1};
    }
    private static double[] scaleM(double s) {
        return new double[]{s, 0, 0, 0, 0, s, 0, 0, 0, 0, s, 0, 0, 0, 0, 1};
    }
    private static double[] rotX(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, 0, c, s, 0, 0, -s, c, 0, 0, 0, 0, 1}; }
    private static double[] rotY(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1}; }
    private static double[] rotZ(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, s, 0, 0, -s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}; }

    /** Inverse of a row-major 3x3 matrix, or null if it's flat. */
    private static double[] invert3(double[] a) {
        double det = a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6]);
        if (Math.abs(det) < 1e-12) return null;
        double id = 1.0 / det;
        return new double[]{
                (a[4] * a[8] - a[5] * a[7]) * id, (a[2] * a[7] - a[1] * a[8]) * id, (a[1] * a[5] - a[2] * a[4]) * id,
                (a[5] * a[6] - a[3] * a[8]) * id, (a[0] * a[8] - a[2] * a[6]) * id, (a[2] * a[3] - a[0] * a[5]) * id,
                (a[3] * a[7] - a[4] * a[6]) * id, (a[1] * a[6] - a[0] * a[7]) * id, (a[0] * a[4] - a[1] * a[3]) * id};
    }
}
