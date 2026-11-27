package com.mrmcclean.betapt.render;

import com.mrmcclean.betapt.BetaPT;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.util.EnumFacing;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads what a block looks like from its baked model (the quads Minecraft would draw for it, in block space): each
 * face's texture from the texture coordinates actually drawn, and the shape from pairs of opposite faces (a box is
 * the space between a face and the one looking the other way). Modded blocks with JSON or OBJ models then trace as
 * they look in the game. Blocks drawn only by a tile entity renderer have no quads (null).
 */
public final class BlockCapture {
    private BlockCapture() {}

    static String lastFailure = "";
    private static float[] verts = new float[5 * 4096];
    private static int count;

    public static void vertex(double x, double y, double z, double u, double v) {
        if (count * 5 + 5 > verts.length) { if (verts.length >= 5 * 65536) return; verts = java.util.Arrays.copyOf(verts, verts.length * 2); }
        int o = count * 5;
        verts[o] = (float) x; verts[o + 1] = (float) y; verts[o + 2] = (float) z; verts[o + 3] = (float) u; verts[o + 4] = (float) v;
        count++;
    }

    /** What a capture found: a tile per Beta face (0 down, 1 up, 2 north, 3 south, 4 west, 5 east; -1 none) and boxes. */
    public static final class Result {
        final int[] faceTile, faceOrient; final List<float[]> boxes; final int quads;
        /** Faces (bit per side) with a tinted quad (biome colour), and how many quads aren't axis-aligned (crosses). */
        public int tintedFaces, diagonal, tintIndex = -1, crossTile = -1;
        /** Faces with no face looking the other way over the same rectangle: {axis, dir, plane, a0, b0, a1, b1, tile}. */
        public List<float[]> lone = new ArrayList<>();
        /** Two-sided flat sheets inside the block (one entry per sheet, same layout as lone). */
        public List<float[]> plates = new ArrayList<>();
        /** Rows of the turn from block space into the model's own frame, each followed by that axis of the pivot, or null. */
        public float[] frame;
        /** Bounds of the slanted quads (a cross's size: a small crystal isn't a full-size X). */
        public float[] diagLo, diagHi;
        /** Per side, the tiles drawn over each other on that face (in drawing order) and each one's tint index, or null. */
        public int[][] layers, layerTints;
        Result(int[] faceTile, List<float[]> boxes, int quads, int[] faceOrient) { this.faceTile = faceTile; this.boxes = boxes; this.quads = quads; this.faceOrient = faceOrient; }
        public int[] faceTile() { return faceTile; }
        public int[] faceOrient() { return faceOrient; }
        public List<float[]> boxes() { return boxes; }
        public int quads() { return quads; }
    }

    private static int[] qTint = new int[64];
    private static final List<float[]> layerSrc = new ArrayList<>();

    /** The tracers' texture position on a face for a point on it (pathtrace.comp's faceUV, ChunkMesher.faceUV). */
    private static float[] faceUV(int face, float x, float y, float z) {
        switch (face) {
            case 0: case 1: return new float[]{x, z};
            case 2: return new float[]{1 - x, 1 - y};
            case 3: return new float[]{x, 1 - y};
            case 4: return new float[]{z, 1 - y};
            default: return new float[]{1 - z, 1 - y};
        }
    }

    /**
     * How a drawn quad's texture sits on its face compared with faceUV: bit 1 swaps u and v, bit 2 flips u, bit 4
     * flips v (after the swap). StationAPI models can turn a face's texture (BuildCraft's Builder and Architect Table
     * tops), which the tracers otherwise drew the default way round.
     */
    private static int orientation(int side, int o) {
        float[] e0 = faceUV(side, verts[o], verts[o + 1], verts[o + 2]);
        double suu = 0, suv = 0, svu = 0, svv = 0; // d(actual u, v) against d(expected u, v), summed over the edges
        for (int k = 1; k < 4; k++) {
            int p = o + k * 5;
            float[] e = faceUV(side, verts[p], verts[p + 1], verts[p + 2]);
            double deu = e[0] - e0[0], dev = e[1] - e0[1], dau = verts[p + 3] - verts[o + 3], dav = verts[p + 4] - verts[o + 4];
            suu += dau * deu; suv += dau * dev; svu += dav * deu; svv += dav * dev;
        }
        boolean swap = Math.abs(suv) > Math.abs(suu);
        double du = swap ? suv : suu, dv = swap ? svu : svv;
        return (swap ? 1 : 0) | (du < 0 ? 2 : 0) | (dv < 0 ? 4 : 0);
    }

