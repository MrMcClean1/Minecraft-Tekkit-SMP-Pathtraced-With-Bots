package com.mrmcclean.betapt.render;

import com.mrmcclean.betapt.BetaPT;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL43;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Everything the shader needs to know about each block state, for all 4096 IDs x 16
 * metadata values (1.12's Block.BLOCK_STATE_IDS): what shape it is, which grid tile (Atlas) each of its 6 faces
 * uses, whether those faces get the biome grass/leaf tint, and its boxes if it isn't a full cube. Built from each
 * state's baked model (BlockCapture), so modded and resource-packed blocks follow automatically.
 *
 * Shapes the tracer understands:
 *   CUBE   full block
 *   CROSS  two diagonal planes (flowers, tall grass, saplings, sugar cane, crops, fire, cobweb)
 *   BOX    one or more boxes smaller than the block (M6: up to 12 per block, so stairs are
 *          two boxes, a fence is a post plus bars, a lever is a base plus a handle...)
 *   LIQUID water and lava, see-through with a lowered surface
 *
 * A box can carry a condition, checked by the shader against the neighbouring blocks, so
 * shapes that depend on their surroundings (fence bars, portal orientation) need no
 * per-block data on the GPU: e.g. "only if the block to the west is the same block".
 * A box can also use its own texture tile (the lever's cobblestone base).
 */
public final class BlockTable {
    public static final int AIR = 0, CUBE = 1, CROSS = 2, BOX = 3, LIQUID = 4, SKIP = 5;
    // tint types: which biome colour multiplies the tinted faces
    public static final int TINT_NONE = 0, TINT_GRASS = 1, TINT_FOLIAGE = 2, TINT_SPRUCE = 3, TINT_BIRCH = 4, TINT_CONSTANT = 5;
    // flags
    public static final int FLAG_TRANSLUCENT = 1; // blend and keep going (water, ice)
    public static final int FLAG_BOX_UV = 2;      // texture follows the box, not the block (torches)
    public static final int FLAG_CUTOUT = 4;      // a modded full cube with see-through pixels (its leaves): Vulkan tests its texture

    private static final int ENTRIES = Atlas.MAX_ID * 16; // 4096 IDs x 16 metadata
    private static final int INTS = 9; // info, 6 face textures, box count + first box, a constant tint colour
    public static final int MAX_BOXES = 12;
    private static final int BED = 26;
    private static final boolean DEBUG_TEXTURES = Boolean.getBoolean("betapt.debugTextures");
    private static final boolean DEBUG_CAPTURE = Boolean.getBoolean("betapt.debugCapture");
    /** betapt.captureBlocks=false turns BlockCapture off (falls back to texture numbers and class-name shapes). */
    private static final boolean CAPTURE = !"false".equals(System.getProperty("betapt.captureBlocks"));
    private static final java.util.List<String> TURNED = new java.util.ArrayList<>(); // the current block's capture, for partsFor

    // box conditions (see class comment)
    public static final int IF_ALWAYS = 0, IF_SAME_WEST = 1, IF_SAME_EAST = 2, IF_SAME_NORTH = 3, IF_SAME_SOUTH = 4,
            IF_SAME_EAST_OR_WEST = 5, IF_NOT_SAME_EAST_OR_WEST = 6,
            // pipes and cables: an arm toward a neighbour they'd join (the same block, a modded block, a chest or furnace)
            IF_JOINS_WEST = 7, IF_JOINS_EAST = 8, IF_JOINS_NORTH = 9, IF_JOINS_SOUTH = 10, IF_JOINS_DOWN = 11, IF_JOINS_UP = 12;

    /**
     * One box: corners, when it applies, an optional texture tile, and optionally a tilt.
     *
     * A tilted box (wall torch, lever handle) is stored as a plain box in its own little
     * coordinate system plus the 3x3 matrix M and pivot that take a block-space point
     * there: local = M * (point - pivot). The shader moves the ray into that system, hits
     * the plain box, and turns the surface normal back. boxUv: the texture follows the
     * box (centred on a stick) instead of the block.
     */
    private static final class Part {
        final float x0, y0, z0, x1, y1, z1; final int cond, tile; final float[] m; final boolean boxUv;
        Part(float x0, float y0, float z0, float x1, float y1, float z1, int cond, int tile, float[] m, boolean boxUv) {
            this.x0 = x0; this.y0 = y0; this.z0 = z0; this.x1 = x1; this.y1 = y1; this.z1 = z1; this.cond = cond; this.tile = tile; this.m = m; this.boxUv = boxUv;
        }
        Part(float x0, float y0, float z0, float x1, float y1, float z1, int cond, int tile) { this(x0, y0, z0, x1, y1, z1, cond, tile, null, false); }
        Part(float x0, float y0, float z0, float x1, float y1, float z1) { this(x0, y0, z0, x1, y1, z1, IF_ALWAYS, -1); }
        Part(float[] b) { this(b[0], b[1], b[2], b[3], b[4], b[5]); }
        boolean full() { return x0 == 0 && y0 == 0 && z0 == 0 && x1 == 1 && y1 == 1 && z1 == 1 && cond == IF_ALWAYS && m == null; }
    }

    /** A stick of half-width w and the given length along its own y axis, starting at 'start' below its pivot. */
    private static Part stick(float w, float start, float length, float[] m, int tile) {
        return new Part(-w, start, -w, w, start + length, w, IF_ALWAYS, tile, m, true);
    }

    /** Shear: x and z drift by sx, sz per block of height above the pivot (Beta's slanted wall torch). */
    private static float[] shear(float sx, float sz, float px, float py, float pz) {
        return new float[]{1, -sx, 0, px, 0, 1, 0, py, 0, -sz, 1, pz};
    }

    /** Rotation that points the box's y axis along direction h (lever handle). Rows of M are the local axes. */
    private static float[] pointAlong(double hx, double hy, double hz, float px, float py, float pz) {
        double l = Math.sqrt(hx * hx + hy * hy + hz * hz); hx /= l; hy /= l; hz /= l;
        double rx = Math.abs(hz) < 0.9 ? 0 : 1, rz = Math.abs(hz) < 0.9 ? 1 : 0; // reference axis not parallel to h
        double ax = hy * rz, ay = hz * rx - hx * rz, az = -hy * rx;               // a = h x ref
        double al = Math.sqrt(ax * ax + ay * ay + az * az); ax /= al; ay /= al; az /= al;
        double bx = ay * hz - az * hy, by = az * hx - ax * hz, bz = ax * hy - ay * hx; // b = a x h
        return new float[]{(float) ax, (float) ay, (float) az, px, (float) hx, (float) hy, (float) hz, py, (float) bx, (float) by, (float) bz, pz};
    }

    private int infoBuffer, boxBuffer;

    public int infoBuffer() { return infoBuffer; }
    public int boxBuffer() { return boxBuffer; }

    /** M8c: the same table on the CPU side, for the Vulkan tracer's mesher. */
    public int[] cpuInfo;
    public float[] cpuBoxes;

    /** Per packed state (id | meta << 12): light level 0-15 (bits 0-3) and whether it's an opaque cube (bit 4). */
    private static final byte[] PROPS = new byte[ENTRIES];
    /** Per packed state: the packed state the tracers treat it as (leaves without their decay bits). */
    private static final short[] VISIBLE = new short[ENTRIES];
    /** Per block ID: brightest light of its states (bits 0-3) and its average colour (bits 8-31, 0xRRGGBB << 8). */
    public static final int[] LUM = new int[Atlas.MAX_ID];
    static { for (int i = 0; i < ENTRIES; i++) VISIBLE[i] = (short) i; }

    /** Light level (0-15) of a packed state id | meta << 12. */
    public static int luminance(int packed) { return PROPS[packed & 0xFFFF] & 15; }
    /** True if a packed state is a full opaque cube (light can't get through). */
    public static boolean opaque(int packed) { return (PROPS[packed & 0xFFFF] & 16) != 0; }
    /** What the tracers see of a packed state (VoxelWorld's change check). */
    public static int visible(int packed) { return VISIBLE[packed & 0xFFFF] & 0xFFFF; }

    /** A world with just the one block at the origin (air elsewhere), for shapes that would read their neighbours. */
    private static final class Lone implements net.minecraft.world.IBlockAccess {
        IBlockState state;
        @Override public net.minecraft.tileentity.TileEntity getTileEntity(BlockPos pos) { return null; }
        @Override public int getCombinedLight(BlockPos pos, int lightValue) { return 15 << 20 | 15 << 4; }
        @Override public IBlockState getBlockState(BlockPos pos) { return pos.equals(BlockPos.ORIGIN) ? state : net.minecraft.init.Blocks.AIR.getDefaultState(); }
        @Override public boolean isAirBlock(BlockPos pos) { return !pos.equals(BlockPos.ORIGIN) || state.getMaterial() == net.minecraft.block.material.Material.AIR; }
        @Override public net.minecraft.world.biome.Biome getBiome(BlockPos pos) { return net.minecraft.init.Biomes.PLAINS; }
        @Override public int getStrongPower(BlockPos pos, net.minecraft.util.EnumFacing direction) { return 0; }
        @Override public net.minecraft.world.WorldType getWorldType() { return net.minecraft.world.WorldType.DEFAULT; }
        @Override public boolean isSideSolid(BlockPos pos, net.minecraft.util.EnumFacing side, boolean _default) { return _default; }
    }

    public void build() {
        Minecraft mc = Minecraft.getMinecraft();
        Lone lone = new Lone();
        IntBuffer info = BufferUtils.createIntBuffer(ENTRIES * INTS);
        // boxes are stored one after another; each entry's info word 7 says where its run starts (see below)
        java.util.ArrayList<float[]> boxList = new java.util.ArrayList<>();
        int counted = 0, multi = 0, captured = 0, skipped = 0;
        long t0 = System.nanoTime();
        net.minecraft.client.renderer.BlockModelShapes shapes = mc.getBlockRendererDispatcher().getBlockModelShapes();
        int grassTile = Atlas.tileOf("minecraft:blocks/grass_top");
        for (int id = 0; id < Atlas.MAX_ID; id++) {
            Block b = Block.REGISTRY.getObjectById(id);
            boolean real = b != null && Block.getIdFromBlock(b) == id && id != 0;
            int lumMax = 0;
            for (int meta = 0; meta < 16; meta++) {
                int shape = AIR, tint = TINT_NONE, tintMask = 0, flags = 0, constTint = 0xFFFFFF;
                int[] tex = new int[6];
                java.util.List<Part> parts = java.util.Collections.singletonList(new Part(0, 0, 0, 1, 1, 1));
                IBlockState st = null;
                if (real) {
                    try { st = b.getStateFromMeta(meta); } catch (Throwable e) { st = null; }
                    // a meta the block doesn't use maps to another meta's state: that one is built under its own number
                    if (st != null && Block.BLOCK_STATE_IDS.get(st) != (id << 4 | meta) && meta != 0) st = null;
                }
                if (st != null) {
                    lone.state = st;
                    try { PROPS[id | meta << 12] = (byte) (Math.min(15, Math.max(0, st.getLightValue(lone, BlockPos.ORIGIN))) | (st.isOpaqueCube() ? 16 : 0)); } catch (Throwable ignored) {}
                    lumMax = Math.max(lumMax, PROPS[id | meta << 12] & 15);
                    if (b instanceof net.minecraft.block.BlockLeaves) VISIBLE[id | meta << 12] = (short) (id | (meta & 3) << 12);
                    counted++;
                    EnumBlockRenderType render;
                    try { render = st.getRenderType(); } catch (Throwable e) { render = EnumBlockRenderType.MODEL; }
                    IBlockState actual = st;
                    try { actual = st.getActualState(lone, BlockPos.ORIGIN); } catch (Throwable ignored) {}
                    IBlockState ext = actual;
                    try { ext = b.getExtendedState(actual, lone, BlockPos.ORIGIN); } catch (Throwable ignored) {}
                    net.minecraft.client.renderer.block.model.IBakedModel model = null;
                    try { model = shapes.getModelForState(actual); } catch (Throwable ignored) {}
                    int particle = -1;
                    try { particle = Atlas.tileOf(model != null ? model.getParticleTexture() : shapes.getTexture(st)); } catch (Throwable ignored) {}
                    if (particle <= 0) try { particle = Atlas.tileOf(shapes.getTexture(st)); } catch (Throwable ignored) {}
                    if (particle < 0) particle = 0;
                    java.util.Arrays.fill(tex, particle);
                    if (st.getMaterial() == net.minecraft.block.material.Material.AIR) shape = AIR;
                    else if (render == EnumBlockRenderType.LIQUID || b instanceof net.minecraftforge.fluids.IFluidBlock) {
                        shape = LIQUID;
                        int level = meta >= 8 ? 0 : meta;
                        parts = java.util.Collections.singletonList(new Part(0, 0, 0, 1, 1f - (level + 1) / 9f, 1));
                        // see-through: vanilla water, and modded fluids drawn in the translucent layer. Oil and the like are opaque
                        // even when their material is water (BuildCraft's): as water they showed the sky's reflection in grey patches
                        if ((st.getMaterial() == net.minecraft.block.material.Material.WATER && !(b instanceof net.minecraftforge.fluids.IFluidBlock))
                                || b.getRenderLayer() == BlockRenderLayer.TRANSLUCENT) flags |= FLAG_TRANSLUCENT;
                        // still water's texture: the model has none (the fluid renderer draws it)
                        int still = Atlas.tileOf(st.getMaterial() == net.minecraft.block.material.Material.LAVA ? "minecraft:blocks/lava_still" : "minecraft:blocks/water_still");
                        if (b instanceof net.minecraftforge.fluids.IFluidBlock) try {
                            // a modded fluid (oil, fuel, molten metals): its texture is grey and the game tints it with the fluid's colour
                            net.minecraftforge.fluids.Fluid fl = ((net.minecraftforge.fluids.IFluidBlock) b).getFluid();
                            int t = Atlas.tileOf(fl.getStill().toString());
                            if (t >= 0) still = t;
                            int c = fl.getColor() & 0xFFFFFF;
                            if (c != 0xFFFFFF) { tint = TINT_CONSTANT; tintMask = 63; constTint = c; }
                        } catch (Throwable ignored) {}
                        if (still >= 0) java.util.Arrays.fill(tex, still);
                    } else if (render == EnumBlockRenderType.INVISIBLE || render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) {
                        // drawn by a tile entity renderer (chests, signs' text, beds, modded machines): Minecraft draws them
                        // over the traced world (traced as boxes later, like Beta's block entities)
                        if (render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) BER_IDS.add(id);
                        shape = SKIP; skipped++;
                    } else {
                        BlockCapture.Result cap = model != null && render == EnumBlockRenderType.MODEL ? BlockCapture.capture(ext, model) : null;
                        if (DEBUG_CAPTURE && meta == 0) BlockCapture.log(id, meta, st, cap);
                        net.minecraft.util.math.AxisAlignedBB bb = null;
                        try { bb = st.getBoundingBox(lone, BlockPos.ORIGIN); } catch (Throwable ignored) {}
                        if (cap == null || cap.quads() == 0) {
                            // drawn by a tile entity renderer (chests, signs, modded machines): its bounds, in its particle texture
                            if (bb == null) { shape = SKIP; skipped++; }
                            else {
                                parts = java.util.Collections.singletonList(new Part((float) bb.minX, (float) bb.minY, (float) bb.minZ, (float) bb.maxX, (float) bb.maxY, (float) bb.maxZ));
                                shape = parts.get(0).full() ? CUBE : BOX;
                                if (render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) BER_IDS.add(id);
                            }
                        } else {
                            captured++;
                            for (int side = 0; side < 6; side++)
                                if (cap.faceTile()[side] >= 0) tex[side] = cap.faceTile()[side] & 0xFFFF | (cap.faceOrient()[side] & 7) << 16;
                            if (cap.diagonal * 2 > cap.quads()) {
                                shape = CROSS;
                                if (cap.crossTile >= 0) java.util.Arrays.fill(tex, cap.crossTile);
                            } else {
                                java.util.List<Part> ps = new java.util.ArrayList<>();
                                for (float[] box : cap.boxes()) ps.add(new Part(clamp01(box[0]), clamp01(box[1]), clamp01(box[2]), clamp01(box[3]), clamp01(box[4]), clamp01(box[5]), IF_ALWAYS, -1));
                                if (ps.isEmpty()) ps.addAll(thinParts(cap));
                                if (ps.isEmpty() && bb != null) ps.add(new Part((float) bb.minX, (float) bb.minY, (float) bb.minZ, (float) bb.maxX, (float) bb.maxY, (float) bb.maxZ));
                                ps.sort((x, y) -> Float.compare((y.x1 - y.x0) * (y.y1 - y.y0) * (y.z1 - y.z0), (x.x1 - x.x0) * (x.y1 - x.y0) * (x.z1 - x.z0)));
                                parts = ps;
                                shape = ps.size() == 1 && ps.get(0).full() ? CUBE : ps.isEmpty() ? SKIP : BOX;
                                if (ps.size() > 1) multi++;
                            }
                            if (cap.tintedFaces != 0 || (shape == CROSS && cap.tintIndex >= 0)) {
                                tintMask = shape == CROSS ? 63 : cap.tintedFaces;
                                int[] kind = tintOf(mc, b, st, cap.tintIndex);
                                tint = kind[0]; constTint = kind[1];
                                if (tint == TINT_NONE) tintMask = 0;
                            }
                        }
                        BlockRenderLayer layer = BlockRenderLayer.SOLID;
                        try { layer = b.getRenderLayer(); } catch (Throwable ignored) {}
                        if (layer == BlockRenderLayer.TRANSLUCENT) flags |= FLAG_TRANSLUCENT;
                        else if ((layer == BlockRenderLayer.CUTOUT || layer == BlockRenderLayer.CUTOUT_MIPPED) && shape == CUBE) flags |= FLAG_CUTOUT;
                    }
                    // grass block: its side is the dirt side; the shader lays the tinted overlay (uGrassOverlay) over it
                    if (b == net.minecraft.init.Blocks.GRASS) { tint = TINT_GRASS; tintMask = 1 << 1; if (grassTile >= 0) tex[1] = grassTile; tex[0] = Math.max(0, Atlas.tileOf("minecraft:blocks/dirt")); }
                }
                if (shape == AIR || shape == SKIP) parts = java.util.Collections.emptyList();
                if (parts.size() > MAX_BOXES) parts = parts.subList(0, MAX_BOXES);
                info.put(shape | tint << 4 | tintMask << 8 | flags << 16);
                info.put(tex);
                info.put(parts.size() | boxList.size() << 4); // box count (up to 12), and the first box's index
                info.put(constTint);
                for (Part p : parts) {
                    // min.w = condition (+16 if the texture follows the box), max.w = texture tile + 1 (0 = the
                    // block's own faces), then the tilt matrix rows with the pivot in .w (all zero = no tilt)
                    float[] box = new float[20];
                    System.arraycopy(new float[]{p.x0, p.y0, p.z0, p.cond + (p.boxUv ? 16 : 0), p.x1, p.y1, p.z1, p.tile + 1}, 0, box, 0, 8);
                    if (p.m != null) System.arraycopy(p.m, 0, box, 8, 12);
                    boxList.add(box);
                }
            }
            LUM[id] = lumMax | (BlockPalette.RGB[id] & 0xFFFFFF) << 8;
        }
        FloatBuffer boxes = BufferUtils.createFloatBuffer(Math.max(1, boxList.size()) * 20);
        for (float[] box : boxList) boxes.put(box);
        if (boxList.isEmpty()) boxes.put(new float[20]);
        info.flip();
        boxes.flip();
        cpuInfo = new int[info.remaining()];
        info.get(cpuInfo);
        info.rewind();
        cpuBoxes = new float[boxes.remaining()];
        boxes.get(cpuBoxes);
        boxes.rewind();
        if (infoBuffer != 0) { GL15.glDeleteBuffers(infoBuffer); GL15.glDeleteBuffers(boxBuffer); }
        infoBuffer = upload(info, null);
        boxBuffer = upload(null, boxes);
        BetaPT.LOGGER.info("Block table built for {} block states in {} ms ({} from models, {} multi-box shapes, {} boxes, {} drawn by tile entities or hidden)",
                counted, (System.nanoTime() - t0) / 1_000_000, captured, multi, boxList.size(), skipped);
    }

    private static float clamp01(float v) { return Math.max(0, Math.min(1, v)); }

    /** Faces with nothing opposite them (ladders, rails, vines, carpets' tops): a thin box against each. */
    private static java.util.List<Part> thinParts(BlockCapture.Result cap) {
        java.util.List<Part> out = new java.util.ArrayList<>();
        for (float[] f : cap.lone) {
            int axis = (int) f[0];
            float t = 1 / 32f, plane = f[2];
            float lo = Math.max(0, Math.min(1 - t, f[1] > 0 ? plane - t : plane)), hi = lo + t;
            float[] a = new float[3], c = new float[3];
            a[axis] = lo; c[axis] = hi;
            int a0 = axis == 0 ? 1 : 0, a1 = axis == 2 ? 1 : 2;
            a[a0] = f[3]; c[a0] = f[5]; a[a1] = f[4]; c[a1] = f[6];
            Part p = new Part(clamp01(a[0]), clamp01(a[1]), clamp01(a[2]), clamp01(c[0]), clamp01(c[1]), clamp01(c[2]));
            boolean dup = false;
            for (Part q : out) if (Math.abs(q.x0 - p.x0) + Math.abs(q.y0 - p.y0) + Math.abs(q.z0 - p.z0) + Math.abs(q.x1 - p.x1) + Math.abs(q.y1 - p.y1) + Math.abs(q.z1 - p.z1) < 1e-3f) dup = true;
            if (!dup && out.size() < MAX_BOXES) out.add(p);
        }
        return out;
    }

    /**
     * Which colour a tinted model is multiplied by: the biome's grass or foliage colour (traced per column), or one
     * fixed colour (spruce and birch leaves, lily pads, modded blocks). {tint type, constant colour}.
     */
    private static int[] tintOf(Minecraft mc, Block b, IBlockState st, int tintIndex) {
        if (b instanceof net.minecraft.block.BlockGrass || b instanceof net.minecraft.block.BlockTallGrass || b instanceof net.minecraft.block.BlockDoublePlant
                || b instanceof net.minecraft.block.BlockVine || b instanceof net.minecraft.block.BlockReed) return new int[]{TINT_GRASS, 0xFFFFFF};
        net.minecraft.world.World w = mc.world;
        if (w != null && mc.player != null) {
            BlockPos p = new BlockPos(mc.player);
            int c;
            try { c = mc.getBlockColors().colorMultiplier(st, w, p, Math.max(0, tintIndex)); } catch (Throwable e) { c = -1; }
            int g = net.minecraft.world.biome.BiomeColorHelper.getGrassColorAtPos(w, p), f = net.minecraft.world.biome.BiomeColorHelper.getFoliageColorAtPos(w, p);
            if ((c & 0xFFFFFF) == (f & 0xFFFFFF)) return new int[]{TINT_FOLIAGE, 0xFFFFFF};
            if ((c & 0xFFFFFF) == (g & 0xFFFFFF)) return new int[]{TINT_GRASS, 0xFFFFFF};
            if (c != -1 && (c & 0xFFFFFF) != 0xFFFFFF) return new int[]{TINT_CONSTANT, c & 0xFFFFFF};
        }
        int c;
        try { c = mc.getBlockColors().colorMultiplier(st, null, null, Math.max(0, tintIndex)); } catch (Throwable e) { c = -1; }
        if (c != -1 && (c & 0xFFFFFF) != 0xFFFFFF) return new int[]{TINT_CONSTANT, c & 0xFFFFFF};
        return new int[]{TINT_NONE, 0xFFFFFF};
    }

    /** True if any of these grid tiles has a pixel the alpha test drops (alpha 0.1 or less). */
    private static boolean hasHoles(int[] tiles) {
        int[] atlas = BlockPalette.ATLAS;
        if (atlas == null || BlockPalette.ATLAS_W < 16) return false;
        int ts = Atlas.TILE;
        for (int t : tiles) {
            int x0 = (t & (Atlas.COLS - 1)) * ts, y0 = ((t & 0xFFFF) >> Atlas.SHIFT) * ts;
            if (y0 + ts > BlockPalette.ATLAS_H) continue;
            for (int y = 0; y < ts; y++)
                for (int x = 0; x < ts; x++)
                    if ((atlas[(y0 + y) * BlockPalette.ATLAS_W + x0 + x] >>> 24) <= 25) return true;
        }
        return false;
    }

    /** IDs drawn by a tile entity renderer (chests, modded machines): EntityCapture records their boxes each frame. */
    public static final java.util.Set<Integer> BER_IDS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static int upload(IntBuffer ints, FloatBuffer floats) {
        int buf = GL15.glGenBuffers();
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, buf);
        if (ints != null) GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, ints, GL15.GL_STATIC_DRAW);
        else GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, floats, GL15.GL_STATIC_DRAW);
        GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        return buf;
    }
}
