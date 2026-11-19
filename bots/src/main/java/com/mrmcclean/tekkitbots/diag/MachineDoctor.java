package com.mrmcclean.tekkitbots.diag;

import com.mrmcclean.tekkitbots.Bot;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.regex.Pattern;

/**
 * "Why isn't my machine working?" (optional, BotConfig.machineDoctor): the bot looks at the machine the player is
 * looking at and checks what a player would: power, something to work on, room for the output, fuel, redstone and
 * pipes or cables. Furnaces, IndustrialCraft 2 Classic machines and generators, BuildCraft engines and the quarry,
 * Forestry engines, and anything with Forge energy or an inventory. The mods are read by reflection (field and class
 * names checked against the Tekkit pack's jars), so a missing mod just skips its checks.
 */
public final class MachineDoctor {
    private MachineDoctor() {}

    private static final Pattern ASK = Pattern.compile(
            ".*\\b(why (is ?n.?t|isnt|is not|won.?t|wont|does ?n.?t|doesnt|does not|aint|ain.?t|has it stopped|did it stop)\\b.*\\b(work|working|run|running|go|going|on|smelt|smelting|doing anything|do anything|make|making|stop|stopped)"
                    + "|what.?s (wrong|up) with (this|that|my|the)\\b"
                    + "|(check|look at|diagnose|fix) (this|that|my|the) (machine|furnace|engine|generator|macerator|extractor|compressor|quarry|pump)).*");

    /** Is this chat line asking about a machine? (lower case, punctuation as spaces) */
    public static boolean asked(String lower) { return ASK.matcher(lower).matches(); }

    /** The answer, in plain words. */
    public static String answer(Bot b, EntityPlayer p) {
        World w = p.world;
        BlockPos at = lookedAt(p);
        TileEntity te = at == null ? null : w.getTileEntity(at);
        if (te == null && at != null) for (EnumFacing f : EnumFacing.values()) { TileEntity n = w.getTileEntity(at.offset(f)); if (n != null && !isPipe(n)) { te = n; at = at.offset(f); break; } }
        if (te == null) return "Look right at the machine you mean (within 6 blocks) and ask me again.";
        if (b.entity != null && b.entity.getDistanceSq(at) > 24 * 24) return "I'm too far away to see it. Ask me when I'm closer.";
        String name;
        try { name = w.getBlockState(at).getBlock().getPickBlock(w.getBlockState(at), null, w, at, p).getDisplayName(); }
        catch (Throwable e) { name = w.getBlockState(at).getBlock().getLocalizedName(); }
        List<String> problems = new ArrayList<>();
        List<String> fine = new ArrayList<>();
        try { diagnose(w, at, te, problems, fine); }
        catch (Throwable e) { problems.add("I couldn't make sense of it (" + e.getClass().getSimpleName() + ")"); }
        String where = name + " at " + at.getX() + " " + at.getY() + " " + at.getZ();
        if (problems.isEmpty()) return where + ": I can't see anything wrong" + (fine.isEmpty() ? "." : ": " + String.join(", ", fine) + ".");
        return where + ": " + String.join("; ", problems.subList(0, Math.min(3, problems.size()))) + ".";
    }

    static BlockPos lookedAt(EntityPlayer p) {
        Vec3d eyes = new Vec3d(p.posX, p.posY + p.getEyeHeight(), p.posZ);
        Vec3d end = eyes.add(p.getLook(1).scale(6));
        RayTraceResult r = p.world.rayTraceBlocks(eyes, end, false, true, false);
        return r == null || r.typeOfHit != RayTraceResult.Type.BLOCK ? null : r.getBlockPos();
    }

    /** Fills in what's wrong (and what's fine) with the machine at pos. */
    public static void diagnose(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        String cls = chain(te.getClass());
        if (te instanceof TileEntityFurnace) { furnace(w, pos, (TileEntityFurnace) te, problems, fine); return; }
        if (cls.contains("ic2.core.block.base.tile.TileEntityGeneratorBase")) { ic2Generator(w, pos, te, problems, fine); return; }
        if (cls.contains("ic2.core.block.base.tile.TileEntityElecMachine")) { ic2Machine(w, pos, te, problems, fine); return; }
        if (cls.contains("buildcraft.lib.engine.TileEngineBase_BC8")) { bcEngine(w, pos, te, problems, fine); return; }
        if (cls.contains("forestry.core.tiles.TileEngine")) { forestryEngine(w, pos, te, problems, fine); return; }
        if (cls.contains("buildcraft.builders.tile.TileQuarry")) { quarry(w, pos, te, problems, fine); return; }
        generic(w, pos, te, problems, fine);
    }

