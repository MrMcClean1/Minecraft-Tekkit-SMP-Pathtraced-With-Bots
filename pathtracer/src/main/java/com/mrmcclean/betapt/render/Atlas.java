package com.mrmcclean.betapt.render;

import com.mrmcclean.betapt.BetaPT;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1.12 packs every block texture into one big atlas (TextureMap, often 4096 or 8192 pixels square with 200 mods),
 * wherever each fits, at whatever size the texture is. The tracers want a grid instead: 16 tiles wide, one 16 x 16
 * tile per texture (tile t at column t % 16, row t / 16), as Beta's terrain.png was. This builds that grid on the GPU
 * (a framebuffer blit per texture, scaled to the tile; 128 tiles wide, as 20,000 textures 16 wide would be taller than
 * the 16384 pixels a GPU texture can be), keeps the animated ones (water, lava, fire, portals, modded
 * machines) copied over every other frame, and answers "which tile is under this texture coordinate" for the block
 * table, which reads the block models' texture coordinates.
 */
public final class Atlas {
    private Atlas() {}

    /** Highest block ID + 1 the tracers handle: 12 bits, as 1.12 (and Forge) allows 4096 block IDs. */
    public static final int MAX_ID = 4096;
    /** Pixels per tile in the grid, and tiles per row (a power of two: the shaders split a tile number by bits). */
    public static final int TILE = 16, COLS = 128, SHIFT = 7;
    /** The grid texture (0 = not built), its rows of 16 tiles. */
    public static int gridTexture;
    public static int gridRows = 1;
    /** Set when the game atlas was rebuilt (resource reload, F3+T): the palette and table are rebuilt with it. */
    public static volatile boolean stale;

    private static int builtAtlas, builtW, builtH, readFbo, drawFbo, frame;
    private static int[] copies = new int[0]; // per animated tile: srcX, srcY, srcW, srcH, dstX, dstY
    private static TextureAtlasSprite[] animSprites = new TextureAtlasSprite[0]; // the sprite of each copy
    private static int[] animLast = new int[0];                                  // its frame when last copied (-1: copy)
    private static java.lang.reflect.Field frameField, tickField, metaField;
    private static long lastCopyTick = Long.MIN_VALUE;
    private static int copyCount;
    private static int[] cells;               // grid tile per 8 x 8 atlas pixels, -1 none
    private static float[] tileUv = new float[0]; // each tile's sprite in Minecraft's atlas: min u, v, max u, v
    /** The sprite's texture-coordinate rectangle in Minecraft's atlas (null if no such tile). */
    public static float[] tileUv(int t) { return t < 0 || t * 4 + 3 >= tileUv.length ? null : new float[]{tileUv[t * 4], tileUv[t * 4 + 1], tileUv[t * 4 + 2], tileUv[t * 4 + 3]}; }
    private static int cellsW, cellsH;
    private static final java.util.IdentityHashMap<TextureAtlasSprite, Integer> TILES = new java.util.IdentityHashMap<>();
    private static final java.util.HashMap<String, Integer> BY_NAME = new java.util.HashMap<>();

    @SuppressWarnings("unchecked")
    private static Map<String, TextureAtlasSprite> sprites(TextureMap map) {
        return net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(TextureMap.class, map, "field_94252_e"); // mapUploadedSprites
    }

