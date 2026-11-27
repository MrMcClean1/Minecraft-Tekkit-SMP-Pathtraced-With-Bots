package com.mrmcclean.betapt.render;

import com.mrmcclean.betapt.BetaPT;
import com.mrmcclean.betapt.config.BetaPTConfig;
import net.minecraft.client.Minecraft;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/**
 * M8b/M8c: the game's door to the Vulkan code in src/vk (the ray-tracing probe and the live
 * hardware tracer).
 *
 * The game uses LWJGL 2; Vulkan needs LWJGL 3, and both put classes in the same package
 * names. So the Vulkan code and LWJGL 3 ship inside our jar as resources, get unpacked to
 * .minecraft/betapt/vk/, and load in a class loader of their own that can't see the game's
 * classes at all. The two sides only pass plain Java values (arrays, numbers, strings, maps).
 */
public final class VkBridge {
    private VkBridge() {}

    private static final String NATIVES = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win") ? "windows" : "linux";
    private static final String[] FILES = {"betapt-vk", "lwjgl", "lwjgl-natives-" + NATIVES, "lwjgl-vulkan", "lwjgl-opengl", "lwjgl-opengl-natives-" + NATIVES};
    /** Cleanroom: the game's LWJGL 3 is used, so only our code and the Vulkan bindings of the game's version. */
    private static final String[] SHARED_FILES = {"betapt-vk", "lwjgl-vulkan-shared"};
    private static URLClassLoader loader;

    /**
     * The game's own LWJGL 3 (Cleanroom on Java 21+), or null on Forge's LWJGL 2. With LWJGL 3 already running,
     * loading a second copy of its native library (lwjgl.dll, another version) into the same process makes both
     * call into whichever copy Windows mapped first: memory gets corrupted and the game dies minutes later without
     * a crash report. So there the Vulkan tracer runs on the game's LWJGL instead.
     */
    static ClassLoader gameLwjgl3() {
        try {
            Class<?> v = Class.forName("org.lwjgl.Version", false, VkBridge.class.getClassLoader());
            int major = (Integer) v.getField("VERSION_MAJOR").get(null);
            return major >= 3 ? v.getClassLoader() : null;
        } catch (Throwable t) {
            return null; // LWJGL 2 has no org.lwjgl.Version with that field
        }
    }

    /** Unpacks the Vulkan side once and opens its class loader. */
    private static synchronized ClassLoader loader() throws Exception {
        if (loader != null) return loader;
        Path dir = BetaPTConfig.gameDir().resolve("betapt").resolve("vk");
        Files.createDirectories(dir);
        ClassLoader game = gameLwjgl3();
        // Our own LWJGL 3.3.6 lists a device's extensions on its 64 KB thread stack when it makes a Vulkan instance
        // (VkInstance.getAvailableDeviceExtensions): NVIDIA has about 250 of 260 bytes each, and it ran out ("Out of
        // stack space"). 1 MB, set before LWJGL 3 first loads. (Cleanroom's LWJGL 3.4 is the game's, already running.)
        if (game == null && System.getProperty("org.lwjgl.system.stackSize") == null) System.setProperty("org.lwjgl.system.stackSize", "1024");
        String[] files = game != null ? SHARED_FILES : FILES;
        URL[] urls = new URL[files.length];
        for (int i = 0; i < files.length; i++) {
            Path target = dir.resolve(files[i] + ".jar");
            try (InputStream s = VkBridge.class.getResourceAsStream("/assets/betapt/vk/" + files[i] + ".bin")) {
                if (s == null) throw new IllegalStateException("missing " + files[i] + " in the mod jar");
                Files.copy(s, target, StandardCopyOption.REPLACE_EXISTING);
            }
            urls[i] = target.toUri().toURL();
        }
        // Java 8: the extension loader (no game classes, our own LWJGL 3); Cleanroom: the game's LWJGL as the parent
        loader = new URLClassLoader(urls, game != null ? game : ClassLoader.getSystemClassLoader().getParent());
        com.mrmcclean.betapt.BetaPT.LOGGER.info("Vulkan tracer: {}", game != null ? "using the game's LWJGL " + lwjglVersion(game) : "our own LWJGL 3 (the game runs LWJGL 2)");
        return loader;
    }

