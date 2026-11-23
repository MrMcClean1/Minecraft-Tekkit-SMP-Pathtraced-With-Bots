package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.*;

/**
 * Machines of other mods that aren't a 3 x 3 grid, read from each mod's own recipe lists when the server starts, as
 * recipes the planner can use (AssemblyRecipe, as Galacticraft's in GcAssembly): Forestry's Carpenter, with its
 * liquid planned from what makes it (water buckets, or the Squeezer's inputs, the Squeezer kept as a tool); Mystcraft's
 * linking book as a player makes one (a linking panel from paper at the Ink Mixer, the book from the panel and leather,
 * then the book used once to write the link to where the bot stands).
 */
public final class MachineRecipes {
    private MachineRecipes() {}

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

    static Ingredient of(Collection<ItemStack> alts) {
        List<ItemStack> l = new ArrayList<>();
        for (ItemStack s : alts) if (s != null && !s.isEmpty()) l.add(s);
        return l.isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks(l.toArray(new ItemStack[0]));
    }

    public static void read() {
        all.clear();
        try { forestry(); } catch (Throwable t) { TekkitBots.LOG.warn("Forestry carpenter recipes not read", t); }
        try { mystcraft(); } catch (Throwable t) { TekkitBots.LOG.warn("Mystcraft linking book steps not read", t); }
        try { uuMatter(); } catch (Throwable t) { TekkitBots.LOG.warn("IC2 UU-matter steps not read", t); }
        try { enricher(); } catch (Throwable t) { TekkitBots.LOG.warn("IC2 uranium enricher recipes not read", t); }
        Map<String, Integer> n = new TreeMap<>();
        for (AssemblyRecipe r : all) n.merge(r.machine, 1, Integer::sum);
        TekkitBots.LOG.info("Other mods' machines: {}", n);
    }

    // ------------------------------------------------------------------ Forestry: the Carpenter (and the Squeezer for its liquids)

    /** For each liquid the Squeezer makes: every single input that gives it (vanilla first), and the least one gives (mB). */
    static final Map<String, List<ItemStack>> squeezedFrom = new HashMap<>();
    static final Map<String, Integer> squeezedLeast = new HashMap<>();

    static Collection<?> recipes(Object manager) throws Exception {
        return (Collection<?>) manager.getClass().getMethod("recipes").invoke(manager);
    }

    static void forestry() throws Exception {
        if (item("forestry:carpenter", 0).isEmpty()) return;
        Class<?> rm = Class.forName("forestry.api.recipes.RecipeManagers");
        squeezedFrom.clear(); squeezedLeast.clear();
        Object sq = rm.getField("squeezerManager").get(null);
        if (sq != null) for (Object r : recipes(sq)) {
            NonNullList<?> res = (NonNullList<?>) r.getClass().getMethod("getResources").invoke(r);
            net.minecraftforge.fluids.FluidStack out = (net.minecraftforge.fluids.FluidStack) r.getClass().getMethod("getFluidOutput").invoke(r);
            if (out == null || res.size() != 1 || ((ItemStack) res.get(0)).isEmpty()) continue; // one input kind only
            ItemStack in = ((ItemStack) res.get(0)).copy();
            int per = out.amount / Math.max(1, in.getCount());
            String f = out.getFluid().getName();
            if (per <= 0) continue;
            in.setCount(1);
            List<ItemStack> l = squeezedFrom.computeIfAbsent(f, k -> new ArrayList<>());
            if (in.getItem().getRegistryName() != null && in.getItem().getRegistryName().getNamespace().equals("minecraft")) l.add(0, in); else l.add(in);
            squeezedLeast.merge(f, per, Math::min);
        }
        ItemStack carpenter = item("forestry:carpenter", 0), squeezer = item("forestry:squeezer", 0);
        Object cm = rm.getField("carpenterManager").get(null);
        for (Object r : recipes(cm)) {
            Object grid = r.getClass().getMethod("getCraftingGridRecipe").invoke(r);
            ItemStack out = (ItemStack) grid.getClass().getMethod("getOutput").invoke(grid);
            if (out == null || out.isEmpty()) continue;
            NonNullList<Ingredient> parts = NonNullList.create();
            for (Object slot : (NonNullList<?>) grid.getClass().getMethod("getRawIngredients").invoke(grid)) {
                @SuppressWarnings("unchecked") Ingredient g = of((Collection<ItemStack>) slot);
                if (g != Ingredient.EMPTY) parts.add(g);
            }
            ItemStack box = (ItemStack) r.getClass().getMethod("getBox").invoke(r);
            if (box != null && !box.isEmpty()) parts.add(Ingredient.fromStacks(box));
            AssemblyRecipe a = new AssemblyRecipe("Carpenter", out.copy(), carpenter, parts);
            net.minecraftforge.fluids.FluidStack fluid = (net.minecraftforge.fluids.FluidStack) r.getClass().getMethod("getFluidResource").invoke(r);
            if (fluid != null && fluid.amount > 0 && !liquid(a, fluid, squeezer)) continue; // a liquid with no way to get it
            if (parts.isEmpty()) continue;
            add(a);
        }
    }

