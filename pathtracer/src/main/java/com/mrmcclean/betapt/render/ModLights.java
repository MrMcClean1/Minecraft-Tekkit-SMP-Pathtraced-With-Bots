package com.mrmcclean.betapt.render;

import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Light from mod machines (Effects > Machine light, off by default): their light depends on what the machine is doing,
 * which Minecraft's block light doesn't know, so they are found among the tile entities near the camera and added to
 * the tracer's light list like a carried torch. The shader gives each kind its colour (emission() in pt_base.glsl,
 * ids from KIND_BASE) and makes the machine's own faces glow (pt_light.glsl), and the light list's RIS picking
 * (blockLights) chooses among them as among torches.
 *   IC2 machines while running (macerator, furnaces, generators...: TileEntityBlock.getActive())
 *   BuildCraft engines by heat: blue, green, yellow, red, overheating (only while on)
 *   lava in tanks and pipes (anything holding lava through Forge's fluid capability)
 */
public final class ModLights {
    private ModLights() {}

    /** Effects > Machine light. */
    public static boolean enabled = false;
    /** Light ids the shader reads as machine light: KIND_BASE + kind. */
    public static final int KIND_BASE = 4096;
    public static final int MACHINE = 0, ENGINE_BLUE = 1, ENGINE_GREEN = 2, ENGINE_YELLOW = 3, ENGINE_RED = 4, ENGINE_OVERHEAT = 5, LAVA = 6;
    static final int RANGE = 48, MAX = 64, EVERY = 10;

    private static final Map<Class<?>, Integer> TYPE = new HashMap<>(); // 0 nothing, 1 IC2 machine, 2 BC engine, 3 may hold fluid
    private static final List<int[]> found = new ArrayList<>(); // x, y, z, kind
    private static int frame;
    /** How many machine lights the last scan found, by kind (for F3 and the tests). */
    public static final int[] counts = new int[7];
    public static int lastCount;

    /** This frame's machine lights for the light list: 4 floats each (spot relative to the camera block, id). */
    public static float[] lights(Minecraft mc, Camera cam) {
        if (!enabled || mc.world == null) { lastCount = 0; return new float[0]; }
        if (frame++ % EVERY == 0) scan(mc, cam);
        int bx = (int) Math.floor(cam.x), by = (int) Math.floor(cam.y), bz = (int) Math.floor(cam.z);
        float[] out = new float[found.size() * 4];
        int i = 0;
        for (int[] f : found) {
            // gatherLights takes exact points and moves them half a block back: a block's own cell
            out[i++] = f[0] - bx + 0.5f; out[i++] = f[1] - by + 0.45f; out[i++] = f[2] - bz + 0.5f; out[i++] = KIND_BASE + f[3];
        }
        return out;
    }

    /** Clears what was found (the switch turned off, another world). */
    public static void reset() { found.clear(); lastCount = 0; java.util.Arrays.fill(counts, 0); }

    static void scan(Minecraft mc, Camera cam) {
        found.clear();
        java.util.Arrays.fill(counts, 0);
        List<TileEntity> tes = mc.world.loadedTileEntityList;
        double r2 = RANGE * RANGE;
        int seen = 0;
        List<int[]> all = new ArrayList<>();
        for (int k = 0; k < tes.size(); k++) {
            TileEntity te;
            try { te = tes.get(k); } catch (Exception e) { break; } // the list changed under us: next scan
            if (te == null || te.isInvalid()) continue;
            net.minecraft.util.math.BlockPos p = te.getPos();
            double dx = p.getX() + 0.5 - cam.x, dy = p.getY() + 0.5 - cam.y, dz = p.getZ() + 0.5 - cam.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > r2) continue;
            seen++;
            int kind = kindOf(te);
            if (kind >= 0) all.add(new int[]{p.getX(), p.getY(), p.getZ(), kind, (int) d2});
        }
        all.sort((a, b) -> Integer.compare(a[4], b[4]));
        for (int[] a : all) {
            if (found.size() >= MAX) break;
            found.add(a);
            counts[a[3]]++;
        }
        lastCount = found.size();
        lastNear = all.size();
        lastSeen = seen;
    }
    /** For the tests: tile entities near the camera in the last scan, and how many gave light. */
    public static int lastSeen, lastNear;
    /** For the tests: what kind of thing each tile entity class was taken for (0 nothing, 1 IC2, 2 engine, 3 fluid). */
    public static String types() { StringBuilder b = new StringBuilder(); for (Map.Entry<Class<?>, Integer> e : TYPE.entrySet()) if (e.getKey().getName().startsWith("ic2.") || e.getKey().getName().startsWith("buildcraft.")) b.append(e.getKey().getSimpleName()).append('=').append(e.getValue()).append(' '); return b.toString(); }

    /** The light a machine gives now, or -1. */
    static int kindOf(TileEntity te) {
        Class<?> c = te.getClass();
        Integer t = TYPE.get(c);
        if (t == null) { t = classify(c); TYPE.put(c, t); }
        try {
            switch (t) {
                case 1: return Boolean.TRUE.equals(GET_ACTIVE.get(c).invoke(te)) ? MACHINE : -1;
                case 2: {
                    // on: pumping, or (a redstone engine with nothing to push into) at least powered
                    // (the engine's own redstone flag isn't sent to the client: the client's world says whether it is powered)
                    if (!Boolean.TRUE.equals(ENGINE_ON.get(c).invoke(te)) && !te.getWorld().isBlockPowered(te.getPos())) return -1;
                    Object stage = ENGINE_STAGE.get(c).invoke(te);
                    String s = stage == null ? "" : stage.toString();
                    return s.equals("GREEN") ? ENGINE_GREEN : s.equals("YELLOW") ? ENGINE_YELLOW : s.equals("RED") ? ENGINE_RED
                            : s.equals("OVERHEAT") ? ENGINE_OVERHEAT : ENGINE_BLUE;
                }
                case 3: return holdsLava(te) ? LAVA : -1;
                default: return -1;
            }
        } catch (Throwable e) {
            TYPE.put(c, 0); // something about this class doesn't work as expected: leave it out from now on
            com.mrmcclean.betapt.BetaPT.LOGGER.info("Machine light: {} left out ({})", c.getName(), e.toString());
            return -1;
        }
    }

    private static final Map<Class<?>, java.lang.reflect.Method> GET_ACTIVE = new HashMap<>(), ENGINE_ON = new HashMap<>(), ENGINE_STAGE = new HashMap<>();

    private static int classify(Class<?> c) {
        String n = c.getName();
        try {
            if (n.startsWith("ic2.")) {
                java.lang.reflect.Method m = c.getMethod("getActive");
                if (m.getReturnType() == boolean.class) { GET_ACTIVE.put(c, m); return 1; }
            }
            if (n.startsWith("buildcraft.")) {
                try {
                    java.lang.reflect.Method on = c.getMethod("isEngineOn"), st = c.getMethod("getPowerStage");
                    ENGINE_ON.put(c, on); ENGINE_STAGE.put(c, st);
                    return 2;
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Throwable ignored) {}
        return 3; // anything else is looked at for lava (cheaply: most say they have no fluid capability)
    }

    private static final net.minecraft.util.EnumFacing[] SIDES = {null, net.minecraft.util.EnumFacing.UP, net.minecraft.util.EnumFacing.DOWN,
            net.minecraft.util.EnumFacing.NORTH, net.minecraft.util.EnumFacing.SOUTH, net.minecraft.util.EnumFacing.EAST, net.minecraft.util.EnumFacing.WEST};

    /** Lava-hot fluid (lava is 1300 K; water 300). */
    private static boolean hot(Object o) {
        if (!(o instanceof net.minecraftforge.fluids.FluidStack)) return false;
        net.minecraftforge.fluids.FluidStack s = (net.minecraftforge.fluids.FluidStack) o;
        return s.amount > 0 && s.getFluid() != null && s.getFluid().getTemperature(s) >= 1000;
    }

    /**
     * What the client shows inside: BuildCraft tanks and pipes keep the fluid they draw in their own copies (the tank's
     * smoothedTank, the pipe flow's render stack); their fluid capability on the client stays empty.
     */
    private static final Map<Class<?>, List<java.lang.reflect.Field>> RENDER_FIELD = new HashMap<>();
    private static final java.util.Set<Class<?>> PIPE_HOLDER = new java.util.HashSet<>(), LOOKED = new java.util.HashSet<>();
    private static boolean shownLava(TileEntity te) throws Exception {
        Class<?> c = te.getClass();
        if (LOOKED.add(c)) {
            List<java.lang.reflect.Field> fs = new ArrayList<>(); // every one: a tank's own (empty on the client) and its smoothed copy
            for (java.lang.reflect.Field f : c.getFields())
                try { if (f.getType().getMethod("getFluidForRender").getReturnType() == net.minecraftforge.fluids.FluidStack.class) fs.add(f); } catch (NoSuchMethodException ignored) {}
            if (!fs.isEmpty()) RENDER_FIELD.put(c, fs);
            try { c.getMethod("getPipe"); PIPE_HOLDER.add(c); } catch (NoSuchMethodException ignored) {}
            if (RENDER_FIELD.containsKey(c) || PIPE_HOLDER.contains(c))
                com.mrmcclean.betapt.BetaPT.LOGGER.info("Machine light: {} shows its fluid through {}", c.getName(), RENDER_FIELD.containsKey(c) ? RENDER_FIELD.get(c).toString() : "its pipe flow");
        }
        List<java.lang.reflect.Field> fs = RENDER_FIELD.get(c);
        if (fs != null) for (java.lang.reflect.Field f : fs) { Object sm = f.get(te); if (sm != null && hot(sm.getClass().getMethod("getFluidForRender").invoke(sm))) return true; }
        if (PIPE_HOLDER.contains(c)) {
            Object pipe = c.getMethod("getPipe").invoke(te);
            Object flow = pipe == null ? null : pipe.getClass().getMethod("getFlow").invoke(pipe);
            if (flow != null) try { return hot(flow.getClass().getMethod("getFluidStackForRender").invoke(flow)); } catch (NoSuchMethodException ignored) {}
        }
        return false;
    }

    private static boolean holdsLava(TileEntity te) throws Exception {
        if (shownLava(te)) return true;
        net.minecraftforge.common.capabilities.Capability<net.minecraftforge.fluids.capability.IFluidHandler> cap =
                net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        if (cap == null) return false;
        boolean any = false;
        for (net.minecraft.util.EnumFacing side : SIDES) {
            if (!te.hasCapability(cap, side)) continue;
            any = true;
            net.minecraftforge.fluids.capability.IFluidHandler h = te.getCapability(cap, side);
            if (h == null) continue;
            for (net.minecraftforge.fluids.capability.IFluidTankProperties p : h.getTankProperties()) if (hot(p.getContents())) return true; // lava, and lava-hot fluids
            break; // one side is enough for a tank; pipes say the same on every side
        }
        // never holds fluid: not looked at again (pipes are one class for every kind, so they always are)
        if (!any && !PIPE_HOLDER.contains(te.getClass()) && !RENDER_FIELD.containsKey(te.getClass())) TYPE.put(te.getClass(), 0);
        return false;
    }
}