    /** The quads of a block state's model (all sides plus the general ones), as BlockCapture's vertices. Null if none. */
    static Result capture(IBlockState state, IBakedModel model) {
        List<BakedQuad> all = new ArrayList<>();
        try {
            for (EnumFacing f : EnumFacing.values()) all.addAll(model.getQuads(state, f, 0L));
            all.addAll(model.getQuads(state, null, 0L));
        } catch (Throwable e) {
            lastFailure = e.toString();
            return null;
        }
        return capture(all);
    }

    /** The quads of an item's model (a block's inventory look), or null. */
    static Result captureItem(net.minecraft.client.Minecraft mc, net.minecraft.block.Block b, IBlockState st) {
        try {
            net.minecraft.item.Item it = net.minecraft.item.Item.getItemFromBlock(b);
            if (it == net.minecraft.init.Items.AIR) return null;
            net.minecraft.item.ItemStack is = new net.minecraft.item.ItemStack(it, 1, b.damageDropped(st));
            IBakedModel m = mc.getRenderItem().getItemModelWithOverrides(is, null, null);
            Result r = capture(null, m);
            if (r != null) for (int t : r.faceTile) if (t == 0) return null; // the item is missing its texture too
            return r;
        } catch (Throwable e) {
            lastFailure = e.toString();
            return null;
        }
    }

