package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.*;

/**
 * Galacticraft's machines that aren't a 3 x 3 grid, as recipes the planner can use (AssemblyRecipe), read from the
 * mod when the server starts: the Circuit Fabricator (wafers, the compressor needs one), the NASA Workbench (Tier 1
 * rocket; the buggy and Tier 2/3 and cargo rockets need their schematic, found in dungeons), the Refinery (a bucket
 * of oil to a bucket of fuel) and the Oxygen Compressor (an empty tank filled).
 */
public final class GcAssembly {
    private GcAssembly() {}

    public static final List<AssemblyRecipe> all = new ArrayList<>();

    static ItemStack item(String id, int meta) {
        Item i = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        return i == null ? ItemStack.EMPTY : new ItemStack(i, 1, meta);
    }

    static void add(AssemblyRecipe r) {
        if (r.output.isEmpty() || r.station.isEmpty()) return;
        Knowledge.recipesFor.computeIfAbsent(r.output.getItem(), k -> new ArrayList<>()).add(r);
        Knowledge.stationFor.put(r, r.station);
        Knowledge.recipeCount++;
        all.add(r);
    }

    static Ingredient ing(Object o) {
        if (o instanceof ItemStack) return ((ItemStack) o).isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks((ItemStack) o);
        if (o instanceof List) { List<ItemStack> st = new ArrayList<>(); for (Object x : (List<?>) o) if (x instanceof ItemStack) st.add((ItemStack) x); return st.isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks(st.toArray(new ItemStack[0])); }
        if (o instanceof String) { List<ItemStack> st = net.minecraftforge.oredict.OreDictionary.getOres((String) o); return st.isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks(st.toArray(new ItemStack[0])); }
        return Ingredient.EMPTY;
    }

    public static void read() {
        all.clear();
        if (ForgeRegistries.ITEMS.getValue(new ResourceLocation("galacticraftcore:rocket_workbench")) == null) return; // no Galacticraft
        try { fabricator(); } catch (Throwable t) { TekkitBots.LOG.warn("Galacticraft circuit fabricator recipes not read", t); }
        try { workbench(); } catch (Throwable t) { TekkitBots.LOG.warn("Galacticraft NASA workbench recipes not read", t); }
        try { fluids(); } catch (Throwable t) { TekkitBots.LOG.warn("Galacticraft refinery and oxygen recipes not read", t); }
        TekkitBots.LOG.info("Galacticraft machines: {} recipes (circuit fabricator, NASA workbench, refinery, oxygen compressor)", all.size());
    }

    @SuppressWarnings("unchecked")
    static void fabricator() throws Exception {
        Class<?> c = Class.forName("micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes");
        List<? extends List<Object>> ins = (List<? extends List<Object>>) c.getMethod("getRecipes").invoke(null);
        ItemStack station = item("galacticraftcore:machine2", 4);
        for (int i = 0; i < ins.size(); i++) {
            ItemStack out = (ItemStack) c.getMethod("getOutput", int.class).invoke(null, i);
            if (out == null || out.isEmpty()) continue;
            NonNullList<Ingredient> parts = NonNullList.create();
            for (Object o : ins.get(i)) { Ingredient g = ing(o); if (g != Ingredient.EMPTY) parts.add(g); }
            add(new AssemblyRecipe("Circuit Fabricator", out.copy(), station, parts));
        }
    }

    @SuppressWarnings("unchecked")
    static void workbench() throws Exception {
        Class<?> reg = Class.forName("micdoodle8.mods.galacticraft.api.GalacticraftRegistry");
        ItemStack bench = item("galacticraftcore:rocket_workbench", 0);
        // which list, and the schematic it needs (none for the Tier 1 rocket: every player has that page)
        Object[][] lists = {
                {"getRocketT1Recipes", ItemStack.EMPTY},
                {"getBuggyBenchRecipes", item("galacticraftcore:schematic", 0)},
                {"getRocketT2Recipes", item("galacticraftcore:schematic", 1)},
                {"getRocketT3Recipes", item("galacticraftplanets:schematic", 0)},
                {"getCargoRocketRecipes", item("galacticraftplanets:schematic", 1)},
                {"getAstroMinerRecipes", item("galacticraftplanets:schematic", 2)}};
        for (Object[] l : lists) {
            List<Object> rs;
            try { rs = (List<Object>) reg.getMethod((String) l[0]).invoke(null); } catch (NoSuchMethodException e) { continue; }
            if (rs == null) continue;
            for (Object r : rs) {
                ItemStack out = (ItemStack) r.getClass().getMethod("getRecipeOutput").invoke(r);
                Map<Integer, ItemStack> in = (Map<Integer, ItemStack>) r.getClass().getMethod("getRecipeInput").invoke(r);
                if (out == null || out.isEmpty() || in == null) continue;
                NonNullList<Ingredient> parts = NonNullList.create();
                for (ItemStack s : new TreeMap<>(in).values()) if (s != null && !s.isEmpty()) parts.add(Ingredient.fromStacks(s));
                AssemblyRecipe a = new AssemblyRecipe("NASA Workbench", out.copy(), bench, parts);
                ItemStack schem = (ItemStack) l[1];
                if (!schem.isEmpty()) { a.keep.add(parts.size()); parts.add(Ingredient.fromStacks(schem)); }
                add(a);
            }
        }
    }

    static void fluids() {
        ItemStack oil = item("galacticraftcore:bucket_oil", 0), fuel = item("galacticraftcore:bucket_fuel", 0);
        ItemStack refinery = item("galacticraftcore:refinery", 0);
        if (!oil.isEmpty() && !fuel.isEmpty()) {
            NonNullList<Ingredient> p = NonNullList.create(); p.add(Ingredient.fromStacks(oil));
            add(new AssemblyRecipe("Refinery", fuel, refinery, p));
        }
        // a canister filled with fuel (the Tier 1 booster needs one), at the Refinery's fuel side
        ItemStack emptyCan = item("galacticraftcore:oil_canister_partial", 1001), fuelCan = item("galacticraftcore:fuel_canister_partial", 1);
        if (!emptyCan.isEmpty() && !fuelCan.isEmpty() && !fuel.isEmpty()) {
            NonNullList<Ingredient> p = NonNullList.create(); p.add(Ingredient.fromStacks(emptyCan)); p.add(Ingredient.fromStacks(fuel));
            add(new AssemblyRecipe("Refinery", fuelCan, refinery, p));
        }
        // an empty tank (most damage) filled at the Oxygen Compressor (with an Oxygen Collector next to it)
        String[] tanks = {"light", "med", "heavy"};
        int[] size = {900, 1800, 2700};
        ItemStack compressor = item("galacticraftcore:oxygen_compressor", 0);
        for (int i = 0; i < tanks.length; i++) {
            ItemStack empty = item("galacticraftcore:oxygen_tank_" + tanks[i] + "_full", size[i]), full = item("galacticraftcore:oxygen_tank_" + tanks[i] + "_full", 0);
            if (empty.isEmpty()) continue;
            NonNullList<Ingredient> p = NonNullList.create(); p.add(Ingredient.fromStacks(empty));
            add(new AssemblyRecipe("Oxygen Compressor", full, compressor, p));
        }
    }
}