    // ------------------------------------------------------------------ furnaces

    static void furnace(World w, BlockPos pos, TileEntityFurnace f, List<String> problems, List<String> fine) {
        ItemStack in = f.getStackInSlot(0), fuel = f.getStackInSlot(1), out = f.getStackInSlot(2);
        boolean burning = f.getField(0) > 0;
        ItemStack result = in.isEmpty() ? ItemStack.EMPTY : FurnaceRecipes.instance().getSmeltingResult(in);
        if (in.isEmpty()) problems.add("there's nothing in it to smelt (top slot)" + (pipeNext(w, pos) ? ", and the pipe next to it isn't bringing anything" : ""));
        else if (result.isEmpty()) problems.add(in.getDisplayName() + " can't be smelted");
        if (!out.isEmpty() && !result.isEmpty() && (!out.isItemEqual(result) || out.getCount() + result.getCount() > out.getMaxStackSize()))
            problems.add(out.isItemEqual(result) ? "the output slot is full (" + out.getCount() + " " + out.getDisplayName() + "): take them out" + (pipeNext(w, pos) ? "" : " or put a pipe or hopper on it")
                    : "the output slot holds " + out.getDisplayName() + ", so the " + result.getDisplayName() + " has nowhere to go");
        if (!burning) {
            if (fuel.isEmpty()) problems.add("it has no fuel: put coal, charcoal or wood in the bottom slot");
            else if (TileEntityFurnace.getItemBurnTime(fuel) <= 0) problems.add(fuel.getDisplayName() + " isn't fuel");
        }
        if (problems.isEmpty()) fine.add(burning ? "it's burning and " + f.getField(2) * 100 / Math.max(1, f.getField(3)) + "% through this one" : "it's ready to go");
    }

    // ------------------------------------------------------------------ IndustrialCraft 2 Classic

    static void ic2Machine(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        int energy = intField(te, "energy", -1), max = intField(te, "maxEnergy", -1);
        // something it can work on: any slot whose item has a recipe here
        boolean hasInput = false, anything = false;
        Method out = method(te, "getOutputFor", ItemStack.class);
        for (ItemStack s : stacks(te)) {
            if (s.isEmpty()) continue;
            anything = true;
            try { if (out != null && out.invoke(te, s) != null) hasInput = true; } catch (Throwable ignored) {}
        }
        if (out != null && !hasInput) problems.add(anything ? "nothing in it is something it can process" : "it's empty: put something in the input slot" + (pipeNext(w, pos) ? " (the pipe next to it isn't bringing anything)" : ""));
        Object results = field(te, "results");
        if (results instanceof Collection && !((Collection<?>) results).isEmpty())
            problems.add("its output is full: take things out" + (pipeNext(w, pos) ? " (the pipe on it is backed up)" : " or put a pipe on it to carry them away"));
        if (energy == 0) power(w, pos, problems);
        else if (energy > 0) fine.add("it has power (" + energy + (max > 0 ? " of " + max : "") + " EU)");
        if (boolField(te, "redstoneSensitive", false) && w.isBlockPowered(pos)) problems.add("a redstone signal is switching it off");
        float progress = floatCall(te, "getProgress"), maxP = floatCall(te, "getMaxProgress");
        if (problems.isEmpty() && progress > 0 && maxP > 0) fine.add(Math.round(progress * 100 / maxP) + "% through this one");
    }

    /** No EU in a machine: is anything feeding it, and is that generator running? */
    static void power(World w, BlockPos pos, List<String> problems) {
        Class<?> emitter = cls("ic2.api.energy.tile.IEnergyEmitter"), conductor = cls("ic2.api.energy.tile.IEnergyConductor"), source = cls("ic2.api.energy.tile.IEnergySource");
        if (emitter == null) { problems.add("it has no power"); return; }
        // walk the cables from the machine (up to 256 blocks of them) to whatever makes power
        Deque<BlockPos> open = new ArrayDeque<>(); Set<BlockPos> seen = new HashSet<>();
        open.add(pos); seen.add(pos);
        boolean touches = false; List<TileEntity> sources = new ArrayList<>();
        while (!open.isEmpty() && seen.size() < 256) {
            BlockPos at = open.poll();
            for (EnumFacing f : EnumFacing.values()) {
                BlockPos n = at.offset(f);
                if (!seen.add(n)) continue;
                TileEntity t = w.getTileEntity(n);
                if (t == null) continue;
                boolean cable = conductor != null && conductor.isInstance(t);
                if (at.equals(pos) && (cable || emitter.isInstance(t))) touches = true;
                if (source != null && source.isInstance(t)) sources.add(t);
                if (cable) open.add(n);
            }
        }
        if (!touches) { problems.add("it has no power and nothing powers it: no cable or generator touches it"); return; }
        if (sources.isEmpty()) { problems.add("it has no power: the cable from it doesn't lead to a generator"); return; }
        for (TileEntity s : sources) {
            if (chain(s.getClass()).contains("TileEntityGeneratorBase") && intField(s, "fuel", 1) <= 0 && intField(s, "storage", 1) <= 0) {
                problems.add("it has no power: the " + s.getBlockType().getLocalizedName() + " at " + s.getPos().getX() + " " + s.getPos().getY() + " " + s.getPos().getZ() + " that feeds it has no fuel");
                return;
            }
        }
        problems.add("it has no power yet: the generator is running, so give it a moment (or the cable loses too much on the way: insulated or glass fibre cable carries further)");
    }