    /** As capture(state, model), for quads already collected (a block in the world, every layer it draws in). */
    static Result capture(List<BakedQuad> all) {
        count = 0;
        lastFailure = "no quads";
        int tinted = 0, diagonal = 0, tintIndex = -1;
        float[] diagLo = {9, 9, 9}, diagHi = {-9, -9, -9};
        if (qTint.length < all.size()) qTint = new int[Math.max(64, all.size() * 2)];
        for (BakedQuad q : all) {
            int[] d = q.getVertexData();
            net.minecraft.client.renderer.vertex.VertexFormat fmt = q.getFormat();
            int stride = fmt.getIntegerSize(), uvo = fmt.getUvOffsetById(0) / 4;
            if (d.length < stride * 4) continue;
            int first = count;
            for (int k = 0; k < 4; k++) {
                int o = k * stride;
                vertex(Float.intBitsToFloat(d[o]), Float.intBitsToFloat(d[o + 1]), Float.intBitsToFloat(d[o + 2]),
                        Float.intBitsToFloat(d[o + uvo]), Float.intBitsToFloat(d[o + uvo + 1]));
            }
            qTint[first / 4] = q.hasTintIndex() ? q.getTintIndex() : -1;
            if (q.hasTintIndex()) {
                // the base layer's tint (the lowest index): an overlay's (Forestry's fruit on leaves, index 1) would
                // colour the whole block in the fruit's colour
                tintIndex = tintIndex < 0 ? q.getTintIndex() : Math.min(tintIndex, q.getTintIndex());
                EnumFacing f = q.getFace();
                if (f != null) tinted |= 1 << side(f);
            }
            int o = first * 5;
            float ax = verts[o + 5] - verts[o], ay = verts[o + 6] - verts[o + 1], az = verts[o + 7] - verts[o + 2];
            float bx = verts[o + 15] - verts[o], by = verts[o + 16] - verts[o + 1], bz = verts[o + 17] - verts[o + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1e-6f && Math.max(Math.abs(nx), Math.max(Math.abs(ny), Math.abs(nz))) / len < 0.99f) {
                diagonal++;
                for (int k = 0; k < 4; k++) for (int c = 0; c < 3; c++) {
                    float v = verts[o + k * 5 + c];
                    diagLo[c] = Math.min(diagLo[c], v); diagHi[c] = Math.max(diagHi[c], v);
                }
            }
        }
        int quads = count / 4, crossTile = -1;
        if (quads == 0) return null;
        // a model turned as a whole (wall torches, levers, a modded machine's tilted part): read it in its own turned
        // frame, where its quads are square to the axes again; the tracers turn the boxes back (Part.m)
        float[] frame = diagonal > 0 ? tiltedFrame(quads) : null;
        if (frame != null) diagonal = 0;
        int[] tile = {-1, -1, -1, -1, -1, -1}, orient = new int[6];
        float[] best = new float[6], bestOut = {-9, -9, -9, -9, -9, -9};
        // axis-aligned quads by axis and direction: plane position and rectangle on the other two axes
        List<float[]> faces = new ArrayList<>(); // {axis, dir(+1/-1), plane, a0, b0, a1, b1}
        for (int q = 0; q < quads; q++) {
            int o = q * 20;
            float ax = verts[o + 5] - verts[o], ay = verts[o + 6] - verts[o + 1], az = verts[o + 7] - verts[o + 2];
            float bx = verts[o + 15] - verts[o], by = verts[o + 16] - verts[o + 1], bz = verts[o + 17] - verts[o + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1e-6f) continue;
            nx /= len; ny /= len; nz /= len;
            int axis = Math.abs(nx) > 0.99f ? 0 : Math.abs(ny) > 0.99f ? 1 : Math.abs(nz) > 0.99f ? 2 : -1;
            float n = axis == 0 ? nx : axis == 1 ? ny : nz;
            int dir = n > 0 ? 1 : -1; // Beta winds its faces so this normal points out of the block
            float u = 0, v = 0, lo0 = 1e9f, lo1 = 1e9f, hi0 = -1e9f, hi1 = -1e9f, plane = 0;
            for (int k = 0; k < 4; k++) {
                int p = o + k * 5;
                u += verts[p + 3] / 4; v += verts[p + 4] / 4;
                if (axis < 0) continue;
                float c0 = verts[p + (axis == 0 ? 1 : 0)], c1 = verts[p + (axis == 2 ? 1 : 2)];
                lo0 = Math.min(lo0, c0); hi0 = Math.max(hi0, c0); lo1 = Math.min(lo1, c1); hi1 = Math.max(hi1, c1);
                plane = verts[p + axis];
            }
            if (axis < 0) { if (crossTile < 0) crossTile = Atlas.tileAtUV(u, v); continue; }
            int side = axis == 1 ? (dir < 0 ? 0 : 1) : axis == 2 ? (dir < 0 ? 2 : 3) : (dir < 0 ? 4 : 5);
            float area = (hi0 - lo0) * (hi1 - lo1);
            int tl = Atlas.tileAtUV(u, v);
            if (DEBUG_UV && q < 3) BetaPT.LOGGER.info("capture uv {} {} -> tile {}", u, v, tl);
            // the biggest quad on the side gives its texture; between equal ones, the outermost (the one you see). BuildCraft's
            // assembly table stacks three slabs whose tops are all a full square: the base plate's (its bottom texture) came
            // first and the table's red-centred top was lost. Overlays drawn a hair outside their base (against z-fighting)
            // are much closer than 1/32 and keep the base's texture
            boolean bigger = area > best[side] + 1e-4f, outer = area > best[side] - 1e-4f && plane * dir > bestOut[side] + 1 / 32f;
            if (tl >= 0 && (bigger || outer)) { best[side] = area; bestOut[side] = plane * dir; tile[side] = tl; orient[side] = orientation(side, o); }
            faces.add(new float[]{axis, dir, plane, lo0, lo1, hi0, hi1, tl});
            if (tl >= 0) layerSrc.add(new float[]{side, plane, lo0, lo1, hi0, hi1, tl, qTint[q], q});
        }
        // layered faces: quads drawn over each other on one face (AE2's terminal screens: three tinted layers; machines'
        // overlays). Each side's layers in drawing order, over the face the side's texture came from
        int[][] layers = new int[6][], layerTints = new int[6][];
        for (int s = 0; s < 6; s++) {
            float[] base = null; float area = -1;
            for (float[] l : layerSrc) if ((int) l[0] == s && (int) l[6] == (tile[s] & 0xFFFF) && (l[4] - l[2]) * (l[5] - l[3]) > area) { base = l; area = (l[4] - l[2]) * (l[5] - l[3]); }
            if (base == null) continue;
            List<float[]> on = new ArrayList<>();
            for (float[] l : layerSrc) {
                if ((int) l[0] != s || Math.abs(l[1] - base[1]) > 0.02f) continue;
                float ox = Math.min(l[4], base[4]) - Math.max(l[2], base[2]), oy = Math.min(l[5], base[5]) - Math.max(l[3], base[3]);
                if (ox <= 0 || oy <= 0 || ox * oy < 0.5f * area) continue;
                on.add(l);
            }
            if (on.size() < 2) continue;
            on.sort((a, b) -> Float.compare(a[8], b[8]));
            layers[s] = new int[on.size()]; layerTints[s] = new int[on.size()];
            for (int i = 0; i < on.size(); i++) { layers[s][i] = (int) on.get(i)[6]; layerTints[s][i] = (int) on.get(i)[7]; }
        }
        layerSrc.clear();
        // two-sided planes inside the block (crops' "#", modded plants): flat sheets, not the walls of a box. Paired
        // with each other they used to make boxes, so wheat came out as two solid blocks with its picture on every side.
        List<float[]> solid = new ArrayList<>();
        for (float[] f : faces) {
            boolean twoSided = false;
            if (f[2] > 0.01f && f[2] < 0.99f)
                for (float[] g : faces) if (g != f && g[0] == f[0] && g[1] != f[1] && Math.abs(g[2] - f[2]) <= 1e-4f && same(g, f)) { twoSided = true; break; }
            if (!twoSided) solid.add(f);
        }
        List<float[]> plates = new ArrayList<>();
        for (float[] f : faces) if (!solid.contains(f) && f[1] > 0) plates.add(f);
        faces = solid;
        Result r = new Result(tile, boxes(faces), quads, orient);
        r.plates.addAll(plates);
        r.layers = layers; r.layerTints = layerTints;
        r.frame = frame;
        r.diagLo = diagLo; r.diagHi = diagHi;
        r.tintedFaces = tinted; r.diagonal = diagonal; r.tintIndex = tintIndex; r.crossTile = crossTile;
        for (float[] f : faces) {
            boolean paired = false;
            for (float[] g : faces) if (g != f && g[0] == f[0] && g[1] != f[1] && Math.abs(g[2] - f[2]) > 1e-4f && same(g, f)) { paired = true; break; }
            if (!paired) r.lone.add(f);
        }
        return r;
    }

