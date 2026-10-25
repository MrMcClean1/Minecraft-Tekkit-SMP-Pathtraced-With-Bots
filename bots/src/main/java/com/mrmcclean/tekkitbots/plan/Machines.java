package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Machines a bot can run, with their recipes read from the mod when the server starts (IndustrialCraft 2 Classic,
 * or IndustrialCraft 2 through its API): the macerator, extractor and compressor. Each needs power, which a bot
 * gives it the simple way: a generator right next to it, fed coal.
 */
public final class Machines {
    private Machines() {}

    public static final class Kind {
        public final String name, field; public final ItemStack item; public final boolean powered;
        Kind(String name, String field, ItemStack item, boolean powered) { this.name = name; this.field = field; this.item = item; this.powered = powered; }
    }

    public static final class Recipe {
        public final Kind kind; public final List<ItemStack> inputs; public final int amount; public final ItemStack output;
        Recipe(Kind kind, List<ItemStack> inputs, int amount, ItemStack output) { this.kind = kind; this.inputs = inputs; this.amount = Math.max(1, amount); this.output = output; }
        public boolean takes(ItemStack s) { for (ItemStack i : inputs) if (Knowledge.sameItem(i, s)) return true; return false; }
        public Want input() { return Want.of(inputs.get(0)); }
    }

    public static final List<Kind> kinds = new ArrayList<>();
    public static final Map<Item, List<Recipe>> byOutput = new HashMap<>();
    public static final List<Recipe> all = new ArrayList<>();
    public static ItemStack generator = ItemStack.EMPTY;

    public static void build() {
        kinds.clear(); byOutput.clear(); all.clear();
        generator = stack("ic2:blockgenerator", 0);
        if (generator.isEmpty()) generator = ic2Item("te", "generator");
        String[][] defs = {{"macerator", "3"}, {"extractor", "4"}, {"compressor", "5"}};
        for (String[] d : defs) {
            ItemStack it = stack("ic2:blockmachinelv", Integer.parseInt(d[1]));
            if (it.isEmpty()) it = ic2Item("te", d[0]);
            if (it.isEmpty()) continue;
            Kind k = new Kind(d[0], d[0], it, true);
            int n = read(k);
            if (n > 0) kinds.add(k);
        }
        if (!all.isEmpty()) TekkitBots.LOG.info("Bots can run {} machines ({} recipes){}", kinds.size(), all.size(), generator.isEmpty() ? ", but found no generator" : "");
    }

    private static ItemStack stack(String id, int meta) {
        Item i = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        return i == null ? ItemStack.EMPTY : new ItemStack(i, 1, meta);
    }

    private static ItemStack ic2Item(String name, String variant) {
        try {
            Class<?> c = Class.forName("ic2.api.item.IC2Items");
            Object o = c.getMethod("getItem", String.class, String.class).invoke(null, name, variant);
            return o instanceof ItemStack ? ((ItemStack) o).copy() : ItemStack.EMPTY;
        } catch (Throwable e) { return ItemStack.EMPTY; }
    }

    /** Reads a machine's recipes; how many it found. */
    @SuppressWarnings("unchecked")
    private static int read(Kind k) {
        int n = 0;
        try { // IC2 Classic
            Field f = Class.forName("ic2.api.classic.recipe.ClassicRecipes").getField(k.field);
            Object list = f.get(null);
            if (list != null) {
                for (Object e : (List<Object>) call(list, "getRecipeMap")) {
                    Object out = call(call(e, "getOutput"), "getAllOutputs");
                    if (add(k, call(e, "getInput"), (Collection<ItemStack>) out)) n++;
                }
            }
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable e) { TekkitBots.LOG.debug("Reading {} recipes (Classic) failed: {}", k.name, e.toString()); }
        if (n > 0) return n;
        try { // IC2 (experimental) API
            Field f = Class.forName("ic2.api.recipe.Recipes").getField(k.field);
            Object mgr = f.get(null);
            if (mgr != null) for (Object r : (Iterable<Object>) call(mgr, "getRecipes")) {
                Object out = call(r, "getOutput");
                if (out instanceof Collection && add(k, call(r, "getInput"), (Collection<ItemStack>) out)) n++;
            }
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable e) { TekkitBots.LOG.debug("Reading {} recipes failed: {}", k.name, e.toString()); }
        return n;
    }

    @SuppressWarnings("unchecked")
    private static boolean add(Kind k, Object input, Collection<ItemStack> outs) throws Exception {
        if (input == null || outs == null || outs.isEmpty()) return false;
        List<ItemStack> ins = new ArrayList<>();
        for (ItemStack s : (List<ItemStack>) call(input, "getInputs")) if (s != null && !s.isEmpty()) ins.add(s.copy());
        if (ins.isEmpty()) return false;
        int amount = (Integer) call(input, "getAmount");
        ItemStack out = outs.iterator().next();
        if (out == null || out.isEmpty()) return false;
        Recipe r = new Recipe(k, ins, amount, out.copy());
        all.add(r);
        byOutput.computeIfAbsent(out.getItem(), x -> new ArrayList<>()).add(r);
        return true;
    }

    private static Object call(Object o, String m) throws Exception {
        Method mm = o.getClass().getMethod(m);
        mm.setAccessible(true);
        return mm.invoke(o);
    }

    public static List<Recipe> forOutput(Item it) { List<Recipe> l = byOutput.get(it); return l == null ? Collections.emptyList() : l; }

    public static Kind kindOf(ItemStack machineItem) {
        for (Kind k : kinds) if (Knowledge.sameItem(k.item, machineItem)) return k;
        return null;
    }

    /** A tile entity's slots as seen from one side (Forge's own, or a wrapper for older inventories). */
    public static IItemHandler handler(TileEntity te, EnumFacing side) {
        if (te == null) return null;
        try {
            if (te.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side)) return te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side);
        } catch (Throwable ignored) {}
        if (te instanceof ISidedInventory) return new SidedInvWrapper((ISidedInventory) te, side);
        if (te instanceof IInventory) return new InvWrapper((IInventory) te);
        return null;
    }
}