    static void ic2Generator(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        int fuel = intField(te, "fuel", -1), storage = intField(te, "storage", -1), max = intField(te, "maxStorage", -1);
        if (fuel <= 0 && boolCall(te, "needsFuel", true)) {
            boolean any = false;
            for (ItemStack s : stacks(te)) if (!s.isEmpty()) any = true;
            problems.add(any ? "it isn't burning: what's in its fuel slot isn't fuel for it" : "it has no fuel");
        }
        if (max > 0 && storage >= max) problems.add("it's full of power and nothing is taking it: no cable from it reaches a machine that needs power");
        if (problems.isEmpty()) fine.add("it's making power" + (storage >= 0 ? " (" + storage + " EU stored)" : ""));
    }

    // ------------------------------------------------------------------ BuildCraft and Forestry

    static void bcEngine(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        if (!boolField(te, "isRedstonePowered", true)) problems.add("it needs a redstone signal: put a lever on it and switch it on");
        String stage = String.valueOf(call(te, "getPowerStage"));
        if (stage.equalsIgnoreCase("OVERHEAT")) problems.add("it has overheated: let it cool down (an iron engine needs coolant)");
        if (!boolCall(te, "isBurning", true) && !te.getClass().getSimpleName().contains("Redstone") && !te.getClass().getSimpleName().contains("Creative"))
            problems.add("it isn't burning: it needs fuel");
        boolean target = false;
        Method rec = method(te, "getReceiverToPower", EnumFacing.class);
        if (rec != null) for (EnumFacing f : EnumFacing.values()) try { if (rec.invoke(te, f) != null) target = true; } catch (Throwable ignored) {}
        if (rec != null && !target) problems.add("it isn't facing a machine that takes its power: turn it with a wrench");
        if (problems.isEmpty()) fine.add("it's running (" + stage.toLowerCase(Locale.ROOT) + ")");
    }

    static void forestryEngine(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        if (!w.isBlockPowered(pos) && !boolCall(te, "isActive", false)) problems.add("it's off: it needs a redstone signal (a lever on it)");
        String temp = String.valueOf(call(te, "getTemperatureState"));
        if (temp.contains("OVERHEAT") || temp.contains("MELTING")) problems.add("it's overheating: whatever it powers isn't taking the power");
        Object burn = callArgs(te, "getBurnTimeRemainingScaled", new Class<?>[]{int.class}, 100);
        if (burn instanceof Integer && (Integer) burn == 0 && !te.getClass().getSimpleName().contains("Electric") && !te.getClass().getSimpleName().contains("Clockwork"))
            problems.add("it has no fuel");
        if (te.getClass().getSimpleName().contains("Electric")) {
            List<String> p = new ArrayList<>();
            power(w, pos, p);
            if (!p.isEmpty() && intField(field(te, "energyManager"), "energyStored", 1) == 0) problems.add(p.get(0).replace("it has no power", "it has no EU to turn into power"));
        }
        if (problems.isEmpty()) fine.add("it's running (" + temp.toLowerCase(Locale.ROOT) + ")");
    }

    static void quarry(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        Object battery = field(te, "battery");
        Object stored = battery == null ? null : call(battery, "getStored");
        if (stored instanceof Long && (Long) stored == 0) problems.add("no power is reaching it: an engine has to touch it, facing it, with a redstone signal");
        if (field(te, "currentTask") == null && stored instanceof Long && (Long) stored > 0) fine.add("it has power and is between jobs (still building its frame, or done)");
        if (!pipeNext(w, pos) && !inventoryNext(w, pos)) problems.add("nothing takes what it digs: put a chest or a pipe on it");
        if (problems.isEmpty()) fine.add("it has power" + (stored != null ? " (" + stored + ")" : ""));
    }