    private static String lwjglVersion(ClassLoader l) {
        try { return String.valueOf(Class.forName("org.lwjgl.Version", false, l).getMethod("getVersion").invoke(null)); } catch (Throwable t) { return "3"; }
    }

    /**
     * LWJGL 2's natives folder (org.lwjgl.librarypath) also holds a 32-bit "lwjgl.dll" that LWJGL 3
     * would try to load; hide that setting while LWJGL 3 loads its native code, so it unpacks its own.
     */
    private interface Call<T> { T run() throws Exception; }
    private static <T> T withLwjgl3(Call<T> c) throws Exception {
        if (gameLwjgl3() != null) return c.run(); // the game's LWJGL 3: its own settings are the right ones
        String lwjgl2Path = System.getProperty("org.lwjgl.librarypath");
        System.clearProperty("org.lwjgl.librarypath");
        try {
            return c.run();
        } finally {
            if (lwjgl2Path != null) System.setProperty("org.lwjgl.librarypath", lwjgl2Path);
        }
    }

    // ------------------------------------------------------------------ M8c live tracer

    private static Object live;
    private static Method mTrace, mSetChunk, mDropChunk, mTextures, mClose, mInfo, mSetMobs, mSetSkins, mSetTiles, mSetFastLeaves, mSetBlockTable;
    private static int sentTable;
    private static int sentSkins;
    private static boolean sentFastLeaves;
    private static int liveW, liveH;
    private static final int[] sentVersion = new int[VoxelWorld.SLOTS * VoxelWorld.SLOTS];
    /** The chunk each slot held when it was last sent: same chunk again = a block changed in it, not a new chunk. */
    private static final Object[] sentChunk = new Object[VoxelWorld.SLOTS * VoxelWorld.SLOTS];
    /**
     * Changed chunks re-meshed a frame (beyond the ones next to you, which always go at once). Every block change
     * re-meshes a whole chunk (about 3 ms of CPU each), and the world never stops changing: snow settling while
     * it snows, leaves decaying, crops, water, machines switching on and off. The vanilla test showed 40 chunks a
     * frame and 7 fps while snow fell. A far chunk whose snow layer shows a second late costs nothing to look at.
     */
    private static final int CHANGES_PER_FRAME = 3;
    private static int changeStart;
    private static Object lastMeshError;
    private static boolean liveFailed;
    /** True once the Vulkan tracer couldn't start or stopped; the OpenGL tracer is used from then on. */
    public static boolean failed() { return liveFailed; }
    /** The textures changed (texture pack): the Vulkan tracer starts over with the new ones next frame. */
    public static void reopen() { liveW = -1; PathTracer.INSTANCE.rrFailed = false; }
    /** The test: try the Vulkan tracer again after it stopped (it otherwise stays on OpenGL until the game restarts). */
    public static void retryAfterFailure() { liveFailed = false; liveError = null; liveW = -1; }
    /** Why the Vulkan tracer stopped (shown on F3), or null. */
    public static String liveError;
    /** GPU time of the last Vulkan frame (top tree + trace), ms. */
    public static double liveGpuMs;
    /** How long the last frame's Vulkan call waited for the GPU (the previous frame, OpenGL's reads) before it could start, ms. */
    public static double liveWaitMs;
    /** Device names and scene numbers, for F3 and the test report. */
    public static String liveInfo = "";
    /** Chunks sent to Vulkan last frame. */
    public static int chunksSent;
    /** Chunks whose triangles Vulkan finished (on its worker thread) and put in the scene last frame. */
    public static int chunksMeshed;
    /** Main-thread time last frame: handing over chunks, mobs and skins / the whole Vulkan call, ms. */
    public static double liveSendMs, liveCpuMs, liveTraceCallMs;
    public static int mobUploads;
    /** Averages over the Perf line's 10 seconds (the live values are the last frame only). */
    public static double sumTraceCall, sumSend; public static int sumFrames;
    private static int sentMobHash, sentMobCount = -1;