    /**
     * If every quad faces along one of three perpendicular directions that are each within about 35 degrees of a
     * block axis (a turned model, not a 45-degree plant cross), turns the vertices into that frame and returns its
     * rows {x axis, 0, y axis, 0, z axis, 0}; otherwise null and nothing changes.
     */
    private static float[] tiltedFrame(int quads) {
        float[][] n = new float[quads][];
        for (int q = 0; q < quads; q++) {
            int o = q * 20;
            float ax = verts[o + 5] - verts[o], ay = verts[o + 6] - verts[o + 1], az = verts[o + 7] - verts[o + 2];
            float bx = verts[o + 15] - verts[o], by = verts[o + 16] - verts[o + 1], bz = verts[o + 17] - verts[o + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-6f) continue;
            n[q] = new float[]{nx / l, ny / l, nz / l};
        }
        float[] e0 = null, e1 = null;
        for (float[] v : n) {
            if (v == null) continue;
            if (e0 == null) { e0 = v; continue; }
            float d = Math.abs(v[0] * e0[0] + v[1] * e0[1] + v[2] * e0[2]);
            if (d < 0.02f) { e1 = v; break; }
        }
        if (e0 == null || e1 == null) return null;
        float[] e2 = {e0[1] * e1[2] - e0[2] * e1[1], e0[2] * e1[0] - e0[0] * e1[2], e0[0] * e1[1] - e0[1] * e1[0]};
        float[][] basis = {e0, e1, e2};
        for (float[] v : n) {
            if (v == null) continue;
            boolean ok = false;
            for (float[] e : basis) if (Math.abs(Math.abs(v[0] * e[0] + v[1] * e[1] + v[2] * e[2]) - 1) < 0.02f) ok = true;
            if (!ok) return null; // faces in more directions than one turned box has
        }
        // each block axis gets the basis direction nearest to it, pointing its way
        float[][] rows = new float[3][];
        boolean[] used = new boolean[3];
        boolean turned = false;
        for (int axis = 0; axis < 3; axis++) {
            int best = -1; float bd = 0;
            for (int i = 0; i < 3; i++) if (!used[i] && Math.abs(basis[i][axis]) > bd) { bd = Math.abs(basis[i][axis]); best = i; }
            if (best < 0 || bd < 0.8f) return null; // turned too far to tell which side is which (a 45-degree cross)
            used[best] = true;
            float s = basis[best][axis] < 0 ? -1 : 1;
            rows[axis] = new float[]{basis[best][0] * s, basis[best][1] * s, basis[best][2] * s};
            if (bd < 0.999f) turned = true;
        }
        if (!turned) return null;
        // turned about the block's centre, so the model stays inside 0..1 in its own frame (turned about the corner, a
        // west wall torch landed past 1, its crossed sheets weren't seen as sheets and it came out a long stick):
        // frame = R (p - c) + c, which is R (p - pivot) with pivot = c - R^T c
        for (int k = 0; k < quads * 4; k++) {
            int o = k * 5;
            float x = verts[o] - 0.5f, y = verts[o + 1] - 0.5f, z = verts[o + 2] - 0.5f;
            for (int axis = 0; axis < 3; axis++) verts[o + axis] = rows[axis][0] * x + rows[axis][1] * y + rows[axis][2] * z + 0.5f;
        }
        float[] pv = new float[3];
        for (int a = 0; a < 3; a++) pv[a] = 0.5f - 0.5f * (rows[0][a] + rows[1][a] + rows[2][a]);
        return new float[]{rows[0][0], rows[0][1], rows[0][2], pv[0], rows[1][0], rows[1][1], rows[1][2], pv[1], rows[2][0], rows[2][1], rows[2][2], pv[2]};
    }

