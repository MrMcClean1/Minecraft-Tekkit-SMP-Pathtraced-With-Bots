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
    public static final int FLAG_CUTOUT = 4;
    public static final int FLAG_PIPE_UV = 8;     // a pipe: each box's long sides take the texture's middle half (the tube), stretched      // a modded full cube with see-through pixels (its leaves): Vulkan tests its texture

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
        int skip; // sides the model has no quad on (bit per side): not drawn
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
        boxList = new java.util.ArrayList<>();
        java.util.Arrays.fill(DYNAMIC, false);
        rowByLook.clear();
        freeRows.clear();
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
                    boolean needsWorld = b instanceof net.minecraft.block.BlockDoor || connects(b);
                    try { actual = st.getActualState(lone, BlockPos.ORIGIN); } catch (Throwable e) { needsWorld = true; }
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
                            // some mods (Forestry's biomass, juices) colour their fluid through the block's colour handler instead
                            if (c == 0xFFFFFF) try { int bc = mc.getBlockColors().colorMultiplier(st, null, null, 0); if (bc != -1) c = bc & 0xFFFFFF; } catch (Throwable ignored) {}
                            if (c != 0xFFFFFF) { tint = TINT_CONSTANT; tintMask = 63; constTint = c; }
                        } catch (Throwable ignored) {}
                        if (still >= 0) java.util.Arrays.fill(tex, still);
                    } else if (render == EnumBlockRenderType.INVISIBLE || render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) {
                        // drawn by a tile entity renderer (chests, signs' text, beds, modded machines): Minecraft draws them
                        // over the traced world (traced as boxes later, like Beta's block entities)
                        if (render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) BER_IDS.add(id);
                        shape = SKIP; skipped++;
                    } else {
                        boolean hasTe = false;
                        try { hasTe = b.hasTileEntity(st); } catch (Throwable ignored) {}
                        boolean cclTe = hasTe && model != null && model.getClass().getName().startsWith("codechicken.");
                        BlockCapture.Result cap = model != null && render == EnumBlockRenderType.MODEL && !cclTe ? BlockCapture.capture(ext, model) : null;
                        if (DEBUG_CAPTURE && meta == 0) BlockCapture.log(id, meta, st, cap);
                        net.minecraft.util.math.AxisAlignedBB bb = null;
                        try { bb = st.getBoundingBox(lone, BlockPos.ORIGIN); } catch (Throwable ignored) {}
                        // a model that needs its tile entity (Forge Multipart, ProjectRed, Chisels & Bits, machines that
                        // keep their facing there): traced block by block from the world (resolve), this row is the fallback
                        boolean missing = particle == 0 || (cap != null && hasMissing(cap));
                        // ...and a model that can't be read without a world (CodeChicken's models throw), read at each place
                        // ...and one whose look depends on the blocks next to it in a way a lone block can't show: a door's two
                        // halves each keep half of its state (the bottom has facing and open, the top the hinge), so on its own
                        // the bottom half came out as a whole block
                        if (render == EnumBlockRenderType.MODEL && (hasTe || cap == null || missing || needsWorld)) DYNAMIC[id] = true;
                        if (DEBUG_CAPTURE && meta == 0 && connects(b)) BetaPT.LOGGER.info("Joins its neighbours, read at each place: {} (dynamic {}, model quads {}, missing texture {}, render {})", b.getRegistryName(), DYNAMIC[id], cap == null ? -1 : cap.quads(), missing, render);
                        if (cap == null || cap.quads() == 0 || missing) {
                            // no model without its world (or one with Minecraft's missing texture): the item's model
                            BlockCapture.Result item = BlockCapture.captureItem(mc, b, st);
                            if (item != null && item.quads() > 0) { cap = item; if (particle == 0) java.util.Arrays.fill(tex, Math.max(0, item.faceTile()[1])); }
                        }
                        // still a face with Minecraft's missing texture (a model drawn with layered, connected or animated
                        // textures the capture can't follow): the block's particle texture, or another face's, instead of purple
                        if (cap != null && hasMissing(cap)) {
                            int fill = particle > 0 ? particle : 0;
                            if (fill == 0) for (int t : cap.faceTile()) if (t >= 0 && (t & 0xFFFF) != 0) { fill = t & 0xFFFF; break; }
                            if (fill == 0) try { fill = Math.max(0, Atlas.tileOf(shapes.getTexture(st))); } catch (Throwable ignored) {}
                            if (fill > 0) for (int k = 0; k < cap.faceTile().length; k++) if (cap.faceTile()[k] >= 0 && (cap.faceTile()[k] & 0xFFFF) == 0) cap.faceTile()[k] = fill;
                        }
                        Row r = new Row(tex);
                        r.parts = parts;
                        modelRow(mc, b, st, cap, bb, render, id, r);
                        if ((r.tex[1] & 0xFFFF) == 0 && r.shape != SKIP && (hasTe || cap == null)) { r.shape = SKIP; r.parts = java.util.Collections.emptyList(); } // nothing but the missing texture
                        if (r.shape == SKIP) skipped++; else if (cap != null && cap.quads() > 0) captured++;
                        if (r.parts.size() > 1) multi++;
                        shape = r.shape; tint = r.tint; tintMask = r.tintMask; flags = r.flags; constTint = r.constTint; parts = r.parts;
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
                for (Part p : parts) boxList.add(boxOf(p));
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
        // the rows of IDs no block uses: room for blocks traced from the world (resolve)
        for (int id = 1; id < Atlas.MAX_ID; id++) {
            Block b = Block.REGISTRY.getObjectById(id);
            if (b != null && Block.getIdFromBlock(b) == id && b != net.minecraft.init.Blocks.AIR) continue;
            for (int meta = 0; meta < 16; meta++) freeRows.add(id | meta << 12);
        }
        current = this;
        version++;
        int dyn = 0;
        for (boolean d : DYNAMIC) if (d) dyn++;
        BetaPT.LOGGER.info("Block table: {} block IDs traced from the world, {} spare rows", dyn, freeRows.size());
        BetaPT.LOGGER.info("Block table built for {} block states in {} ms ({} from models, {} multi-box shapes, {} boxes, {} drawn by tile entities or hidden)",
                counted, (System.nanoTime() - t0) / 1_000_000, captured, multi, boxList.size(), skipped);
    }


    /** One block state's row while it's worked out: shape, tint, flags, face tiles, boxes. */
    static final class Row {
        int shape = AIR, tint = TINT_NONE, tintMask, flags, constTint = 0xFFFFFF;
        final int[] tex;
        java.util.List<Part> parts;
        Row(int[] tex) { this.tex = tex; }
    }

    /** The table's entry for a packed state (id | meta << 12): entries go id * 16 + meta. */
    static int entry(int packed) { return (packed & 0xFFF) * 16 + (packed >> 12 & 15); }

    private static boolean hasMissing(BlockCapture.Result cap) {
        for (int t : cap.faceTile()) if ((t & 0xFFFF) == 0 && t >= 0) return true;
        return false;
    }

    private static boolean thinTinted;

    /** A model's row from its capture (r.tex holds the particle texture to start with). */
    private static void modelRow(Minecraft mc, Block b, IBlockState st, BlockCapture.Result cap, net.minecraft.util.math.AxisAlignedBB bb,
                                 EnumBlockRenderType render, int id, Row r) {
        int[] tex = r.tex;
        thinTinted = false;
        if (cap == null || cap.quads() == 0) {
            // drawn by a tile entity renderer (chests, signs, modded machines): its bounds, in its particle texture
            if (bb == null) r.shape = SKIP;
            else {
                r.parts = java.util.Collections.singletonList(new Part((float) bb.minX, (float) bb.minY, (float) bb.minZ, (float) bb.maxX, (float) bb.maxY, (float) bb.maxZ));
                r.shape = r.parts.get(0).full() ? CUBE : BOX;
                if (render == EnumBlockRenderType.ENTITYBLOCK_ANIMATED) BER_IDS.add(id);
            }
        } else {
            for (int side = 0; side < 6; side++)
                if (cap.faceTile()[side] >= 0) tex[side] = cap.faceTile()[side] & 0xFFFF | (cap.faceOrient()[side] & 7) << 16;
            if (b instanceof net.minecraft.block.BlockTorch) {
                int tile = tex[2] & 0xFFFF;
                if (tile == 0) for (int s = 0; s < 6; s++) if ((tex[s] & 0xFFFF) != 0) { tile = tex[s] & 0xFFFF; break; }
                java.util.Arrays.fill(tex, tile);
                r.parts = java.util.Collections.singletonList(torchPart(st));
                r.shape = BOX;
                r.flags |= FLAG_BOX_UV;
            } else if (b instanceof net.minecraft.block.BlockLever) {
                int baseTile = Math.max(0, Atlas.tileOf("minecraft:blocks/cobblestone"));
                int handleTile = Math.max(0, Atlas.tileOf("minecraft:blocks/lever"));
                java.util.Arrays.fill(tex, baseTile);
                r.parts = leverParts(st, handleTile);
                r.shape = BOX;
            } else {
            float[] dl = cap.diagLo, dh = cap.diagHi;
            String regName = String.valueOf(b.getRegistryName());
            boolean smallCross = dl != null && dh[0] > dl[0] && !regName.startsWith("minecraft:") && !regName.contains("torch") && !b.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("torch") && Math.max(dh[0] - dl[0], Math.max(dh[1] - dl[1], dh[2] - dl[2])) < 0.7f;
            if (cap.diagonal * 2 > cap.quads() && smallCross) {
                // a small slanted model (crystals, buds): its own size as a box in its texture, not a whole-block X
                if (cap.crossTile >= 0) java.util.Arrays.fill(tex, cap.crossTile);
                r.parts = java.util.Collections.singletonList(new Part(clamp01(dl[0]), clamp01(dl[1]), clamp01(dl[2]), clamp01(dh[0]), clamp01(dh[1]), clamp01(dh[2])));
                r.shape = BOX;
                r.flags |= FLAG_BOX_UV;
            } else if (cap.diagonal * 2 > cap.quads()) {
                r.shape = CROSS;
                if (cap.crossTile >= 0) java.util.Arrays.fill(tex, cap.crossTile);
            } else {
                java.util.List<Part> ps = new java.util.ArrayList<>();
                float[] fm = cap.frame; // a turned model: boxes in its own frame, not clamped to the block, turned back by m
                for (float[] box : cap.boxes()) {
                    int bTile = box.length > 6 ? (int) box[6] : -1;
                    int skip = box.length > 7 ? (int) box[7] : 0;
                    if (bTile >= 0) {
                        boolean differs = false;
                        for (int s = 0; s < 6; s++) if (((skip >> s) & 1) == 0 && (tex[s] & 0xFFFF) != bTile) { differs = true; break; }
                        if (!differs) bTile = -1;
                    }
                    Part q = fm != null ? new Part(box[0], box[1], box[2], box[3], box[4], box[5], IF_ALWAYS, bTile, fm, false)
                            : new Part(clamp01(box[0]), clamp01(box[1]), clamp01(box[2]), clamp01(box[3]), clamp01(box[4]), clamp01(box[5]), IF_ALWAYS, bTile);
                    q.skip = skip;
                    ps.add(q);
                }
                boolean thin = false;
                if (ps.isEmpty()) { ps.addAll(thinParts(cap.lone, fm)); thin = !ps.isEmpty(); }
                if (!cap.plates.isEmpty()) { // crops and other sheet-shaped models: a thin box per sheet
                    boolean onlySheets = ps.isEmpty() || thin;
                    for (Part q : thinParts(cap.plates, fm)) if (ps.size() < MAX_BOXES) ps.add(q);
                    if (onlySheets) thin = true;
                }
                thinTinted = thin;
                if (ps.isEmpty() && bb != null) ps.add(new Part((float) bb.minX, (float) bb.minY, (float) bb.minZ, (float) bb.maxX, (float) bb.maxY, (float) bb.maxZ));
                ps.sort((x, y) -> Float.compare((y.x1 - y.x0) * (y.y1 - y.y0) * (y.z1 - y.z0), (x.x1 - x.x0) * (x.y1 - x.y0) * (x.z1 - x.z0)));
                r.parts = ps;
                r.shape = ps.size() == 1 && ps.get(0).full() ? CUBE : ps.isEmpty() ? SKIP : BOX;
            }
            }
            if (cap.tintedFaces != 0 || (r.shape == CROSS && cap.tintIndex >= 0)) {
                // a thin plate (vines) shows its plate's tinted face on every side of its box
                r.tintMask = r.shape == CROSS || thinTinted ? 63 : cap.tintedFaces;
                int[] kind = tintOf(mc, b, st, cap.tintIndex);
                r.tint = kind[0]; r.constTint = kind[1];
                if (r.tint == TINT_NONE) r.tintMask = 0;
            }
        }
        // faces drawn in layers (AE2's terminal and monitor screens: three tinted layers; modded machines' overlays):
        // flattened into one tile with each layer's colour, so the screen isn't just its first (dark) layer
        String rn0 = String.valueOf(b.getRegistryName());
        if (cap != null && cap.layers != null && !rn0.startsWith("minecraft:"))
            for (int s = 0; s < 6; s++) {
                int[] ls = cap.layers[s];
                if (ls == null) continue;
                int[] rgb = new int[ls.length];
                boolean biome = false;
                for (int i = 0; i < ls.length; i++) {
                    int ti = cap.layerTints[s][i], c = 0xFFFFFF;
                    if (ti >= 0) {
                        int[] kind = tintOf(mc, b, st, ti);
                        if (kind[0] == TINT_GRASS || kind[0] == TINT_FOLIAGE) { biome = true; break; } // grass sides: the biome's colour stays live
                        if (kind[0] == TINT_CONSTANT) c = kind[1];
                    }
                    rgb[i] = c;
                }
                if (biome) continue;
                int comp = Atlas.composite(ls, rgb);
                if (comp < 0) continue;
                tex[s] = comp | (tex[s] & 0x70000);
                r.tintMask &= ~(1 << s);
            }
        // pipes (BuildCraft, Logistics Pipes, Additional Pipes): their textures draw the tube in the middle half, and the
        // models map that half onto every part. Placed by position the parts showed the texture's see-through edges,
        // so pipes came out as yellow or black cages
        String rn = String.valueOf(b.getRegistryName());
        if (!rn.startsWith("minecraft:") && rn.contains("pipe") && r.shape == BOX) r.flags |= FLAG_PIPE_UV;
        BlockRenderLayer layer = BlockRenderLayer.SOLID;
        try { layer = b.getRenderLayer(); } catch (Throwable ignored) {}
        if (layer == BlockRenderLayer.TRANSLUCENT) r.flags |= FLAG_TRANSLUCENT;
        else if ((layer == BlockRenderLayer.CUTOUT || layer == BlockRenderLayer.CUTOUT_MIPPED) && r.shape == CUBE) r.flags |= FLAG_CUTOUT;
    }

    // ---- blocks traced from the world, one by one (DYNAMIC) ----

    /**
     * A modded block whose look comes from its neighbours (getActualState of its own: BuildCraft's quarry frames,
     * connected pipes, fences and beams): on its own it's a plain box, so it's read at each place like a door.
     * Vanilla's connecting blocks (fences, panes, walls, redstone) have their own shapes in the tracer.
     */
    private static final java.util.Map<Class<?>, Boolean> CONNECTS = new java.util.HashMap<>();
    private static final java.util.Set<Block> TOLD = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /** Once per block: why its look at a place couldn't be read (it's drawn with its plain row instead). */
    static void why(Block b, String reason) { if (TOLD.add(b)) BetaPT.LOGGER.info("Traced look at a place not read for {}: {}", b.getRegistryName(), reason); }

    public static boolean connects(Block b) {
        if (b.getRegistryName() == null || "minecraft".equals(b.getRegistryName().getNamespace())) return false;
        // only blocks with join-the-neighbour properties (connected_up, north, east...): the others that override it
        // (facing from a tile entity, stairs' shape) are read at each place already or look right on their own
        boolean joins = false;
        for (net.minecraft.block.properties.IProperty<?> pr : b.getBlockState().getProperties())
            if (pr.getValueClass() == Boolean.class && pr.getName().toLowerCase(java.util.Locale.ROOT).matches("(connected_?|conn_?|connection_?)?(north|south|east|west|up|down)")) { joins = true; break; }
        if (!joins) return false;
        return CONNECTS.computeIfAbsent(b.getClass(), c -> {
            for (java.lang.reflect.Method m : c.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length != 3 || m.getReturnType() != IBlockState.class || p[0] != IBlockState.class
                        || p[1] != net.minecraft.world.IBlockAccess.class || p[2] != BlockPos.class || m.getName().equals("getExtendedState")) continue;
                if (m.getDeclaringClass() != Block.class) return true; // getActualState overridden
            }
            return false;
        });
    }

    /** Block IDs whose look comes from their tile entity: VoxelWorld.read asks resolve() for each one it meets. */
    public static final boolean[] DYNAMIC = new boolean[Atlas.MAX_ID];
    /** The table the tracers use now (resolve adds rows to it). */
    public static volatile BlockTable current;
    /** Bumped whenever rows or boxes are added; VkBridge sends the table again when it changes. */
    public volatile int version;
    private java.util.ArrayList<float[]> boxList = new java.util.ArrayList<>();
    private final java.util.ArrayDeque<Integer> freeRows = new java.util.ArrayDeque<>();
    private final java.util.HashMap<String, Integer> rowByLook = new java.util.HashMap<>();
    private boolean infoDirty, boxesDirty;
    private int dirtyLo = Integer.MAX_VALUE, dirtyHi = -1;
    public static int dynamicRows() { BlockTable t = current; return t == null ? 0 : t.rowByLook.size(); }

    /**
     * The row a block with a tile entity is traced as at this place: its model with the world around it (the parts
     * a Forge Multipart holds, a machine's facing, a chiselled block's bits), as an extra row in the IDs no block
     * uses (about 1,000 x 16 in Tekkit). Blocks that look the same share a row. Render thread only.
     */
    public static int resolve(net.minecraft.world.World w, BlockPos pos, IBlockState st, int packed) {
        BlockTable t = current;
        if (t == null || w == null) return packed;
        try { return t.resolveRow(w, pos, st, packed); } catch (Throwable e) { return packed; }
    }

    private int resolveRow(net.minecraft.world.World w, BlockPos pos, IBlockState st, int packed) {
        Minecraft mc = Minecraft.getMinecraft();
        Block b = st.getBlock();
        // only a tile entity that already exists: asking the world for one would make it (some mods' blocks can't be
        // made on the client and print an error every time, e.g. Project Red machines)
        if (b.hasTileEntity(st)) {
            net.minecraft.world.chunk.Chunk ch = w.getChunkProvider().getLoadedChunk(pos.getX() >> 4, pos.getZ() >> 4);
            if (ch == null || ch.getTileEntity(pos, net.minecraft.world.chunk.Chunk.EnumCreateEntityType.CHECK) == null) return packed;
        }
        IBlockState actual = st.getActualState(w, pos);
        IBlockState ext = b.getExtendedState(actual, w, pos);
        net.minecraft.client.renderer.block.model.IBakedModel model = mc.getBlockRendererDispatcher().getBlockModelShapes().getModelForState(actual);
        java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> quads = new java.util.ArrayList<>();
        long rand = net.minecraft.util.math.MathHelper.getPositionRandom(pos);
        try {
            for (BlockRenderLayer layer : BlockRenderLayer.values()) {
                if (!b.canRenderInLayer(actual, layer)) continue;
                net.minecraftforge.client.ForgeHooksClient.setRenderLayer(layer);
                for (net.minecraft.util.EnumFacing f : net.minecraft.util.EnumFacing.values()) quads.addAll(model.getQuads(ext, f, rand));
                quads.addAll(model.getQuads(ext, null, rand));
            }
        } finally {
            net.minecraftforge.client.ForgeHooksClient.setRenderLayer(null);
        }
        if (quads.isEmpty()) { why(b, "no quads from its model here"); return packed; } // nothing from the model here: what the table already has (its tile entity renderer's bounds)
        BlockCapture.Result cap = BlockCapture.capture(quads);
        if (cap == null || hasMissing(cap)) { why(b, cap == null ? "its quads couldn't be read" : "its model has the missing texture"); return packed; }
        int base = packed & 0xFFFF;
        int[] tex = new int[6];
        System.arraycopy(cpuInfo, entry(base) * INTS + 1, tex, 0, 6);
        net.minecraft.util.math.AxisAlignedBB bb = null;
        try { bb = actual.getBoundingBox(w, pos); } catch (Throwable ignored) {}
        Row r = new Row(tex);
        r.parts = java.util.Collections.singletonList(new Part(0, 0, 0, 1, 1, 1));
        modelRow(mc, b, actual, cap, bb, EnumBlockRenderType.MODEL, base & 0xFFF, r);
        if (r.shape == SKIP) r.parts = java.util.Collections.emptyList();
        if (r.parts.size() > MAX_BOXES) r.parts = r.parts.subList(0, MAX_BOXES);
        StringBuilder key = new StringBuilder();
        key.append(base).append(':').append(r.shape).append(',').append(r.tint).append(',').append(r.tintMask).append(',').append(r.flags).append(',').append(r.constTint);
        for (int v : tex) key.append(',').append(v);
        for (Part p : r.parts) key.append('|').append(p.x0).append(',').append(p.y0).append(',').append(p.z0).append(',').append(p.x1).append(',').append(p.y1).append(',').append(p.z1);
        String k = key.toString();
        Integer have = rowByLook.get(k);
        if (have != null) return have;
        // the same as the table's own row: no extra row needed
        if (sameAsRow(base, r)) { rowByLook.put(k, base); return base; }
        Integer row = freeRows.poll();
        if (row == null) { why(b, "every spare row is used"); return packed; } // every spare row used: the plain row
        int o = entry(row) * INTS;
        cpuInfo[o] = r.shape | r.tint << 4 | r.tintMask << 8 | r.flags << 16;
        System.arraycopy(tex, 0, cpuInfo, o + 1, 6);
        cpuInfo[o + 7] = r.parts.size() | boxList.size() << 4;
        cpuInfo[o + 8] = r.constTint;
        for (Part p : r.parts) boxList.add(boxOf(p));
        PROPS[row] = PROPS[base];
        if (r.shape != CUBE) PROPS[row] &= 15; // not a full cube: light gets through
        LUM[row & 0xFFF] = LUM[base & 0xFFF];
        BlockPalette.RGB[row & 0xFFF] = BlockPalette.RGB[base & 0xFFF];
        rowByLook.put(k, row);
        dirtyLo = Math.min(dirtyLo, entry(row)); dirtyHi = Math.max(dirtyHi, entry(row));
        infoDirty = true;
        if (!r.parts.isEmpty()) boxesDirty = true;
        return row;
    }

    private boolean sameAsRow(int base, Row r) {
        int o = entry(base) * INTS;
        if (cpuInfo[o] != (r.shape | r.tint << 4 | r.tintMask << 8 | r.flags << 16) || cpuInfo[o + 8] != r.constTint) return false;
        for (int i = 0; i < 6; i++) if (cpuInfo[o + 1 + i] != r.tex[i]) return false;
        int n = cpuInfo[o + 7] & 15, first = cpuInfo[o + 7] >>> 4;
        if (n != r.parts.size()) return false;
        for (int i = 0; i < n; i++) {
            float[] a = boxList.get(first + i), c = boxOf(r.parts.get(i));
            for (int k = 0; k < 20; k++) if (a[k] != c[k]) return false;
        }
        return true;
    }

    private static float[] boxOf(Part p) {
        // min.w = condition (+16 if the texture follows the box), max.w = texture tile + 1 (0 = the
        // block's own faces), then the tilt matrix rows with the pivot in .w (all zero = no tilt)
        float[] box = new float[20];
        System.arraycopy(new float[]{p.x0, p.y0, p.z0, p.cond + (p.boxUv ? 16 : 0) + p.skip * 32, p.x1, p.y1, p.z1, p.tile + 1}, 0, box, 0, 8);
        if (p.m != null) System.arraycopy(p.m, 0, box, 8, 12);
        return box;
    }

    /** Sends rows and boxes added since the last frame to the GPU. Render thread, once a frame. */
    public void flush() {
        if (!infoDirty && !boxesDirty) return;
        if (infoDirty && dirtyHi >= 0) {
            IntBuffer part = BufferUtils.createIntBuffer((dirtyHi - dirtyLo + 1) * INTS);
            part.put(cpuInfo, dirtyLo * INTS, (dirtyHi - dirtyLo + 1) * INTS).flip();
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, infoBuffer);
            GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, (long) dirtyLo * INTS * 4, part);
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        }
        if (boxesDirty) {
            float[] all = new float[Math.max(1, boxList.size()) * 20];
            for (int i = 0; i < boxList.size(); i++) System.arraycopy(boxList.get(i), 0, all, i * 20, 20);
            cpuBoxes = all;
            FloatBuffer fb = BufferUtils.createFloatBuffer(all.length);
            fb.put(all).flip();
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, boxBuffer);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, fb, GL15.GL_STATIC_DRAW);
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        }
        infoDirty = boxesDirty = false;
        dirtyLo = Integer.MAX_VALUE; dirtyHi = -1;
        version++;
    }

    private static float clamp01(float v) { return Math.max(0, Math.min(1, v)); }

    /** 1.12.2's torch geometry (torch.json / torch_wall.json): one 2x10x2 stick, tilted 22.5 degrees on a wall. */
    private static Part torchPart(IBlockState st) {
        net.minecraft.util.EnumFacing f = net.minecraft.util.EnumFacing.UP;
        try {
            if (st.getPropertyKeys().contains(net.minecraft.block.BlockTorch.FACING)) f = st.getValue(net.minecraft.block.BlockTorch.FACING);
        } catch (Throwable ignored) {}
        float w = 1 / 16f, len = 10 / 16f, py = 3.5f / 16f;
        float s = (float) Math.sin(Math.toRadians(22.5)), c = (float) Math.cos(Math.toRadians(22.5));
        switch (f) {
            case EAST:  return stick(w, 0, len, new float[]{c, -s, 0, 0f,   s, c, 0, py, 0, 0, 1, 0.5f}, -1);
            case WEST:  return stick(w, 0, len, new float[]{c,  s, 0, 1f,  -s, c, 0, py, 0, 0, 1, 0.5f}, -1);
            case SOUTH: return stick(w, 0, len, new float[]{1,  0, 0, 0.5f, 0, c, s, py, 0, -s, c, 0f}, -1);
            case NORTH: return stick(w, 0, len, new float[]{1,  0, 0, 0.5f, 0, c, -s, py, 0, s, c, 1f}, -1);
            default:    return new Part(7 / 16f, 0, 7 / 16f, 9 / 16f, len, 9 / 16f, IF_ALWAYS, -1, null, true);
        }
    }

    /** 1.12.2's lever geometry (lever.json / lever_off.json): cobblestone base plate plus 45-degree handle stick. */
    private static java.util.List<Part> leverParts(IBlockState st, int handleTile) {
        net.minecraft.block.BlockLever.EnumOrientation o = net.minecraft.block.BlockLever.EnumOrientation.UP_Z;
        boolean on = false;
        try {
            if (st.getPropertyKeys().contains(net.minecraft.block.BlockLever.FACING)) o = st.getValue(net.minecraft.block.BlockLever.FACING);
            if (st.getPropertyKeys().contains(net.minecraft.block.BlockLever.POWERED)) on = st.getValue(net.minecraft.block.BlockLever.POWERED);
        } catch (Throwable ignored) {}
        float w = 1 / 16f, len = 10 / 16f, h = 3 / 16f, p0 = 4 / 16f, p1 = 12 / 16f, q0 = 5 / 16f, q1 = 11 / 16f;
        double s = Math.sin(Math.toRadians(45)), c = Math.cos(Math.toRadians(45));
        java.util.List<Part> list = new java.util.ArrayList<>(2);
        switch (o) {
            case EAST:
                list.add(new Part(0, p0, q0, h, p1, q1));
                list.add(stick(w, 0, len, pointAlong(c, on ? -s : s, 0, 1 / 16f, 0.5f, 0.5f), handleTile));
                break;
            case WEST:
                list.add(new Part(1 - h, p0, q0, 1, p1, q1));
                list.add(stick(w, 0, len, pointAlong(-c, on ? -s : s, 0, 15 / 16f, 0.5f, 0.5f), handleTile));
                break;
            case SOUTH:
                list.add(new Part(q0, p0, 0, q1, p1, h));
                list.add(stick(w, 0, len, pointAlong(0, on ? -s : s, c, 0.5f, 0.5f, 1 / 16f), handleTile));
                break;
            case NORTH:
                list.add(new Part(q0, p0, 1 - h, q1, p1, 1));
                list.add(stick(w, 0, len, pointAlong(0, on ? -s : s, -c, 0.5f, 0.5f, 15 / 16f), handleTile));
                break;
            case UP_X:
                list.add(new Part(p0, 0, q0, p1, h, q1));
                list.add(stick(w, 0, len, pointAlong(on ? s : -s, c, 0, 0.5f, 1 / 16f, 0.5f), handleTile));
                break;
            case DOWN_Z:
                list.add(new Part(q0, 1 - h, p0, q1, 1, p1));
                list.add(stick(w, 0, len, pointAlong(0, -c, on ? -s : s, 0.5f, 15 / 16f, 0.5f), handleTile));
                break;
            case DOWN_X:
                list.add(new Part(p0, 1 - h, q0, p1, 1, q1));
                list.add(stick(w, 0, len, pointAlong(on ? s : -s, -c, 0, 0.5f, 15 / 16f, 0.5f), handleTile));
                break;
            default: // UP_Z
                list.add(new Part(q0, 0, p0, q1, h, p1));
                list.add(stick(w, 0, len, pointAlong(0, c, on ? -s : s, 0.5f, 1 / 16f, 0.5f), handleTile));
                break;
        }
        return list;
    }

    /** Faces with nothing opposite them (ladders, rails, vines, carpets' tops): a thin box against each. */
    private static java.util.List<Part> thinParts(java.util.List<float[]> faces, float[] fm) {
        java.util.List<Part> out = new java.util.ArrayList<>();
        for (float[] f : faces) {
            int axis = (int) f[0];
            float t = 1 / 128f, plane = f[2];
            float lo = Math.max(0, Math.min(1 - t, f[1] > 0 ? plane - t : plane)), hi = lo + t;
            float[] a = new float[3], c = new float[3];
            a[axis] = lo; c[axis] = hi;
            int a0 = axis == 0 ? 1 : 0, a1 = axis == 2 ? 1 : 2;
            a[a0] = f[3]; c[a0] = f[5]; a[a1] = f[4]; c[a1] = f[6];
            Part p = fm != null ? new Part(a[0], a[1], a[2], c[0], c[1], c[2], IF_ALWAYS, -1, fm, false)
                    : new Part(clamp01(a[0]), clamp01(a[1]), clamp01(a[2]), clamp01(c[0]), clamp01(c[1]), clamp01(c[2]));
            p.skip = 63 & ~(axis == 1 ? 3 : axis == 2 ? 12 : 48);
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