    // ------------------------------------------------------------------ anything else

    static void generic(World w, BlockPos pos, TileEntity te, List<String> problems, List<String> fine) {
        IEnergyStorage e = te.hasCapability(CapabilityEnergy.ENERGY, null) ? te.getCapability(CapabilityEnergy.ENERGY, null) : null;
        if (e != null) { if (e.getEnergyStored() == 0 && e.canReceive()) problems.add("it has no power (Forge energy)"); else fine.add("it has power (" + e.getEnergyStored() + " of " + e.getMaxEnergyStored() + ")"); }
        int n = 0, full = 0;
        for (ItemStack s : stacks(te)) { n++; if (!s.isEmpty() && s.getCount() >= s.getMaxStackSize()) full++; }
        boolean empty = true;
        for (ItemStack s : stacks(te)) if (!s.isEmpty()) empty = false;
        if (n > 0 && empty) problems.add("it's empty");
        else if (n > 0 && full == n) problems.add("every slot is full");
        if (e == null && n == 0) problems.add("I don't know this kind of machine, and it has no inventory or power I can read");
    }

    // ------------------------------------------------------------------ helpers

    static boolean isPipe(TileEntity t) { String n = t.getClass().getName().toLowerCase(Locale.ROOT); return n.contains("pipe") || n.contains("cable") || n.contains("conduit") || n.contains("duct"); }

    static boolean pipeNext(World w, BlockPos pos) {
        for (EnumFacing f : EnumFacing.values()) { TileEntity t = w.getTileEntity(pos.offset(f)); if (t != null && t.getClass().getName().toLowerCase(Locale.ROOT).contains("pipe")) return true; }
        return false;
    }

    static boolean inventoryNext(World w, BlockPos pos) {
        for (EnumFacing f : EnumFacing.values()) { TileEntity t = w.getTileEntity(pos.offset(f)); if (t instanceof IInventory) return true; }
        return false;
    }

    static List<ItemStack> stacks(TileEntity te) {
        List<ItemStack> l = new ArrayList<>();
        if (te instanceof IInventory) { IInventory i = (IInventory) te; for (int k = 0; k < i.getSizeInventory(); k++) l.add(i.getStackInSlot(k)); return l; }
        IItemHandler h = te.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null) ? te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null) : null;
        if (h != null) for (int k = 0; k < h.getSlots(); k++) l.add(h.getStackInSlot(k));
        return l;
    }

    /** Every class and interface name up the hierarchy, for "is this one of those" without loading the mod's classes. */
    static String chain(Class<?> c) {
        StringBuilder s = new StringBuilder();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) { s.append(k.getName()).append(' '); for (Class<?> i : k.getInterfaces()) s.append(i.getName()).append(' '); }
        return s.toString();
    }

    static Class<?> cls(String n) { try { return Class.forName(n); } catch (Throwable t) { return null; } }

    static Field fieldOf(Object o, String name) {
        for (Class<?> k = o == null ? null : o.getClass(); k != null; k = k.getSuperclass())
            try { Field f = k.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) {}
        return null;
    }
    static Object field(Object o, String name) { Field f = fieldOf(o, name); try { return f == null ? null : f.get(o); } catch (Throwable t) { return null; } }
    static int intField(Object o, String name, int d) { Object v = field(o, name); return v instanceof Number ? ((Number) v).intValue() : d; }
    static boolean boolField(Object o, String name, boolean d) { Object v = field(o, name); return v instanceof Boolean ? (Boolean) v : d; }

    static Method method(Object o, String name, Class<?>... args) {
        for (Class<?> k = o == null ? null : o.getClass(); k != null; k = k.getSuperclass())
            try { Method m = k.getDeclaredMethod(name, args); m.setAccessible(true); return m; } catch (NoSuchMethodException ignored) {}
        return null;
    }
    static Object call(Object o, String name) { return callArgs(o, name, new Class<?>[0]); }
    static Object callArgs(Object o, String name, Class<?>[] types, Object... args) { Method m = method(o, name, types); try { return m == null ? null : m.invoke(o, args); } catch (Throwable t) { return null; } }
    static boolean boolCall(Object o, String name, boolean d) { Object v = call(o, name); return v instanceof Boolean ? (Boolean) v : d; }
    static float floatCall(Object o, String name) { Object v = call(o, name); return v instanceof Number ? ((Number) v).floatValue() : 0; }
}