    /** The recipe's liquid as what makes it: water by the bucket (the buckets come back), else any of the Squeezer's inputs for it (the Squeezer kept). */
    static boolean liquid(AssemblyRecipe a, net.minecraftforge.fluids.FluidStack fluid, ItemStack squeezer) {
        String f = fluid.getFluid().getName();
        if (f.equals("water")) {
            for (int i = 0; i < (fluid.amount + 999) / 1000; i++) a.parts.add(Ingredient.fromStacks(new ItemStack(Items.WATER_BUCKET)));
            return true;
        }
        List<ItemStack> from = squeezedFrom.get(f);
        if (from == null || from.isEmpty() || squeezer.isEmpty()) return false;
        int per = squeezedLeast.get(f), n = (fluid.amount + per - 1) / per; // enough whichever of them it squeezes
        Ingredient any = Ingredient.fromStacks(from.toArray(new ItemStack[0]));
        for (int i = 0; i < n; i++) a.parts.add(any);
        a.keep.add(a.parts.size()); a.parts.add(Ingredient.fromStacks(squeezer));
        return true;
    }

    // ------------------------------------------------------------------ Mystcraft: the linking book

    static void mystcraft() throws Exception {
        ItemStack mixer = item("mystcraft:blockinkmixer", 0), vial = item("mystcraft:vial", 0), table = new ItemStack(net.minecraft.init.Blocks.CRAFTING_TABLE);
        if (mixer.isEmpty() || vial.isEmpty()) return;
        Class<?> page = Class.forName("com.xcompwiz.mystcraft.page.Page");
        ItemStack panel = (ItemStack) page.getMethod("createLinkPage").invoke(null);
        // a linking panel: paper at the Ink Mixer, its basin filled from an ink vial
        NonNullList<Ingredient> p1 = NonNullList.create();
        p1.add(Ingredient.fromStacks(new ItemStack(Items.PAPER)));
        p1.add(Ingredient.fromStacks(vial));
        add(new AssemblyRecipe("Ink Mixer", panel.copy(), mixer, p1));
        // the unlinked book: the panel and leather, in the crafting grid (Mystcraft's own recipe, which the planner can't read)
        ItemStack unlinked = (ItemStack) Class.forName("com.xcompwiz.mystcraft.item.ItemLinkbookUnlinked").getMethod("createItem", ItemStack.class, ItemStack.class).invoke(null, panel.copy(), new ItemStack(Items.LEATHER));
        if (unlinked == null || unlinked.isEmpty()) return;
        NonNullList<Ingredient> p2 = NonNullList.create();
        p2.add(Ingredient.fromStacks(panel.copy()));
        p2.add(Ingredient.fromStacks(new ItemStack(Items.LEATHER)));
        AssemblyRecipe book = new AssemblyRecipe("crafting grid (linking book)", unlinked.copy(), table, p2);
        book.power = false;
        add(book);
        // the linking book: the unlinked book used once, which writes the link to where the bot stands (Mystcraft's own code)
        ItemStack linked = item("mystcraft:linkbook", 0);
        if (linked.isEmpty()) return;
        NonNullList<Ingredient> p3 = NonNullList.create();
        p3.add(Ingredient.fromStacks(unlinked.copy()));
        AssemblyRecipe link = new AssemblyRecipe("linking book (used once)", linked, table, p3);
        link.power = false;
        link.finish = (pl, b) -> {
            ItemStack held = pl.getHeldItemMainhand();
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, b);
            ItemStack out;
            try { out = b.getItem().onItemRightClick(pl.world, pl, net.minecraft.util.EnumHand.MAIN_HAND).getResult(); }
            catch (Throwable t) { TekkitBots.LOG.warn("linking a book failed", t); out = ItemStack.EMPTY; }
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            return out != null && out.getItem().getRegistryName() != null && out.getItem().getRegistryName().toString().equals("mystcraft:linkbook") ? out : ItemStack.EMPTY;
        };
        add(link);
    }

    // ------------------------------------------------------------------ IC2 Classic: UU-matter

    /**
     * UU-matter from the Mass Fabricator with scrap as its amplifier, the scrap from the Recycler (one in eight of what
     * goes in, cobblestone being the cheapest). The recipes that take UU-matter are ordinary crafting recipes, read
     * already. (The energy is the power the bot gives every machine, coal now and then, not the fabricator's own EU.)
     */
    static void uuMatter() {
        ItemStack uu = item("ic2:itemmisc", 202), scrap = item("ic2:itemmisc", 200);
        ItemStack recycler = item("ic2:blockmachinelv", 7), fab = item("ic2:blockmachinehv", 1);
        if (uu.isEmpty() || scrap.isEmpty() || recycler.isEmpty() || fab.isEmpty()) return;
        NonNullList<Ingredient> r = NonNullList.create();
        for (int k = 0; k < 8; k++) r.add(Ingredient.fromStacks(new ItemStack(net.minecraft.init.Blocks.COBBLESTONE)));
        add(new AssemblyRecipe("Recycler", scrap.copy(), recycler, r));
        NonNullList<Ingredient> f = NonNullList.create();
        for (int k = 0; k < 8; k++) f.add(Ingredient.fromStacks(scrap.copy()));
        add(new AssemblyRecipe("Mass Fabricator", uu.copy(), fab, f));
    }

    /**
     * IC2 Classic's Uranium Enricher: a refined uranium ingot and its enriching item (redstone, blaze powder, an ender
     * pearl...) as many as the ingot costs, to an enriched ingot (the advanced solar panel needs the ender pearl one).
     */
    static void enricher() throws Exception {
        ItemStack station = item("ic2:blockmachinehv", 3);
        if (station.isEmpty()) return;
        Class<?> te = Class.forName("ic2.core.block.machine.high.TileEntityUraniumEnricher");
        ItemStack uranium = (ItemStack) te.getMethod("getReference").invoke(null);
        List<?> types = (List<?>) te.getField("RECIPE_LIST").get(null);
        if (uranium == null || uranium.isEmpty() || types == null) return;
        for (Object u : types) {
            ItemStack out = (ItemStack) u.getClass().getMethod("getUraniumIngot").invoke(u);
            ItemStack with = (ItemStack) u.getClass().getMethod("getIngridient").invoke(u);
            int points = (Integer) u.getClass().getMethod("getIngrientPoints").invoke(u), cost = (Integer) u.getClass().getMethod("getIngridientCost").invoke(u);
            if (out == null || out.isEmpty() || with == null || with.isEmpty() || points <= 0) continue;
            NonNullList<Ingredient> parts = NonNullList.create();
            ItemStack one = uranium.copy(); one.setCount(1);
            parts.add(Ingredient.fromStacks(one));
            ItemStack w = with.copy(); w.setCount(1);
            for (int k = 0; k < Math.max(1, (cost + points - 1) / points); k++) parts.add(Ingredient.fromStacks(w));
            add(new AssemblyRecipe("Uranium Enricher", out.copy(), station, parts));
        }
    }
}
