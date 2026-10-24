package com.mrmcclean.betapt.render;

import com.mrmcclean.betapt.BetaPT;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL43;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * One average colour per block ID and metadata, from each block state's particle texture
 * (so it follows whatever resource pack is active), and the tracers' copy of the textures (Atlas).
 *
 * Only used by the M2 debug map. M3 replaces it with real per-pixel texturing.
 * Grass, leaves and tall grass are stored grey in terrain.png and tinted green at
 * draw time by Beta, so we apply a fixed green here.
 */
public final class BlockPalette {
    private int buffer;
    /** M8b: each block's average colour (meta 0) as 0xRRGGBB, for the Vulkan probe. */
    public static final int[] RGB = new int[Atlas.MAX_ID];
    /**
     * M9: the texture pack's LabPBR maps for terrain.png (terrain_s.png: smoothness, F0/metal, glow;
     * terrain_n.png: bump normals), as ARGB scaled to the atlas size, or null when the pack has none.
     */
    public static int[] PBR_S, PBR_N;
    private int pbrSTex, pbrNTex;
    public int pbrSpecular() { return pbrSTex; }
    public int pbrNormal() { return pbrNTex; }
    public static boolean hasPbr() { return PBR_S != null || PBR_N != null; }

    /** An RGBA8 texture from ARGB pixels (nearest filtering), reusing tex if given. */
    private static int texture(int tex, int[] argb, int w, int h) {
        if (tex == 0) tex = GL11.glGenTextures();
        ByteBuffer b = BufferUtils.createByteBuffer(w * h * 4);
        for (int c : argb) b.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
        b.flip();
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, b);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        return tex;
    }

    /** M8c: terrain.png as ARGB pixels, for the Vulkan tracer. */
    public static int[] ATLAS;
    public static int ATLAS_W, ATLAS_H;

    public int buffer() { return buffer; }

    public void build(Minecraft mc) {
        ByteBuffer px = Atlas.build(mc);
        int w = Atlas.COLS * Atlas.TILE, h = Atlas.gridRows * Atlas.TILE, tile = Atlas.TILE;
        ATLAS_W = w;
        ATLAS_H = h;
        ATLAS = new int[w * h];
        for (int i = 0; i < w * h; i++)
            ATLAS[i] = (px.get(i * 4 + 3) & 255) << 24 | (px.get(i * 4) & 255) << 16 | (px.get(i * 4 + 1) & 255) << 8 | (px.get(i * 4 + 2) & 255);
        // M9 LabPBR maps: not read from 1.12 resource packs yet ("none" = flat normal, no specular)
        PBR_S = null; PBR_N = null;
        pbrSTex = texture(pbrSTex, new int[]{0xFF000000}, 1, 1);
        pbrNTex = texture(pbrNTex, new int[]{0xFF8080FF}, 1, 1);

        net.minecraft.client.renderer.BlockModelShapes shapes = mc.getBlockRendererDispatcher().getBlockModelShapes();
        FloatBuffer colors = BufferUtils.createFloatBuffer(Atlas.MAX_ID * 16 * 4);
        for (int id = 0; id < Atlas.MAX_ID; id++) {
            Block block = Block.REGISTRY.getObjectById(id);
            boolean real = block != null && Block.getIdFromBlock(block) == id && id != 0;
            for (int meta = 0; meta < 16; meta++) {
                float[] c = {0, 0, 0, 0};
                if (real) {
                    int t = 0;
                    try { t = Math.max(0, Atlas.tileOf(shapes.getTexture(block.getStateFromMeta(meta)))); } catch (Throwable ignored) {}
                    c = average(px, w, tile, t);
                    if (id == 2 || id == 18 || id == 31 || id == 161) { // grass block top, leaves, tall grass: tinted grey textures
                        c[0] *= 0.55f; c[1] *= 0.85f; c[2] *= 0.40f;
                    }
                }
                if (meta == 0) RGB[id] = (Math.min(255, (int) (c[0] * 255)) << 16) | (Math.min(255, (int) (c[1] * 255)) << 8) | Math.min(255, (int) (c[2] * 255));
                colors.put(c);
            }
        }
        colors.flip();
        if (buffer == 0) buffer = GL15.glGenBuffers();
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, buffer);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, colors, GL15.GL_STATIC_DRAW);
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        BetaPT.LOGGER.info("Block palette built ({}x{} grid)", w, h);
    }

    private static float[] average(ByteBuffer px, int w, int tile, int t) {
        int ox = (t & (Atlas.COLS - 1)) * tile, oy = (t >> Atlas.SHIFT) * tile;
        if (t < 0 || (oy + tile) * w * 4 > px.capacity()) return new float[]{0.5f, 0.5f, 0.5f, 1}; // tile outside the atlas
        float r = 0, g = 0, b = 0;
        int n = 0;
        for (int y = 0; y < tile; y++) {
            for (int x = 0; x < tile; x++) {
                int i = ((oy + y) * w + ox + x) * 4;
                int a = px.get(i + 3) & 255;
                if (a < 128) continue;
                r += (px.get(i) & 255) / 255f;
                g += (px.get(i + 1) & 255) / 255f;
                b += (px.get(i + 2) & 255) / 255f;
                n++;
            }
        }
        if (n == 0) return new float[]{0, 0, 0, 0};
        return new float[]{r / n, g / n, b / n, 1};
    }
}