    // ---- which hand-off between OpenGL and Vulkan is faster on this PC: tried both, the faster kept ----
    /** betapt.vk.sync: auto (try both), gpu (semaphores) or cpu (the CPU waits). */
    private static final String SYNC = System.getProperty("betapt.vk.sync", "auto").toLowerCase(java.util.Locale.ROOT);
    private static Method mSetCpuSync, mCanSem, mSetReadFence;
    /** PathTracer's fence after its last read of the Vulkan pictures (GLSync pointer), for the CPU-wait hand-off. */
    public static long readFence;
    private static int syncPhase, syncFrames;
    private static long lastFrameNs;
    private static final double[] syncSamples = new double[240];
    private static double semMs;
    public static String syncChoice = "";

    private static double median(double[] a, int n) {
        double[] c = java.util.Arrays.copyOf(a, n);
        java.util.Arrays.sort(c);
        return c[n / 2];
    }

    /** The test: hand-off by GPU semaphores (false) or CPU waits (true), ending the start-up trial. */
    public static void forceSync(boolean cpu) {
        try { if (live != null && mSetCpuSync != null) { mSetCpuSync.invoke(live, cpu); syncPhase = -1; } } catch (Throwable ignored) {}
    }

    /** Called once a frame, before the trace: frame time, and the next step of the trial. */
    private static void syncTrial() throws Exception {
        long now = System.nanoTime();
        double ms = lastFrameNs == 0 ? 0 : (now - lastFrameNs) / 1e6;
        lastFrameNs = now;
        if (syncPhase < 0 || mSetCpuSync == null) return;
        if (syncPhase == 0) {
            boolean can = (Boolean) mCanSem.invoke(live);
            if (!can || SYNC.equals("cpu")) { mSetCpuSync.invoke(live, true); syncPhase = -1; syncChoice = can ? "CPU wait (set)" : "CPU wait (no semaphores)"; return; }
            if (SYNC.equals("gpu")) { syncPhase = -1; syncChoice = "GPU semaphores (set)"; return; }
            syncPhase = 1; syncFrames = 0;
        }
        if (ms <= 0 || ms > 250) return; // loading, a pause: not a frame to judge by
        syncFrames++;
        int warm = 90;
        if (syncFrames <= warm) return;
        int i = syncFrames - warm - 1;
        if (i < syncSamples.length) { syncSamples[i] = ms; return; }
        if (syncPhase == 1) {
            semMs = median(syncSamples, syncSamples.length);
            mSetCpuSync.invoke(live, true);
            syncPhase = 2; syncFrames = 0;
            return;
        }
        double cpuMs = median(syncSamples, syncSamples.length);
        boolean cpu = cpuMs < semMs * 0.95;
        mSetCpuSync.invoke(live, cpu);
        syncPhase = -1;
        syncChoice = String.format(java.util.Locale.ROOT, "%s (tried: semaphores %.1f ms, CPU wait %.1f ms a frame)", cpu ? "CPU wait" : "GPU semaphores", semMs, cpuMs);
        BetaPT.LOGGER.info("Vulkan hand-off: {}", syncChoice);
    }

    private static int mobHash(float[] b, int count, int[] ent) {
        if (b == null) return 0;
        int h = count;
        int n = Math.min(b.length, count * 16);
        for (int i = 0; i < n; i++) h = h * 31 + Float.floatToIntBits(b[i]);
        if (ent != null) for (int i = 0; i < Math.min(ent.length, count); i++) h = h * 31 + ent[i];
        return h;
    }