    private static final boolean DEBUG_UV = Boolean.getBoolean("betapt.debugCaptureUv");

    /** A box between each face and the nearest face looking the other way over the same rectangle. */
    private static List<float[]> boxes(List<float[]> faces) {
        List<float[]> out = new ArrayList<>();
        for (float[] f : faces) {
            if (f[1] < 0) continue; // start from the faces looking towards +axis (the box's far side)
            float[] near = null;
            for (float[] g : faces)
                if (g[0] == f[0] && g[1] < 0 && g[2] < f[2] - 1e-4f && same(g, f) && (near == null || g[2] > near[2])) near = g;
            if (near == null) continue;
            int axis = (int) f[0];
            float[] lo = new float[3], hi = new float[3];
            lo[axis] = near[2]; hi[axis] = f[2];
            int a0 = axis == 0 ? 1 : 0, a1 = axis == 2 ? 1 : 2;
            lo[a0] = f[3]; hi[a0] = f[5]; lo[a1] = f[4]; hi[a1] = f[6];
            float[] box = {lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], uniformBoxTile(faces, lo, hi), 0}; // [6]: uniform tile if all faces of this box share one, else -1; [7]: missing faces
            box[7] = missingFaces(faces, lo, hi);
            boolean dup = false;
            for (float[] b : out) { boolean eq = true; for (int i = 0; i < 6; i++) if (Math.abs(b[i] - box[i]) > 1e-3f) eq = false; if (eq) { dup = true; break; } }
            if (!dup) out.add(box);
        }
        return out;
    }

    /** If a single atlas tile covers >= 70% of this box's faces, return that tile; otherwise -1 (use per-side block tiles). */
    private static int uniformBoxTile(List<float[]> faces, float[] lo, float[] hi) {
        java.util.HashMap<Integer, Float> byTile = new java.util.HashMap<>();
        float total = 0f;
        for (int side = 0; side < 6; side++) {
            int axis = side < 2 ? 1 : side < 4 ? 2 : 0, dir = (side & 1) == 0 ? -1 : 1;
            float plane = dir < 0 ? lo[axis] : hi[axis];
            int a0 = axis == 0 ? 1 : 0, a1 = axis == 2 ? 1 : 2;
            float area = Math.max(1e-6f, (hi[a0] - lo[a0]) * (hi[a1] - lo[a1]));
            for (float[] g : faces) {
                if ((int) g[0] != axis || (int) g[1] != dir || Math.abs(g[2] - plane) > 1e-3f) continue;
                float w = Math.min(hi[a0], g[5]) - Math.max(lo[a0], g[3]), h = Math.min(hi[a1], g[6]) - Math.max(lo[a1], g[4]);
                if (w <= 0 || h <= 0 || w * h < area * 0.25f) continue;
                int tl = (int) g[7];
                if (tl < 0) continue;
                float a = w * h;
                byTile.merge(tl, a, Float::sum);
                total += a;
            }
        }
        if (total <= 0f) return -1;
        int best = -1; float bestArea = 0f;
        for (java.util.Map.Entry<Integer, Float> e : byTile.entrySet())
            if (e.getValue() > bestArea) { best = e.getKey(); bestArea = e.getValue(); }
        return bestArea >= total * 0.7f ? best : -1;
    }

    /**
     * Which of a box's 6 sides (bit per side, the tracers' order) the model has no quad on. A torch is two crossed
     * sheets with only their broad sides drawn: their thin ends drawn too showed the stick's texture there again,
     * as three sticks.
     */
    private static int missingFaces(List<float[]> faces, float[] lo, float[] hi) {
        int miss = 0;
        for (int side = 0; side < 6; side++) {
            int axis = side < 2 ? 1 : side < 4 ? 2 : 0, dir = (side & 1) == 0 ? -1 : 1;
            float plane = dir < 0 ? lo[axis] : hi[axis];
            int a0 = axis == 0 ? 1 : 0, a1 = axis == 2 ? 1 : 2;
            float area = Math.max(1e-6f, (hi[a0] - lo[a0]) * (hi[a1] - lo[a1])), cover = 0;
            for (float[] g : faces) {
                if ((int) g[0] != axis || (int) g[1] != dir || Math.abs(g[2] - plane) > 1e-3f) continue;
                float w = Math.min(hi[a0], g[5]) - Math.max(lo[a0], g[3]), h = Math.min(hi[a1], g[6]) - Math.max(lo[a1], g[4]);
                if (w > 0 && h > 0) cover += w * h;
            }
            if (cover < area * 0.25f) miss |= 1 << side;
        }
        return miss == 63 ? 0 : miss; // nothing matched at all: draw it whole, as before
    }

    private static boolean same(float[] a, float[] b) {
        for (int i = 3; i < 7; i++) if (Math.abs(a[i] - b[i]) > 1e-3f) return false;
        return true;
    }

    /** The tracers' face numbers: 0 down, 1 up, 2 north, 3 south, 4 west, 5 east (1.12's EnumFacing order). */
    static int side(EnumFacing f) { return f.getIndex(); }

    static void log(int id, int meta, IBlockState st, Result r) {
        StringBuilder s = new StringBuilder();
        if (r != null) for (float[] x : r.boxes) s.append(java.util.Arrays.toString(x));
        BetaPT.LOGGER.info("capture {}:{} {} -> {}", id, meta, st,
                r == null ? "nothing (" + lastFailure + ")" : r.quads + " quads, tiles " + java.util.Arrays.toString(r.faceTile) + ", boxes " + s);
    }
}