    /** Builds the grid from the block atlas. Returns its RGBA pixels (COLS * 16 wide, gridRows * 16 high), read back for the CPU side. */
    public static ByteBuffer build(Minecraft mc) {
        TextureMap map = mc.getTextureMapBlocks();
        int atlas = map.getGlTextureId();
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
        int aw = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int ah = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        builtAtlas = atlas; builtW = aw; builtH = ah; stale = false;

        List<TextureAtlasSprite> list = new ArrayList<>(sprites(map).values());
        list.sort((a, b) -> a.getIconName().compareTo(b.getIconName()));
        TextureAtlasSprite missing = map.getMissingSprite();
        list.remove(missing);
        list.add(0, missing); // tile 0: the purple "no texture" square
        TILES.clear(); BY_NAME.clear();
        int n = list.size();
        float[] uvs = new float[n * 4];
        // room after the sprites for tiles made here: faces drawn in tinted layers, flattened into one (composite)
        gridRows = Math.max(1, (n + COMPOSITE_ROOM + COLS - 1) / COLS);
        nextComposite = n; compositeEnd = gridRows * COLS; COMPOSITES.clear(); pendingRects.clear(); pendingPx.clear();
        int gw = COLS * TILE, gh = gridRows * TILE;
        cellsW = Math.max(1, aw / 8); cellsH = Math.max(1, ah / 8);
        cells = new int[cellsW * cellsH];
        java.util.Arrays.fill(cells, -1);

        if (gridTexture == 0) gridTexture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, gridTexture);
        GlSafe.unpack(4);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, gw, gh, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);

        int[] cp = new int[n * 6];
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[16];
        int cpn = 0;
        bindFbos(atlas);
        for (int t = 0; t < n; t++) {
            TextureAtlasSprite s = list.get(t);
            TILES.put(s, t);
            uvs[t * 4] = s.getMinU(); uvs[t * 4 + 1] = s.getMinV(); uvs[t * 4 + 2] = s.getMaxU(); uvs[t * 4 + 3] = s.getMaxV();
            BY_NAME.put(s.getIconName(), t);
            int sx = s.getOriginX(), sy = s.getOriginY(), sw = s.getIconWidth(), sh = s.getIconHeight();
            if (sw <= 0 || sh <= 0 || sx < 0 || sy < 0 || sx + sw > aw || sy + sh > ah) continue;
            int dx = (t & (COLS - 1)) * TILE, dy = (t >> SHIFT) * TILE;
            GL30.glBlitFramebuffer(sx, sy, sx + sw, sy + sh, dx, dy, dx + TILE, dy + TILE, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            for (int cy = sy / 8; cy < Math.min(cellsH, (sy + sh + 7) / 8); cy++)
                for (int cx = sx / 8; cx < Math.min(cellsW, (sx + sw + 7) / 8); cx++) cells[cy * cellsW + cx] = t;
            if (s.hasAnimationMetadata() || s.getFrameCount() > 1) {
                cp[cpn * 6] = sx; cp[cpn * 6 + 1] = sy; cp[cpn * 6 + 2] = sw; cp[cpn * 6 + 3] = sh; cp[cpn * 6 + 4] = dx; cp[cpn * 6 + 5] = dy;
                if (sprites.length <= cpn) sprites = java.util.Arrays.copyOf(sprites, Math.max(16, cpn * 2));
                sprites[cpn] = s; cpn++;
            }
        }
        unbindFbos();
        tileUv = uvs;
        copies = cp; copyCount = cpn;
        animSprites = java.util.Arrays.copyOf(sprites, cpn);
        animLast = new int[cpn]; java.util.Arrays.fill(animLast, -1);

        ByteBuffer px = BufferUtils.createByteBuffer(gw * gh * 4);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, gridTexture);
        GlSafe.pack(1);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, px);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        BetaPT.LOGGER.info("Block textures: {} sprites from the {}x{} atlas into a {}x{} grid ({} animated)", n, aw, ah, gw, gh, cpn);
        if (Boolean.getBoolean("betapt.debugAtlas")) dump(px, gw, gh);
        return px;
    }

    // ---- composite tiles: a face drawn as several layers (each with its own tint) flattened into one tile
    private static final int COMPOSITE_ROOM = 1024;
    private static int nextComposite, compositeEnd;
    private static final Map<String, Integer> COMPOSITES = new java.util.HashMap<>();
    private static final List<int[]> pendingRects = new ArrayList<>(), pendingPx = new ArrayList<>();

    /**
     * One tile made from these tiles drawn in order, each multiplied by its colour (RGB, 0xFFFFFF for none), see-through
     * pixels (alpha 10% or less) skipped as the cut-out layer does. Its number, or -1 (no room, or no CPU copy yet).
     * Render thread only: it goes into the OpenGL grid at once and to Vulkan's copy with the next frame.
     */
    public static int composite(int[] tiles, int[] rgb) {
        int[] atlas = BlockPalette.ATLAS;
        if (atlas == null || gridTexture == 0) return -1;
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < tiles.length; i++) k.append(tiles[i]).append('/').append(Integer.toHexString(rgb[i])).append(',');
        Integer have = COMPOSITES.get(k.toString());
        if (have != null) return have;
        if (nextComposite >= compositeEnd) return -1;
        int aw = BlockPalette.ATLAS_W;
        int[] px = new int[TILE * TILE];
        for (int i = 0; i < tiles.length; i++) {
            int tl = tiles[i] & 0xFFFF, sx = (tl & (COLS - 1)) * TILE, sy = (tl >> SHIFT) * TILE;
            if ((sy + TILE) * aw > atlas.length) continue;
            int c = rgb[i], cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
            for (int y = 0; y < TILE; y++) for (int x = 0; x < TILE; x++) {
                int s = atlas[(sy + y) * aw + sx + x], a = s >>> 24;
                if (a <= 25) continue;
                int r = (s >> 16 & 255) * cr / 255, g = (s >> 8 & 255) * cg / 255, b = (s & 255) * cb / 255;
                int d = px[y * TILE + x], da = d >>> 24;
                if (a >= 250 || da == 0) { px[y * TILE + x] = Math.max(a, da) << 24 | r << 16 | g << 8 | b; continue; }
                int dr = d >> 16 & 255, dg = d >> 8 & 255, db = d & 255;
                px[y * TILE + x] = Math.max(a, da) << 24 | (r * a + dr * (255 - a)) / 255 << 16 | (g * a + dg * (255 - a)) / 255 << 8 | (b * a + db * (255 - a)) / 255;
            }
        }
        int t = nextComposite++;
        int dx = (t & (COLS - 1)) * TILE, dy = (t >> SHIFT) * TILE;
        if ((dy + TILE) * aw > atlas.length) return -1;
        for (int y = 0; y < TILE; y++) System.arraycopy(px, y * TILE, atlas, (dy + y) * aw + dx, TILE);
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, gridTexture);
        GlSafe.unpack(4);
        java.nio.IntBuffer ib = BufferUtils.createIntBuffer(px.length); ib.put(px).flip();
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, dx, dy, TILE, TILE, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, ib);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        synchronized (pendingRects) { pendingRects.add(new int[]{dx, dy, TILE, TILE}); pendingPx.add(px); }
        COMPOSITES.put(k.toString(), t);
        return t;
    }

    /** Composite tiles made since the last call, for Vulkan's copy of the grid: {rects, pixels} or null. */
    static int[][] drainComposites() {
        synchronized (pendingRects) {
            if (pendingRects.isEmpty()) return null;
            int n = pendingRects.size();
            int[] rects = new int[n * 4], px = new int[n * TILE * TILE];
            for (int i = 0; i < n; i++) { System.arraycopy(pendingRects.get(i), 0, rects, i * 4, 4); System.arraycopy(pendingPx.get(i), 0, px, i * TILE * TILE, TILE * TILE); }
            pendingRects.clear(); pendingPx.clear();
            return new int[][]{rects, px};
        }
    }

    private static int prevRead, prevDraw;

    private static void bindFbos(int atlas) {
        if (readFbo == 0) { readFbo = GL30.glGenFramebuffers(); drawFbo = GL30.glGenFramebuffers(); }
        prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
        GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, atlas, 0);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, gridTexture, 0);
    }

    private static void unbindFbos() {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
    }

    /** The grid tile a block model's texture coordinate lands on (the atlas's u, v), or -1. */
    public static int tileAtUV(double u, double v) {
        if (cells == null || u < 0 || v < 0 || u >= 1 || v >= 1) return -1;
        return cells[(int) (v * cellsH) * cellsW + (int) (u * cellsW)];
    }

    /** The grid tile of a sprite (-1 if it isn't in the block atlas). */
    public static int tileOf(TextureAtlasSprite s) {
        Integer t = s == null ? null : TILES.get(s);
        return t == null ? -1 : t;
    }

    /** The grid tile of a texture by name ("minecraft:blocks/grass_side_overlay"), -1 if none. */
    public static int tileOf(String name) {
        Integer t = BY_NAME.get(name);
        return t == null ? -1 : t;
    }

    /** The animated tiles in the grid: x, y per tile. */
    public static int[] animatedTiles() {
        int[] out = new int[copyCount * 2];
        for (int i = 0; i < copyCount; i++) { out[i * 2] = copies[i * 6 + 4]; out[i * 2 + 1] = copies[i * 6 + 5]; }
        return out;
    }

    /** The texture the tracers sample, with the animated tiles copied over from the game atlas every other frame. */
    public static int terrainTexture(Minecraft mc) {
        int atlas = mc.getTextureMapBlocks().getGlTextureId();
        if (gridTexture == 0) return atlas;
        if ((frame & 31) == 0 && (atlas != builtAtlas
                || org.lwjgl.opengl.GL45.glGetTextureLevelParameteri(atlas, 0, GL11.GL_TEXTURE_WIDTH) != builtW
                || org.lwjgl.opengl.GL45.glGetTextureLevelParameteri(atlas, 0, GL11.GL_TEXTURE_HEIGHT) != builtH)) stale = true;
        if (stale) { frame++; return gridTexture; }
        frame++;
        // Animated tiles change at most once a game tick (TextureMap.updateAnimations), and most of them far less often
        // (a frame lasts several ticks): copy only the sprites whose frame changed, once per tick. Copying all of them
        // (1,279 in Tekkit) every other frame was over a thousand blits a frame, several ms of the game's own thread.
        long tick = mc.world != null ? mc.world.getTotalWorldTime() : frame;
        if (tick != lastCopyTick && copyCount > 0) {
            lastCopyTick = tick;
            boolean bound = false;
            for (int i = 0; i < copyCount; i++) {
                int f = frameOf(animSprites[i]);
                if (f == animLast[i] && f != Integer.MIN_VALUE) continue;
                animLast[i] = f;
                if (!bound) { bindFbos(atlas); bound = true; }
                int sx = copies[i * 6], sy = copies[i * 6 + 1], sw = copies[i * 6 + 2], sh = copies[i * 6 + 3], dx = copies[i * 6 + 4], dy = copies[i * 6 + 5];
                GL30.glBlitFramebuffer(sx, sy, sx + sw, sy + sh, dx, dy, dx + TILE, dy + TILE, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            }
            if (bound) unbindFbos();
        }
        return gridTexture;
    }

    /** The sprite's current animation frame (with its tick within the frame for interpolated ones), or MIN_VALUE: always copy. */
    private static int frameOf(TextureAtlasSprite s) {
        try {
            if (frameField == null) {
                frameField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(TextureAtlasSprite.class, "frameCounter", "field_110973_g");
                tickField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(TextureAtlasSprite.class, "tickCounter", "field_110983_h");
                metaField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(TextureAtlasSprite.class, "animationMetadata", "field_110982_k");
            }
            int f = frameField.getInt(s);
            // interpolated ones (water, lava) blend between frames every tick
            Object m = metaField.get(s);
            if (m instanceof net.minecraft.client.resources.data.AnimationMetadataSection && ((net.minecraft.client.resources.data.AnimationMetadataSection) m).isInterpolate())
                return f * 1000 + tickField.getInt(s);
            return f;
        } catch (Throwable t) { return Integer.MIN_VALUE; }
    }

    private static void dump(ByteBuffer px, int w, int h) {
        try {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) {
                    int o = (y * w + x) * 4;
                    img.setRGB(x, y, (px.get(o + 3) & 255) << 24 | (px.get(o) & 255) << 16 | (px.get(o + 1) & 255) << 8 | (px.get(o + 2) & 255));
                }
            javax.imageio.ImageIO.write(img, "png", new java.io.File(Minecraft.getMinecraft().gameDir, "betapt-grid.png"));
        } catch (Throwable t) { BetaPT.LOGGER.warn("grid dump failed", t); }
    }
}