    /** "GPU semaphores" or "CPU wait": how OpenGL and Vulkan hand frames over. */
    public static String syncMode() {
        String i = liveInfo == null ? "" : liveInfo;
        int k = i.indexOf("sync=");
        if (k < 0) return "?";
        int e = i.indexOf(',', k);
        return i.substring(k + 5, e < 0 ? Math.min(i.length(), k + 25) : e).replace("}", "");
    }
    // chunks are only copied here; the triangles are made on Vulkan's own worker thread
    private static final int CHUNKS_PER_FRAME = 256;

    /**
     * Traces one frame with the hardware tracer. Sends Vulkan any chunks that changed since last
     * time (up to CHUNKS_PER_FRAME), then traces. Returns the OpenGL textures it wrote (light, sky/fog,
     * albedo, extra, geometry A, depth, geometry B) or null if it can't run (reason in liveError).
     */
    public static int[] liveTrace(Minecraft mc, VoxelWorld voxels, int[] blockInfo, float[] blockBoxes, int w, int h,
                                  float[] params, int[] iparams, float[] lights, float[] mobBoxes, int mobCount, int[] mobEntity) {
        if (liveFailed) return null;
        long t0 = System.nanoTime();
        // new mob skins are read from OpenGL here (LWJGL 2), outside the Vulkan side; also read on open/resize
        int skins = EntityCapture.skinVersion();
        boolean needReopen = live == null || w != liveW || h != liveH;
        int[] skinPx = (needReopen || skins != sentSkins) && skins > 0 ? EntityCapture.skinPixels() : null;
        try {
            return withLwjgl3(() -> {
                if (live == null || w != liveW || h != liveH) {
                    closeLive();
                    Class<?> c = loader().loadClass("com.mrmcclean.betapt.vk.VkLive");
                    Map<String, Object> in = new HashMap<>();
                    in.put("width", w); in.put("height", h);
                    in.put("atlas", BlockPalette.ATLAS); in.put("atlasW", BlockPalette.ATLAS_W); in.put("atlasH", BlockPalette.ATLAS_H);
                    in.put("clouds", clouds(mc));
                    in.put("atlasS", BlockPalette.PBR_S != null ? BlockPalette.PBR_S : new int[]{0xFF000000});
                    in.put("atlasN", BlockPalette.PBR_N != null ? BlockPalette.PBR_N : new int[]{0xFF8080FF});
                    in.put("blockInfo", blockInfo);
                    in.put("blockBox", blockBoxes);
                    in.put("blockLum", blockLum());
                    PathTracer nvp = PathTracer.INSTANCE; // NVIDIA RTX extras, each only if switched on
                    in.put("dlss", nvp.upscaler == PathTracer.UPSCALER_DLSS);
                    in.put("rr", nvp.upscaler == PathTracer.UPSCALER_DLSS && nvp.rayReconstruction);
                    in.put("dvc", nvp.deepDvc);
                    in.put("reflex", nvp.lowLatency == 2);
                    in.put("fg", nvp.upscaler == PathTracer.UPSCALER_DLSS && nvp.frameGeneration); // with Streamline's Reflex instead
                    in.put("ser", nvp.ser);
                    in.put("omm", nvp.omm);
                    live = c.getMethod("open", Map.class).invoke(null, in);
                    mTrace = c.getMethod("trace", float[].class, int[].class, float[].class);
                    mSetChunk = c.getMethod("setChunk", int.class, int.class, int.class, short[].class, byte[].class, int[].class, int[].class);
                    mDropChunk = c.getMethod("dropChunk", int.class);
                    mTextures = c.getMethod("glTextures");
                    mClose = c.getMethod("close");
                    mInfo = c.getMethod("info");
                    mSetMobs = c.getMethod("setMobs", float[].class, int.class, int[].class);
                    mSetSkins = c.getMethod("setSkins", int[].class, int.class);
                    mSetTiles = c.getMethod("setTiles", int[].class, int[].class);
                    mSetFastLeaves = c.getMethod("setFastLeaves", boolean.class);
                    mDlss = c.getMethod("dlss", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, float[].class, boolean.class);
                    mDlssSizes = c.getMethod("dlssSizes", int.class, int.class, int.class);
                    mDlssReady = c.getMethod("dlssReady");
                    mDlssRR = c.getMethod("dlssRR", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, float[].class, boolean.class);
                    mRrSizes = c.getMethod("rrSizes", int.class, int.class, int.class);
                    mRrReady = c.getMethod("rrReady");
                    mDeepDvc = c.getMethod("deepDvc", int.class, int.class, int.class, boolean.class, float.class, float.class);
                    mDvcReady = c.getMethod("dvcReady");
                    mReflex = c.getMethod("reflexFrame", int.class);
                    mReflexOn = c.getMethod("reflexOn");
                    mNvStatus = c.getMethod("nvStatus");
                    mPresent = c.getMethod("present", int.class, int.class, int.class, boolean.class);
                    mStopPresent = c.getMethod("stopPresent");
                    mPresentStatus = c.getMethod("presentStatus");
                    presenting = false; // a new tracer: its window is made on the first frame
                    nvStatus = (String) mNvStatus.invoke(live);
                    System.out.println("[BetaPT] NVIDIA features: " + nvStatus);
                    mSetBlockTable = c.getMethod("setBlockTable", int[].class, float[].class, int[].class);
                    mSetCpuSync = c.getMethod("setCpuSync", boolean.class);
                    mCanSem = c.getMethod("canSemaphores");
                    try { mSetReadFence = c.getMethod("setReadFence", long.class); } catch (NoSuchMethodException e) { mSetReadFence = null; }
                    syncPhase = 0; syncChoice = ""; lastFrameNs = 0;
                    BlockTable bt0 = BlockTable.current;
                    sentTable = bt0 != null ? bt0.version : 0;
                    sentFastLeaves = false;
                    AnimatedTiles.reset();
                    liveW = w; liveH = h;
                    java.util.Arrays.fill(sentVersion, -1);
                    java.util.Arrays.fill(sentChunk, null);
                    sentSkins = 0;
                }
                if (skinPx != null) { if (skinPx.length > 0) mSetSkins.invoke(live, skinPx, skinPx.length / (64 * 64)); sentSkins = skins; }
                // mobs: only when something moved (a still scene of chests and machines needs no new mob mesh,
                // and rewriting it makes the CPU wait for the GPU's last frame)
                int mh = mobHash(mobBoxes, mobCount, mobEntity);
                if (mh != sentMobHash || mobCount != sentMobCount) { mSetMobs.invoke(live, mobBoxes, mobCount, mobEntity); sentMobHash = mh; sentMobCount = mobCount; mobUploads++; }
                voxels.readsWanted = System.nanoTime();
                boolean fast = PathTracer.INSTANCE.fastLeaves;
                if (fast != sentFastLeaves) { // leaves are meshed solid or see-through: mesh every chunk again
                    mSetFastLeaves.invoke(live, fast);
                    sentFastLeaves = fast;
                    java.util.Arrays.fill(sentVersion, -1);
                    java.util.Arrays.fill(sentChunk, null); // every chunk again, all at once
                }
                // rows added for blocks traced from the world (before any chunk that uses them)
                BlockTable bt = BlockTable.current;
                if (bt != null && bt.version != sentTable) {
                    sentTable = bt.version;
                    mSetBlockTable.invoke(live, bt.cpuInfo, bt.cpuBoxes, blockLum());
                }
                // chunks that are new, changed or gone since we last sent them
                int sent = 0, changes = 0;
                int pcx = mc.player != null ? (int) Math.floor(mc.player.posX) >> 4 : 0, pcz = mc.player != null ? (int) Math.floor(mc.player.posZ) >> 4 : 0;
                int n = sentVersion.length;
                changeStart = (changeStart + 37) % n; // a different first slot each frame, so far changes take turns
                for (int i = 0; i < n && sent < CHUNKS_PER_FRAME; i++) {
                    int s = (changeStart + i) % n;
                    int v = voxels.slotVersion[s];
                    if (v == sentVersion[s]) continue;
                    net.minecraft.world.chunk.Chunk ch = voxels.chunkIn(s);
                    if (ch != null && ch == sentChunk[s]) { // a change in a chunk Vulkan already has
                        boolean near = Math.abs(ch.x - pcx) <= 2 && Math.abs(ch.z - pcz) <= 2;
                        if (!near && changes >= CHANGES_PER_FRAME) continue; // next frame
                        if (!near) changes++;
                    }
                    sentChunk[s] = ch;
                    if (ch == null) mDropChunk.invoke(live, s);
                    else {
                        Object[] read = voxels.takeRead(s); // already read this frame for the OpenGL copy
                        short[] packed = read != null ? (short[]) read[0] : new short[16 * 16 * VoxelWorld.HEIGHT];
                        if (read == null) VoxelWorld.read(ch, packed);
                        // Vulkan's side keeps Beta's two arrays: ids, and meta 4 bits a block (same x << 12 | z << 8 | y order)
                        short[] ids = new short[packed.length];
                        byte[] meta = new byte[packed.length / 2];
                        for (int k = 0; k < packed.length; k++) {
                            int pv = packed[k] & 0xFFFF;
                            ids[k] = (short) (pv & 0xFFF);
                            int m = pv >> 12 & 15;
                            meta[k >> 1] |= (byte) ((k & 1) == 0 ? m : m << 4);
                        }
                        mSetChunk.invoke(live, s, ch.x, ch.z, ids, meta, voxels.slotGrass[s], voxels.slotFoliage[s]);
                    }
                    sentVersion[s] = v;
                    sent++;
                }
                chunksSent = sent;
                liveSendMs = (System.nanoTime() - t0) / 1e6;
                int[][] tiles = AnimatedTiles.poll(mc); // water, lava, portals: keep Vulkan's copy of the atlas moving
                int[][] made = Atlas.drainComposites(); // tiles flattened from layered faces (AE2 terminal screens)
                if (made != null) tiles = tiles == null ? made : new int[][]{concat(tiles[0], made[0]), concat(tiles[1], made[1])};
                if (tiles != null) mSetTiles.invoke(live, tiles[0], tiles[1]);
                syncTrial();
                if (mSetReadFence != null) mSetReadFence.invoke(live, readFence);
                readFence = 0;
                long tt = System.nanoTime();
                liveGpuMs = (Double) mTrace.invoke(live, params, iparams, lights);
                liveTraceCallMs = (System.nanoTime() - tt) / 1e6;
                sumTraceCall += liveTraceCallMs; sumSend += liveSendMs; sumFrames++;
                @SuppressWarnings("unchecked")
                Map<String, Object> info = (Map<String, Object>) mInfo.invoke(live);
                Object m = info.get("meshedThisFrame");
                chunksMeshed = m instanceof Integer ? (Integer) m : 0;
                liveInfo = String.valueOf(info);
                Object wm = info.get("waitMs");
                liveWaitMs = wm instanceof Double ? (Double) wm : 0;
                nvStatus = (String) mNvStatus.invoke(live);
                Object me = info.get("meshError");
                if (me != null && !me.equals(lastMeshError)) { lastMeshError = me; BetaPT.LOGGER.warn("Vulkan: a chunk could not be meshed: {}", me); }
                liveCpuMs = (System.nanoTime() - t0) / 1e6;
                return (int[]) mTextures.invoke(live);
            });
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            liveError = cause.toString();
            liveFailed = true;
            BetaPT.LOGGER.error("Vulkan tracer stopped", cause);
            try { closeLive(); } catch (Throwable ignored) {}
            return null;
        }
    }

