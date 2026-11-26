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
        try { thaumcraft(); } catch (Throwable t) { TekkitBots.LOG.warn("Thaumcraft steps not read", t); }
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
    // ------------------------------------------------------------------ Thaumcraft 6

    static Class<?> arcane;
    static boolean noThaumcraft;

    /** One of Thaumcraft's arcane recipes (made at the Arcane Workbench with vis crystals, not in a crafting grid). */
    public static boolean isArcane(Object r) {
        if (noThaumcraft) return false;
        try {
            if (arcane == null) arcane = Class.forName("thaumcraft.api.crafting.IArcaneRecipe");
            return arcane.isInstance(r);
        } catch (Throwable t) { noThaumcraft = true; return false; }
    }

    /** Research the bots had Thaumcraft unlock through its own API (the research table's card game isn't played): key, what for. */
    public static final Map<String, String> researchByApi = new TreeMap<>();

    /** Thaumcraft's research for this recipe, unlocked as a player who did it would have it (Thaumcraft's own API). */
    static void research(net.minecraft.entity.player.EntityPlayer p, String key, String what) {
        if (key == null || key.isEmpty()) return;
        try {
            Object im = Class.forName("thaumcraft.api.ThaumcraftApi").getField("internalMethods").get(null);
            Object know = Class.forName("thaumcraft.api.capabilities.ThaumcraftCapabilities").getMethod("getKnowledge", net.minecraft.entity.player.EntityPlayer.class).invoke(null, p);
            for (String k : key.split("[,;&|]")) {
                k = k.trim();
                int at = k.indexOf('@');
                if (at >= 0) k = k.substring(0, at);
                if (k.isEmpty()) continue;
                boolean done = know != null && (Boolean) Class.forName("thaumcraft.api.capabilities.IPlayerKnowledge").getMethod("isResearchComplete", String.class).invoke(know, k);
                if (done) continue;
                Class.forName("thaumcraft.api.internal.IInternalMethodHandler").getMethod("completeResearch", net.minecraft.entity.player.EntityPlayer.class, String.class).invoke(im, p, k); // through the interface: the classes behind it aren't public
                researchByApi.putIfAbsent(k, what);
                TekkitBots.LOG.info("{} has the Thaumcraft research {} (through Thaumcraft's API: the research table isn't played) for {}", p.getName(), k, what);
            }
        } catch (Throwable t) { TekkitBots.LOG.warn("Thaumcraft research " + key + " not unlocked", t); }
    }

    /** For each aspect, a common item that holds most of it: what a bot throws in the crucible (or smelts to essentia) for it. */
    public static final Map<String, Object[]> aspectSource = new HashMap<>();

    static void aspectSources() throws Exception {
        aspectSource.clear();
        java.lang.reflect.Method tags = Class.forName("thaumcraft.common.lib.crafting.ThaumcraftCraftingManager").getMethod("getObjectTags", ItemStack.class);
        String[] common = {"minecraft:cobblestone", "minecraft:dirt", "minecraft:sand", "minecraft:gravel", "minecraft:log", "minecraft:planks", "minecraft:stick", "minecraft:sapling",
                "minecraft:leaves", "minecraft:coal", "minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:redstone", "minecraft:glowstone_dust", "minecraft:string",
                "minecraft:leather", "minecraft:feather", "minecraft:bone", "minecraft:rotten_flesh", "minecraft:gunpowder", "minecraft:glass", "minecraft:clay_ball",
                "minecraft:wheat_seeds", "minecraft:wheat", "minecraft:reeds", "minecraft:flint", "minecraft:obsidian", "minecraft:dye", "minecraft:diamond", "minecraft:emerald",
                "minecraft:ender_pearl", "minecraft:blaze_powder", "minecraft:slime_ball", "minecraft:apple", "minecraft:egg", "minecraft:wool", "minecraft:cactus",
                "minecraft:vine", "minecraft:spider_eye", "minecraft:paper", "minecraft:book", "minecraft:sugar", "minecraft:beef", "minecraft:porkchop", "minecraft:fish",
                "minecraft:netherrack", "minecraft:soul_sand", "minecraft:nether_wart", "minecraft:ice", "minecraft:snowball", "minecraft:water_bucket", "minecraft:lava_bucket",
                "minecraft:quartz", "minecraft:prismarine_shard", "minecraft:ghast_tear", "minecraft:magma_cream", "minecraft:brown_mushroom", "minecraft:red_mushroom",
                "minecraft:pumpkin", "minecraft:melon", "minecraft:carrot", "minecraft:potato", "minecraft:arrow", "minecraft:compass", "minecraft:clock", "minecraft:torch",
                "minecraft:tnt", "minecraft:mossy_cobblestone", "minecraft:stone", "minecraft:clay", "minecraft:brick", "minecraft:iron_bars", "minecraft:rail", "minecraft:lever",
                "minecraft:skull", "minecraft:golden_apple", "minecraft:spider_eye", "minecraft:fermented_spider_eye", "minecraft:poisonous_potato", "minecraft:name_tag",
                "minecraft:saddle", "minecraft:lead", "minecraft:mycelium", "minecraft:end_stone", "minecraft:chorus_fruit", "minecraft:shulker_shell", "minecraft:rabbit_foot"};
        for (String id : common) {
            ItemStack st = item(id, 0);
            if (st.isEmpty()) continue;
            Object list = tags.invoke(null, st);
            if (list == null) continue;
            Object[] as = (Object[]) list.getClass().getMethod("getAspects").invoke(list);
            if (as == null) continue;
            for (Object a : as) {
                if (a == null) continue;
                String tag = (String) a.getClass().getMethod("getTag").invoke(a);
                int n = (Integer) list.getClass().getMethod("getAmount", a.getClass()).invoke(list, a);
                Object[] best = aspectSource.get(tag);
                if (n > 0 && (best == null || n > (Integer) best[1])) aspectSource.put(tag, new Object[]{st, n});
            }
        }
    }

    /** An aspect list as the items that hold it (thrown in, or smelted to essentia); false if an aspect has no common source. */
    static boolean aspectParts(NonNullList<Ingredient> parts, Object list) throws Exception {
        if (list == null) return true;
        Object[] as = (Object[]) list.getClass().getMethod("getAspects").invoke(list);
        if (as == null) return true;
        for (Object a : as) {
            if (a == null) continue;
            String tag = (String) a.getClass().getMethod("getTag").invoke(a);
            int n = (Integer) list.getClass().getMethod("getAmount", a.getClass()).invoke(list, a);
            Object[] src = aspectSource.get(tag);
            if (src == null) { missingAspects.add(tag); return false; }
            for (int k = 0; k < (n + (Integer) src[1] - 1) / (Integer) src[1]; k++) parts.add(crystalTag((ItemStack) src[0]) == null ? Ingredient.fromStacks((ItemStack) src[0]) : crystalOf(tag));
        }
        return true;
    }

    /** Aspects no common item holds (recipes needing them aren't planned). */
    public static final Set<String> missingAspects = new TreeSet<>();

    /** Vis crystals for an arcane recipe: so many crystals of each aspect it names (a crystal's aspect is in its NBT). */
    static void crystalParts(NonNullList<Ingredient> parts, Object list, ItemStack crystal) throws Exception {
        if (list == null || crystal.isEmpty()) return;
        Object[] as = (Object[]) list.getClass().getMethod("getAspects").invoke(list);
        if (as == null) return;
        for (Object a : as) {
            if (a == null) continue;
            int n = (Integer) list.getClass().getMethod("getAmount", a.getClass()).invoke(list, a);
            Ingredient c = crystalOf(a);
            for (int k = 0; k < n; k++) parts.add(c != null ? c : Ingredient.fromStacks(crystal));
        }
    }

    /** A vis crystal of this aspect, as an ingredient that checks the aspect (NBT), or null. */
    static Ingredient crystalOf(Object aspect) {
        try {
            Class<?> asp = Class.forName("thaumcraft.api.aspects.Aspect");
            ItemStack st = (ItemStack) Class.forName("thaumcraft.api.ThaumcraftApiHelper").getMethod("makeCrystal", asp).invoke(null, aspect);
            if (st == null || st.isEmpty()) return null;
            return new net.minecraftforge.common.crafting.IngredientNBT(st) {};
        } catch (Throwable t) { return null; }
    }

    static Ingredient crystalOf(String tag) {
        try { return crystalOf(Class.forName("thaumcraft.api.aspects.Aspect").getMethod("getAspect", String.class).invoke(null, tag)); }
        catch (Throwable t) { return null; }
    }

    static Item crystalItem;

    /** The aspect of a vis crystal ("aer"), or null if it isn't one or has none. */
    public static String crystalTag(ItemStack s) {
        if (crystalItem == null || s.isEmpty() || s.getItem() != crystalItem) return null;
        try {
            Object list = s.getItem().getClass().getMethod("getAspects", ItemStack.class).invoke(s.getItem(), s);
            if (list == null) return null;
            Object[] as = (Object[]) list.getClass().getMethod("getAspects").invoke(list);
            return as == null || as.length == 0 || as[0] == null ? null : (String) as[0].getClass().getMethod("getTag").invoke(as[0]);
        } catch (Throwable t) { return null; }
    }

    static void thaumcraft() throws Exception {
        if (item("thaumcraft:salis_mundus", 0).isEmpty()) return;
        researchByApi.clear(); missingAspects.clear(); pending.clear();
        tcCrucible = crucibleStack(); tcMatrix = item("thaumcraft:infusion_matrix", 0);
        aspectSources();
        ItemStack table = new ItemStack(net.minecraft.init.Blocks.CRAFTING_TABLE), salis = item("thaumcraft:salis_mundus", 0), crystal = item("thaumcraft:crystal_essence", 0);
        ItemStack workbench = item("thaumcraft:arcane_workbench", 0), crucible = item("thaumcraft:crucible", 0), matrix = item("thaumcraft:infusion_matrix", 0);
        // vis crystals: mined from the crystal clusters in caves (the planner's own reading of drops misses them)
        Item ce = crystal.getItem();
        crystalItem = ce;
        for (net.minecraft.block.Block b : ForgeRegistries.BLOCKS) {
            ResourceLocation n = b.getRegistryName();
            if (n == null || !n.getNamespace().equals("thaumcraft") || !n.getPath().startsWith("crystal_")) continue;
            for (net.minecraft.block.state.IBlockState st : b.getBlockState().getValidStates()) {
                Knowledge.natural.add(st);
                Knowledge.droppedBy.computeIfAbsent(ce, x -> new ArrayList<>()).add(st);
                Knowledge.dropRate.put(net.minecraft.block.Block.getStateId(st) + "|" + Item.getIdFromItem(ce), 1f);
            }
        }
        // Salis Mundus: a bowl, flint, redstone and three vis crystals of different aspects, in the crafting grid
        NonNullList<Ingredient> sp = NonNullList.create();
        sp.add(Ingredient.fromStacks(new ItemStack(Items.BOWL))); sp.add(Ingredient.fromStacks(new ItemStack(Items.FLINT))); sp.add(Ingredient.fromStacks(new ItemStack(Items.REDSTONE)));
        for (String tag : new String[]{"aer", "terra", "ignis"}) { Ingredient c = crystalOf(tag); sp.add(c != null ? c : Ingredient.fromStacks(crystal)); } // three different aspects
        AssemblyRecipe sr = new AssemblyRecipe("crafting grid (salis mundus)", salis.copy(), table, sp);
        sr.power = false;
        add(sr);
        // salis on a bookshelf: the Thaumonomicon (read once: its first research); on a crafting table: the Arcane Workbench; on a cauldron: the Crucible
        dust("salis on a bookshelf", new ItemStack(net.minecraft.init.Blocks.BOOKSHELF), item("thaumcraft:thaumonomicon", 0), salis, table, true);
        dust("salis on a crafting table", table.copy(), workbench, salis, table, false);
        dust("salis on a cauldron", new ItemStack(Items.CAULDRON), crucible, salis, table, false);
        // arcane recipes at the Arcane Workbench (vis from the aura around it), crucible and infusion recipes
        List<Object> all = new ArrayList<>();
        for (net.minecraft.item.crafting.IRecipe r : ForgeRegistries.RECIPES) if (isArcane(r)) all.add(r);
        Map<?, ?> tc = (Map<?, ?>) Class.forName("thaumcraft.api.ThaumcraftApi").getMethod("getCraftingRecipes").invoke(null);
        for (Object r : tc.values()) if (!all.contains(r)) all.add(r);
        for (Object r : all) {
            try {
                String cls = r.getClass().getSimpleName();
                if (isArcane(r) && !workbench.isEmpty()) {
                    net.minecraft.item.crafting.IRecipe ir = (net.minecraft.item.crafting.IRecipe) r;
                    ItemStack out = ir.getRecipeOutput();
                    if (out == null || out.isEmpty()) continue;
                    NonNullList<Ingredient> parts = NonNullList.create();
                    for (Ingredient g : ir.getIngredients()) if (g != Ingredient.EMPTY && g.getMatchingStacks().length > 0) parts.add(g);
                    crystalParts(parts, r.getClass().getMethod("getCrystals").invoke(r), crystal);
                    researched(new AssemblyRecipe("Arcane Workbench", out.copy(), workbench, parts), (String) r.getClass().getMethod("getResearch").invoke(r), false);
                } else if (cls.equals("CrucibleRecipe") && !crucible.isEmpty()) {
                    ItemStack out = (ItemStack) r.getClass().getMethod("getRecipeOutput").invoke(r);
                    Ingredient cat = (Ingredient) r.getClass().getMethod("getCatalyst").invoke(r);
                    if (out == null || out.isEmpty() || cat == null || cat.getMatchingStacks().length == 0) continue;
                    NonNullList<Ingredient> parts = NonNullList.create();
                    parts.add(cat);
                    if (!aspectParts(parts, r.getClass().getMethod("getAspects").invoke(r))) { pending.add(r); continue; }
                    researched(new AssemblyRecipe("Crucible", out.copy(), crucible, parts), (String) r.getClass().getMethod("getResearch").invoke(r), true);
                } else if (cls.equals("InfusionRecipe") && !matrix.isEmpty()) {
                    Object o = r.getClass().getMethod("getRecipeOutput").invoke(r);
                    Ingredient in = (Ingredient) r.getClass().getMethod("getRecipeInput").invoke(r);
                    if (!(o instanceof ItemStack) || ((ItemStack) o).isEmpty() || in == null || in.getMatchingStacks().length == 0) continue;
                    NonNullList<Ingredient> parts = NonNullList.create();
                    parts.add(in);
                    @SuppressWarnings("unchecked") NonNullList<Ingredient> comps = (NonNullList<Ingredient>) r.getClass().getMethod("getComponents").invoke(r);
                    for (Ingredient g : comps) if (g != Ingredient.EMPTY && g.getMatchingStacks().length > 0) parts.add(g);
                    if (!aspectParts(parts, r.getClass().getMethod("getAspects").invoke(r))) { pending.add(r); continue; }
                    researched(new AssemblyRecipe("Infusion altar", ((ItemStack) o).copy(), matrix, parts), (String) r.getClass().getMethod("getResearch").invoke(r), true);
                }
            } catch (Throwable t) { TekkitBots.LOG.debug("a Thaumcraft recipe not read", t); }
        }
    }

    /** A Thaumcraft recipe the bot can make once it has the research (Thaumcraft's API unlocks it, as a player who did it). */
    static void researched(AssemblyRecipe a, String research, boolean power) {
        a.power = power;
        ItemStack out = a.output.copy();
        a.finish = (p, first) -> { research(p, research, out.getDisplayName()); return out.copy(); };
        add(a);
    }

    /** Salis Mundus used on a block: the block (and a pinch of salis) become the thing; read once if it's a book. */
    static void dust(String what, ItemStack block, ItemStack out, ItemStack salis, ItemStack table, boolean readIt) {
        if (block.isEmpty() || out.isEmpty()) return;
        NonNullList<Ingredient> p = NonNullList.create();
        p.add(Ingredient.fromStacks(block));
        p.add(Ingredient.fromStacks(salis));
        AssemblyRecipe a = new AssemblyRecipe(what, out.copy(), table, p);
        a.power = false;
        if (readIt) a.finish = (pl, first) -> {
            ItemStack book = out.copy(), held = pl.getHeldItemMainhand();
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, book);
            try { book = book.getItem().onItemRightClick(pl.world, pl, net.minecraft.util.EnumHand.MAIN_HAND).getResult(); } catch (Throwable t) { TekkitBots.LOG.warn("reading the book failed", t); }
            pl.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            return book == null || book.isEmpty() ? out.copy() : book;
        };
        add(a);
    }

    /** Crucible and infusion recipes left out at first (an aspect no common item holds). */
    static final List<Object> pending = new ArrayList<>();
    static ItemStack tcCrucible = ItemStack.EMPTY, tcMatrix = ItemStack.EMPTY;

    static ItemStack crucibleStack() { return item("thaumcraft:crucible", 0); }

    /**
     * Once every item has a price: the aspects no common item held (auram, desidia, permutatio, superbia, tempus...)
     * from any item the bot can get that holds them (the cheapest for the amount), and the recipes waiting on them
     * added. True if any were (the planner prices again).
     */
    public static boolean afterPricing() {
        if (pending.isEmpty() || missingAspects.isEmpty()) return false;
        try {
            java.lang.reflect.Method tags = Class.forName("thaumcraft.common.lib.crafting.ThaumcraftCraftingManager").getMethod("getObjectTags", ItemStack.class);
            Map<String, Double> per = new HashMap<>(); // cost per point of the aspect
            for (Item it : ForgeRegistries.ITEMS) {
                NonNullList<ItemStack> variants = NonNullList.create();
                variants.add(new ItemStack(it));
                if (it.getHasSubtypes()) {
                    Set<Integer> seenMeta = new HashSet<>();
                    seenMeta.add(0);
                    for (net.minecraft.item.crafting.IRecipe recipe : Knowledge.recipesFor.getOrDefault(it, Collections.emptyList())) {
                        ItemStack output = recipe.getRecipeOutput();
                        if (!output.isEmpty() && seenMeta.add(output.getMetadata())) variants.add(output);
                    }
                }
                for (ItemStack st : variants) {
                    double c = Knowledge.cost(st);
                    if (c == Double.POSITIVE_INFINITY || c > 3000) continue;
                    Object list;
                    try { list = tags.invoke(null, st); } catch (Throwable t) { continue; }
                    if (list == null) continue;
                    Object[] as = (Object[]) list.getClass().getMethod("getAspects").invoke(list);
                    if (as == null) continue;
                    for (Object a : as) {
                        if (a == null) continue;
                        String tag = (String) a.getClass().getMethod("getTag").invoke(a);
                        if (!missingAspects.contains(tag)) continue;
                        int n = (Integer) list.getClass().getMethod("getAmount", a.getClass()).invoke(list, a);
                        if (n <= 0) continue;
                        double unit = Math.max(1, c) / n;
                        if (!per.containsKey(tag) || unit < per.get(tag)) { per.put(tag, unit); aspectSource.put(tag, new Object[]{st, n}); }
                    }
                }
            }
            // A stored vis crystal can supply an aspect even when no priced bulk item contains it.
            for (String tag : missingAspects) {
                if (aspectSource.containsKey(tag)) continue;
                Ingredient crystal = crystalOf(tag);
                if (crystal == null) continue;
                ItemStack st = crystal.getMatchingStacks()[0];
                Object aspect = Class.forName("thaumcraft.api.aspects.Aspect").getMethod("getAspect", String.class).invoke(null, tag);
                Object list = tags.invoke(null, st);
                if (list == null || aspect == null) continue;
                int amount = (Integer) list.getClass().getMethod("getAmount", aspect.getClass()).invoke(list, aspect);
                if (amount > 0) aspectSource.put(tag, new Object[]{st, amount});
            }
            List<Object> again = new ArrayList<>(pending);
            pending.clear(); missingAspects.clear();
            int added = 0;
            for (Object r : again) {
                String cls = r.getClass().getSimpleName();
                if (cls.equals("CrucibleRecipe")) {
                    ItemStack out = (ItemStack) r.getClass().getMethod("getRecipeOutput").invoke(r);
                    Ingredient cat = (Ingredient) r.getClass().getMethod("getCatalyst").invoke(r);
                    NonNullList<Ingredient> parts = NonNullList.create();
                    parts.add(cat);
                    if (!aspectParts(parts, r.getClass().getMethod("getAspects").invoke(r))) { pending.add(r); continue; }
                    researched(new AssemblyRecipe("Crucible", out.copy(), tcCrucible, parts), (String) r.getClass().getMethod("getResearch").invoke(r), true);
                    added++;
                } else {
                    Object o = r.getClass().getMethod("getRecipeOutput").invoke(r);
                    Ingredient in = (Ingredient) r.getClass().getMethod("getRecipeInput").invoke(r);
                    NonNullList<Ingredient> parts = NonNullList.create();
                    parts.add(in);
                    @SuppressWarnings("unchecked") NonNullList<Ingredient> comps = (NonNullList<Ingredient>) r.getClass().getMethod("getComponents").invoke(r);
                    for (Ingredient g : comps) if (g != Ingredient.EMPTY && g.getMatchingStacks().length > 0) parts.add(g);
                    if (!aspectParts(parts, r.getClass().getMethod("getAspects").invoke(r))) { pending.add(r); continue; }
                    researched(new AssemblyRecipe("Infusion altar", ((ItemStack) o).copy(), tcMatrix, parts), (String) r.getClass().getMethod("getResearch").invoke(r), true);
                    added++;
                }
            }
            TekkitBots.LOG.info("Thaumcraft, second look: {} recipes added with aspects from any item; still no source for {}", added, missingAspects);
            return added > 0;
        } catch (Throwable t) { TekkitBots.LOG.warn("Thaumcraft second look failed", t); return false; }
    }
}