    /**
     * Each block ID's light level (0-15, low 4 bits): modded light blocks glow by it (see emission() in pt_base.glsl).
     * Modded ones also carry their texture's average colour (bits 8-31, RRGGBB) so they shine in their own colour:
     * BuildCraft's milk white, RedPower's lamps in theirs, instead of all a torch's warm orange.
     */
    public static int[] blockLum() { return BlockTable.LUM.clone(); }

    /** The clouds texture as ARGB pixels (256 x 256). */
    private static int[] clouds(Minecraft mc) {
        int tex = Mc.texture(mc, "textures/environment/clouds.png");
        int prev = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, tex);
        int cw = org.lwjgl.opengl.GL11.glGetTexLevelParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL11.GL_TEXTURE_WIDTH);
        int chh = org.lwjgl.opengl.GL11.glGetTexLevelParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL11.GL_TEXTURE_HEIGHT);
        java.nio.ByteBuffer px = org.lwjgl.BufferUtils.createByteBuffer(cw * chh * 4);
        GlSafe.pack(1);
        org.lwjgl.opengl.GL11.glGetTexImage(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, px);
        org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, prev);
        int[] out = new int[256 * 256];
        for (int y = 0; y < 256; y++)
            for (int x = 0; x < 256; x++) {
                int i = ((y * chh / 256) * cw + (x * cw / 256)) * 4; // same picture if a texture pack made it bigger
                out[y * 256 + x] = (px.get(i + 3) & 255) << 24 | (px.get(i) & 255) << 16 | (px.get(i + 1) & 255) << 8 | (px.get(i + 2) & 255);
            }
        return out;
    }

    /**
     * The game is closing: shut Vulkan down now, while the OpenGL context and window still exist. Left to the end of
     * the process, the driver's own threads were still running as the window went away, and the game crashed on exit.
     */
    public static void shutdown() {
        try { closeLive(); } catch (Throwable ignored) {}
    }

    // ---- NVIDIA RTX extras (VkLive / NvFeatures)
    private static Method mDlss, mDlssSizes, mDlssReady, mReflex, mReflexOn, mNvStatus;
    /** What the NVIDIA extras are doing (Effects > NVIDIA RTX shows it). */
    public static String nvStatus = "";

    public static boolean dlssReady() {
        try { return live != null && (Boolean) mDlssReady.invoke(live); } catch (Throwable t) { return false; }
    }

    public static int[] dlssSizes(int mode, int ow, int oh) {
        if (live == null || mDlssSizes == null) return null;
        try { return (int[]) withLwjgl3(() -> mDlssSizes.invoke(live, mode, ow, oh)); } catch (Throwable t) { return null; }
    }

    /** DLSS on the Vulkan side: the OpenGL texture with the window-sized picture, or 0 (then FSR). */
    public static int dlss(int color, int depth, int motion, int rw, int rh, int ow, int oh, int mode, float[] c, boolean reset) {
        if (live == null || liveFailed || mDlss == null) return 0;
        try { return (Integer) withLwjgl3(() -> mDlss.invoke(live, color, depth, motion, rw, rh, ow, oh, mode, c, reset)); }
        catch (Throwable t) { nvStatus = "DLSS: " + t; return 0; }
    }

    private static Method mDlssRR, mRrSizes, mRrReady, mDeepDvc, mDvcReady;

    public static boolean dvcReady() {
        try { return live != null && mDvcReady != null && (Boolean) mDvcReady.invoke(live); } catch (Throwable t) { return false; }
    }

    /** RTX Dynamic Vibrance on the finished picture (VkLive.deepDvc): the OpenGL texture with the result, or 0. */
    public static int deepDvc(int tex, int w, int h, boolean hdr16, float intensity, float saturation) {
        if (live == null || liveFailed || mDeepDvc == null) return 0;
        try { return (Integer) withLwjgl3(() -> mDeepDvc.invoke(live, tex, w, h, hdr16, intensity, saturation)); }
        catch (Throwable t) { nvStatus = "Dynamic Vibrance: " + t; return 0; }
    }

    public static boolean rrReady() {
        try { return live != null && mRrReady != null && (Boolean) mRrReady.invoke(live); } catch (Throwable t) { return false; }
    }

    public static int[] rrSizes(int mode, int ow, int oh) {
        if (live == null || mRrSizes == null) return null;
        try { return (int[]) withLwjgl3(() -> mRrSizes.invoke(live, mode, ow, oh)); } catch (Throwable t) { return null; }
    }

    /**
     * DLSS Ray Reconstruction on the Vulkan side (VkLive.dlssRR): the OpenGL texture with the denoised, window-sized
     * HDR picture, or 0 (then the tracer's own denoiser and DLSS or FSR).
     */
    public static int dlssRR(int color, int depth, int motion, int albedo, int specular, int normal, int rw, int rh, int ow, int oh, int mode, float[] c, boolean reset) {
        if (live == null || liveFailed || mDlssRR == null) return 0;
        try {
            int t = (Integer) withLwjgl3(() -> mDlssRR.invoke(live, color, depth, motion, albedo, specular, normal, rw, rh, ow, oh, mode, c, reset));
            if (t == 0 && mNvStatus != null) nvStatus = (String) mNvStatus.invoke(live); // this frame's reason, for the log
            return t;
        }
        catch (Throwable t) { nvStatus = "Ray Reconstruction: " + t; return 0; }
    }

    // ---- showing frames through Vulkan (VkLive.present, for Frame Generation)
    private static Method mPresent, mStopPresent, mPresentStatus;
    private static boolean presenting;
    public static String presentStatus = "";

    /** Called just before the game swaps its window: with Frame Generation on, its finished frame goes out through Vulkan. */
    public static void presentFrame(Minecraft mc) {
        boolean want = PathTracer.INSTANCE.frameGeneration && live != null && !liveFailed && mPresent != null
                && net.minecraft.client.renderer.OpenGlHelper.isFramebufferEnabled();
        if (!want) { if (presenting) stopPresent(mc); return; }
        net.minecraft.client.shader.Framebuffer fb = mc.getFramebuffer();
        boolean vsync = mc.gameSettings.enableVsync;
        try {
            boolean ok = (Boolean) withLwjgl3(() -> mPresent.invoke(live, fb.framebufferTexture, fb.framebufferTextureWidth, fb.framebufferTextureHeight, vsync));
            presentStatus = (String) mPresentStatus.invoke(live);
            if (ok && !presenting) org.lwjgl.opengl.Display.setVSyncEnabled(false); // Vulkan waits for the screen instead, if vsync is on
            if (!ok && presenting) org.lwjgl.opengl.Display.setVSyncEnabled(vsync);
            presenting = ok;
        } catch (Throwable t) { presentStatus = "Vulkan window: " + t; stopPresent(mc); }
    }

    private static void stopPresent(Minecraft mc) {
        presenting = false;
        try { if (live != null && mStopPresent != null) withLwjgl3(() -> mStopPresent.invoke(live)); } catch (Throwable ignored) {}
        org.lwjgl.opengl.Display.setVSyncEnabled(mc.gameSettings.enableVsync);
    }

    private static Method mSteps;
    /** The Vulkan side's CPU time per step (averages since the last reset), or "" when it isn't running. */
    public static String vkStepSummary(boolean reset) {
        if (live == null) return "";
        try { if (mSteps == null) mSteps = live.getClass().getMethod("stepSummary", boolean.class); return (String) mSteps.invoke(live, reset); }
        catch (Throwable t) { return t.toString(); }
    }

    public static boolean reflexOn() {
        try { return live != null && mReflexOn != null && (Boolean) mReflexOn.invoke(live); } catch (Throwable t) { return false; }
    }

    public static void reflexFrame(int phase) {
        if (live == null || mReflex == null) return;
        try { mReflex.invoke(live, phase); } catch (Throwable ignored) {}
    }

    private static int[] concat(int[] a, int[] b) { int[] c = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, c, a.length, b.length); return c; }

    private static void closeLive() throws Exception {
        mSteps = null;
        if (live != null) mClose.invoke(live);
        live = null;
    }
}
