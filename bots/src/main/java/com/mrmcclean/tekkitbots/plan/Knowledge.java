package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

/**
 * What every bot knows about the game, read from the game itself when the server starts, so modded content counts
 * the same as vanilla: every crafting recipe (by what it makes), every furnace recipe, which blocks drop which items,
 * which blocks occur naturally, which mobs drop what, and a rough cost for every item (how much work it is to get).
 */
public final class Knowledge {
    private Knowledge() {}

    public static final Map<Item, List<IRecipe>> recipesFor = new HashMap<>();
    public static final Map<Item, List<ItemStack>> smeltFrom = new HashMap<>();     // output item -> inputs
    public static final Map<Item, List<IBlockState>> droppedBy = new HashMap<>();   // item -> natural block states that drop it
    public static final Map<Item, String> huntFor = new HashMap<>();                // item -> entity id
    public static final Set<IBlockState> natural = new HashSet<>();
    /** "stateId|itemId" -> share of breaks that drop it (from 16 tries). */
    public static final Map<String, Float> dropRate = new HashMap<>();
    /** "stateId|itemId" -> the item variants (meta) that block state was seen to drop (uranium ore drops one IC2 resource, not every one). */
    public static final Map<String, Set<Integer>> dropMetas = new HashMap<>();
    public static final List<ItemStack> fuels = new ArrayList<>();
    private static final Map<String, Double> costs = new HashMap<>();
    public static boolean ready;
    public static int recipeCount, stateCount;

    // ------------------------------------------------------------------ building

    public static void build(World w) {
        long t0 = System.nanoTime();
        dropRate.clear();
        recipesFor.clear(); smeltFrom.clear(); droppedBy.clear(); dropMetas.clear(); natural.clear(); costs.clear(); fuels.clear(); huntFor.clear();
        recipeCount = 0;
        for (IRecipe r : ForgeRegistries.RECIPES) {
            try {
                if (r.isDynamic()) continue;
                if (MachineRecipes.isArcane(r)) continue; // Thaumcraft's arcane recipes: at the Arcane Workbench, with vis crystals (MachineRecipes)
                ItemStack out = r.getRecipeOutput();
                if (out.isEmpty()) continue;
                NonNullList<Ingredient> ing = ingredientsOf(r);
                if (ing.isEmpty()) continue;
                boolean any = false;
                for (Ingredient i : ing) if (i != Ingredient.EMPTY && i.getMatchingStacks().length > 0) any = true;
                if (!any) continue;
                recipesFor.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(r);
                recipeCount++;
            } catch (Throwable ignored) {}
        }
        try { readStations(); } catch (Throwable e) { TekkitBots.LOG.warn("Reading machine crafting grids failed", e); }
        try { GcAssembly.read(); } catch (Throwable e) { TekkitBots.LOG.warn("Reading Galacticraft machines failed", e); }
        try { MachineRecipes.read(); } catch (Throwable e) { TekkitBots.LOG.warn("Reading other mods' machines failed", e); } // Forestry's Carpenter and others
        for (Map.Entry<ItemStack, ItemStack> e : FurnaceRecipes.instance().getSmeltingList().entrySet()) {
            if (e.getValue().isEmpty() || e.getKey().isEmpty()) continue;
            smeltFrom.computeIfAbsent(e.getValue().getItem(), k -> new ArrayList<>()).add(e.getKey());
        }
        // natural blocks and their drops
        Random rand = new Random(1);
        stateCount = 0;
        for (Block b : ForgeRegistries.BLOCKS) {
            for (IBlockState s : b.getBlockState().getValidStates()) {
                if (!isNatural(s)) continue;
                natural.add(s);
                stateCount++;
                // how often each item drops (grass dropping a modded dust now and then shouldn't make it a way to get dust)
                Map<Item, Integer> hits = new HashMap<>();
                Map<Item, Set<Integer>> metas = new HashMap<>();
                final int samples = 16;
                for (int k = 0; k < samples; k++) {
                    Set<Item> once = new HashSet<>();
                    try {
                        NonNullList<ItemStack> l = NonNullList.create();
                        b.getDrops(l, w, BlockPos.ORIGIN.up(250), s, 0);
                        for (ItemStack st : l) if (!st.isEmpty()) { once.add(st.getItem()); metas.computeIfAbsent(st.getItem(), x -> new HashSet<>()).add(st.getMetadata()); }
                    } catch (Throwable e) {
                        try { Item it = b.getItemDropped(s, rand, 0); if (it != null && it != Items.AIR) once.add(it); } catch (Throwable ignored) {}
                    }
                    for (Item it : once) hits.merge(it, 1, Integer::sum);
                }
                for (Map.Entry<Item, Integer> e : hits.entrySet()) {
                    droppedBy.computeIfAbsent(e.getKey(), x -> new ArrayList<>()).add(s);
                    dropRate.put(Block.getStateId(s) + "|" + Item.getIdFromItem(e.getKey()), e.getValue() / (float) samples);
                    if (metas.containsKey(e.getKey())) dropMetas.put(Block.getStateId(s) + "|" + Item.getIdFromItem(e.getKey()), metas.get(e.getKey()));
                }
            }
        }
        for (Item it : ForgeRegistries.ITEMS) {
            ItemStack st = new ItemStack(it);
            try { if (TileEntityFurnace.getItemBurnTime(st) >= 200) fuels.add(st); } catch (Throwable ignored) {}
        }
        huntFor.put(Items.LEATHER, "minecraft:cow");
        huntFor.put(Items.BEEF, "minecraft:cow");
        huntFor.put(Items.PORKCHOP, "minecraft:pig");
        huntFor.put(Items.CHICKEN, "minecraft:chicken");
        huntFor.put(Items.FEATHER, "minecraft:chicken");
        huntFor.put(Items.MUTTON, "minecraft:sheep");
        huntFor.put(Item.getItemFromBlock(Blocks.WOOL), "minecraft:sheep");
        huntFor.put(Items.STRING, "minecraft:spider");
        huntFor.put(Items.SPIDER_EYE, "minecraft:spider");
        huntFor.put(Items.BONE, "minecraft:skeleton");
        huntFor.put(Items.ARROW, "minecraft:skeleton");
        huntFor.put(Items.GUNPOWDER, "minecraft:creeper");
        huntFor.put(Items.ROTTEN_FLESH, "minecraft:zombie");
        huntFor.put(Items.SLIME_BALL, "minecraft:slime");
        huntFor.put(Items.ENDER_PEARL, "minecraft:enderman");
        huntFor.put(Items.BLAZE_ROD, "minecraft:blaze");
        huntFor.put(Items.GHAST_TEAR, "minecraft:ghast");
        try { Machines.build(); } catch (Throwable e) { TekkitBots.LOG.warn("Reading machine recipes failed", e); }
        // every item's cost now, so a bot's first plan doesn't stall a server tick working them out
        long tc = System.nanoTime();
        try { findTapping(); } catch (Throwable e) { TekkitBots.LOG.warn("Looking for rubber trees failed", e); }
        try { priceEverything(); } catch (Throwable e) { TekkitBots.LOG.warn("Pricing items failed", e); }
        try { if (MachineRecipes.afterPricing()) priceEverything(); } catch (Throwable e) { TekkitBots.LOG.warn("Thaumcraft's second look failed", e); } // aspects from any item now priced
        TekkitBots.LOG.info("Bots priced {} items in {} ms", costs.size(), (System.nanoTime() - tc) / 1_000_000);
        TekkitBots.LOG.info("Bots' knowledge: {} recipes for {} items, {} furnace recipes, {} natural block states dropping {} items, {} fuels, in {} ms",
                recipeCount, recipesFor.size(), smeltFrom.size(), stateCount, droppedBy.size(), fuels.size(), (System.nanoTime() - t0) / 1_000_000);
        ready = true;
    }

    // ---- machines that work like a crafting grid: Galacticraft's compressor (coal-fired, 3 x 3 grid)
    /** Recipes made at such a machine instead of a crafting table: recipe -> the machine's item. */
    public static final Map<IRecipe, ItemStack> stationFor = new HashMap<>();

    private static void readStations() {
        stationFor.clear();
        Class<?> types;
        try { types = Class.forName("micdoodle8.mods.galacticraft.core.blocks.BlockMachine$EnumMachineType"); } catch (Throwable t) { return; } // no Galacticraft
        try {
            int meta = (Integer) types.getMethod("getMetadata").invoke(types.getField("COMPRESSOR").get(null));
            Block machine = null;
            for (Block b : ForgeRegistries.BLOCKS) if (b.getClass().getName().equals("micdoodle8.mods.galacticraft.core.blocks.BlockMachine")) machine = b;
            if (machine == null) return;
            ItemStack comp = new ItemStack(machine, 1, meta);
            List<?> l = (List<?>) Class.forName("micdoodle8.mods.galacticraft.api.recipe.CompressorRecipes").getMethod("getRecipeList").invoke(null);
            int n = 0;
            for (Object o : l) {
                if (!(o instanceof IRecipe)) continue;
                IRecipe r = (IRecipe) o;
                ItemStack out = r.getRecipeOutput();
                if (out.isEmpty()) continue;
                recipesFor.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(r);
                stationFor.put(r, comp);
                recipeCount++; n++;
            }
            TekkitBots.LOG.info("Galacticraft compressor: {} recipes, made at the {}", n, comp.getDisplayName());
        } catch (Throwable t) { TekkitBots.LOG.warn("Galacticraft compressor recipes not read", t); }
    }

    private static final Map<IRecipe, NonNullList<Ingredient>> ingCache = new HashMap<>();

    /**
     * A recipe's ingredients. Some mods' recipes (Galacticraft's compressor ones) leave the standard list empty and
     * keep their own input list (getInput(): items, or lists of items for an ore name), so that is read instead.
     */
    public static NonNullList<Ingredient> ingredientsOf(IRecipe r) {
        NonNullList<Ingredient> std = r.getIngredients();
        if (!std.isEmpty()) return std;
        NonNullList<Ingredient> c = ingCache.get(r);
        if (c != null) return c;
        NonNullList<Ingredient> out = NonNullList.create();
        try {
            Object in = r.getClass().getMethod("getInput").invoke(r);
            Iterable<?> items = in instanceof Object[] ? Arrays.asList((Object[]) in) : in instanceof Iterable ? (Iterable<?>) in : Collections.emptyList();
            for (Object o : items) {
                if (o instanceof ItemStack) out.add(((ItemStack) o).isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks((ItemStack) o));
                else if (o instanceof List) { List<?> l = (List<?>) o; List<ItemStack> st = new ArrayList<>(); for (Object x : l) if (x instanceof ItemStack) st.add((ItemStack) x); out.add(st.isEmpty() ? Ingredient.EMPTY : Ingredient.fromStacks(st.toArray(new ItemStack[0]))); }
                else if (o == null) out.add(Ingredient.EMPTY);
            }
        } catch (Throwable ignored) {}
        ingCache.put(r, out);
        return out;
    }

    /** Why the bots know no way to an item: its first recipe's first part with no way, or "nothing makes it". */
    public static String whyNot(ItemStack s) { return whyNot(s, 0); }

    private static String whyNot(ItemStack s, int depth) {
        List<IRecipe> rs = recipesFor.get(s.getItem());
        if (rs == null || rs.isEmpty()) return "no recipe, drop, furnace or machine makes it";
        int matching = 0;
        for (IRecipe r : rs) {
            if (!sameItem(r.getRecipeOutput(), s) && s.getHasSubtypes()) continue;
            matching++;
            ItemStack station = stationFor.get(r);
            if (station != null && cost(station) == Double.POSITIVE_INFINITY) return "needs the " + station.getDisplayName() + (depth < 4 ? ", which " + whyNot(station, depth + 1) : "");
            for (Ingredient ing : ingredientsOf(r)) {
                if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
                if (ingredientCost(ing) == Double.POSITIVE_INFINITY) {
                    ItemStack m = ing.getMatchingStacks()[0];
                    ItemStack mm = m.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m.getItem()) : m;
                    return "needs " + m.getDisplayName() + " (" + m.getItem().getRegistryName() + ":" + m.getMetadata() + ")" + (depth < 4 ? ", which " + whyNot(mm, depth + 1) : "");
                }
            }
        }
        if (matching == 0) return "no recipe, drop, furnace or machine makes it (" + rs.size() + " recipes make others of its kind)";
        return matching + " recipes, all parts known (" + rs.get(0).getClass().getSimpleName() + ")";
    }

    // ---- IndustrialCraft's rubber trees: resin comes from tapping a resin spot with a treetap, not from breaking the log
    public static Block rubberWood;
    public static ItemStack resin = ItemStack.EMPTY, treetap = ItemStack.EMPTY;
    public static net.minecraft.block.properties.IProperty<?> resinProp, collectableProp, resinFacingProp;

    private static void findTapping() {
        rubberWood = null; resin = ItemStack.EMPTY; treetap = ItemStack.EMPTY;
        for (Block b : ForgeRegistries.BLOCKS) if (b.getClass().getSimpleName().equals("BlockRubberWood")) rubberWood = b;
        for (Item i : ForgeRegistries.ITEMS) if (i.getClass().getSimpleName().equals("ItemToolTreetap")) treetap = new ItemStack(i);
        if (rubberWood == null || treetap.isEmpty()) return;
        for (net.minecraft.block.properties.IProperty<?> pr : rubberWood.getBlockState().getProperties()) {
            if (pr.getName().equals("resin")) resinProp = pr;
            else if (pr.getName().equals("collectable")) collectableProp = pr;
            else if (pr.getValueClass() == net.minecraft.util.EnumFacing.class) resinFacingProp = pr;
        }
        // sticky resin: the IC2 item named so (its exact item and meta differ between IC2 versions)
        // its ore name first (IC2 Classic: itemRawRubber), else by name (some items throw on a meta they don't have)
        for (ItemStack o : OreDictionary.getOres("itemRawRubber", false)) if (o.getItem().getRegistryName().getNamespace().equals(treetap.getItem().getRegistryName().getNamespace())) { resin = new ItemStack(o.getItem(), 1, o.getMetadata() == OreDictionary.WILDCARD_VALUE ? 0 : o.getMetadata()); break; }
        String ns = treetap.getItem().getRegistryName().getNamespace();
        outer:
        for (Item i : ForgeRegistries.ITEMS) {
            if (!resin.isEmpty()) break;
            if (!i.getRegistryName().getNamespace().equals(ns)) continue;
            for (int meta = 0; meta < (i.getHasSubtypes() ? 64 : 1); meta++) {
                ItemStack st = new ItemStack(i, 1, meta);
                String k;
                try { k = st.getTranslationKey().toLowerCase(Locale.ROOT); } catch (Throwable t) { continue; }
                if (k.contains("resin") && !k.contains("sheet") && !k.contains("rubber") && !k.contains("block")) { resin = st; break outer; }
            }
        }
        if (resinProp == null || collectableProp == null || resinFacingProp == null) resin = ItemStack.EMPTY;
        TekkitBots.LOG.info("Rubber trees: {} resin {} with {}", rubberWood.getRegistryName(), resin.isEmpty() ? "not found" : resin.getDisplayName(), treetap.getDisplayName());
    }

    /** A rubber log with resin ready to tap: the face it's on, else null. */
    public static net.minecraft.util.EnumFacing tapFace(IBlockState s) {
        if (rubberWood == null || resin.isEmpty() || s.getBlock() != rubberWood) return null;
        try {
            if (!Boolean.TRUE.equals(s.getValue(resinProp)) || !Boolean.TRUE.equals(s.getValue(collectableProp))) return null;
            return (net.minecraft.util.EnumFacing) s.getValue(resinFacingProp);
        } catch (Throwable t) { return null; }
    }

    /** Blocks the world makes by itself: stone, dirt, ores, logs, leaves, plants... (not machines, not planks). */
    public static boolean isNatural(IBlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.AIR || b.hasTileEntity(s) && b != Blocks.MOB_SPAWNER) return false;
        if (b == Blocks.BEDROCK || b == Blocks.MOB_SPAWNER || b instanceof net.minecraft.block.BlockLiquid || b instanceof net.minecraftforge.fluids.IFluidBlock) return false;
        if (b == Blocks.STONE || b == Blocks.DIRT || b == Blocks.GRASS || b == Blocks.SAND || b == Blocks.GRAVEL || b == Blocks.CLAY || b == Blocks.SANDSTONE
                || b == Blocks.NETHERRACK || b == Blocks.SOUL_SAND || b == Blocks.GLOWSTONE || b == Blocks.QUARTZ_ORE || b == Blocks.END_STONE
                || b == Blocks.OBSIDIAN || b == Blocks.SNOW || b == Blocks.SNOW_LAYER || b == Blocks.ICE || b == Blocks.PACKED_ICE || b == Blocks.MYCELIUM
                || b == Blocks.TALLGRASS || b == Blocks.DOUBLE_PLANT || b == Blocks.YELLOW_FLOWER || b == Blocks.RED_FLOWER || b == Blocks.REEDS
                || b == Blocks.CACTUS || b == Blocks.PUMPKIN || b == Blocks.MELON_BLOCK || b == Blocks.WEB || b == Blocks.VINE || b == Blocks.WATERLILY
                || b == Blocks.BROWN_MUSHROOM || b == Blocks.RED_MUSHROOM || b == Blocks.HARDENED_CLAY || b == Blocks.STAINED_HARDENED_CLAY
                || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.DEADBUSH || b == Blocks.MAGMA)
            return true;
        ItemStack form;
        try { form = new ItemStack(b, 1, b.damageDropped(s)); } catch (Throwable e) { return false; }
        if (form.isEmpty()) return false;
        for (int id : OreDictionary.getOreIDs(form)) {
            String n = OreDictionary.getOreName(id);
            if (n.startsWith("ore") || n.equals("logWood") || n.equals("treeLeaves") || n.equals("treeSapling") || n.startsWith("woodRubber")
                    || n.equals("stone") || n.equals("sand") || n.equals("gravel") || n.equals("dirt") || n.equals("grass") || n.startsWith("cropFlax"))
                return true;
        }
        Material m = s.getMaterial();
        return b instanceof net.minecraft.block.BlockLog || b instanceof net.minecraft.block.BlockLeaves || b instanceof net.minecraft.block.BlockOre
                || (b.getRegistryName() != null && b.getRegistryName().getPath().contains("ore") && m == Material.ROCK);
    }

    private static final java.util.concurrent.ConcurrentHashMap<IBlockState, Boolean> oreCache = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<IBlockState, Boolean> logCache = new java.util.concurrent.ConcurrentHashMap<>();

    public static boolean isOre(IBlockState s) {
        return oreCache.computeIfAbsent(s, st -> {
            Block b = st.getBlock();
            if (b instanceof net.minecraft.block.BlockOre || b == Blocks.REDSTONE_ORE || b == Blocks.LIT_REDSTONE_ORE) return true;
            try {
                ItemStack form = new ItemStack(b, 1, b.damageDropped(st));
                for (int id : OreDictionary.getOreIDs(form)) if (OreDictionary.getOreName(id).startsWith("ore")) return true;
            } catch (Throwable ignored) {}
            return false;
        });
    }

    public static boolean isLog(IBlockState s) {
        return logCache.computeIfAbsent(s, st -> {
            if (st.getBlock() instanceof net.minecraft.block.BlockLog) return true;
            try {
                ItemStack form = new ItemStack(st.getBlock(), 1, st.getBlock().damageDropped(st));
                for (int id : OreDictionary.getOreIDs(form)) { String n = OreDictionary.getOreName(id); if (n.equals("logWood") || n.startsWith("woodRubber")) return true; }
            } catch (Throwable ignored) {}
            return false;
        });
    }

    // ------------------------------------------------------------------ costs

    /** How much work an item is (roughly ticks of effort per item); +inf if the bots don't know a way to get it. */
    public static double cost(ItemStack s) {
        if (s.isEmpty()) return 0;
        Double c = costs.get(key(s));
        if (c != null) return c;
        if (s.getMetadata() == OreDictionary.WILDCARD_VALUE || !s.getHasSubtypes()) {
            Double ci = itemCost.get(s.getItem());
            if (ci != null) return ci;
        }
        return Double.POSITIVE_INFINITY;
    }

    public static String key(ItemStack s) { return s.getItem().getRegistryName() + ":" + (s.getHasSubtypes() ? s.getMetadata() : 0); }

    private static final Map<Item, Double> itemCost = new HashMap<>();

    private static void setCost(ItemStack s, double c) {
        String k = key(s);
        Double was = costs.get(k);
        if (was == null || c < was - 1e-9) { costs.put(k, c); changed = true; }
        Double wi = itemCost.get(s.getItem());
        if (wi == null || c < wi) itemCost.put(s.getItem(), c);
    }
    private static boolean changed;

    /** The cheapest of what an ingredient takes. */
    private static double ingredientCost(Ingredient ing) {
        double best = Double.POSITIVE_INFINITY;
        for (ItemStack m : ing.getMatchingStacks()) best = Math.min(best, m.getMetadata() == OreDictionary.WILDCARD_VALUE ? itemCost.getOrDefault(m.getItem(), Double.POSITIVE_INFINITY) : cost(m));
        return best;
    }

    /**
     * Every item's cost, by rounds: what can be gathered or hunted first, then whatever recipes and furnaces make
     * from those, again and again until nothing gets cheaper (a dozen rounds covers the deepest Tekkit chains).
     */
    private static void priceEverything() {
        costs.clear(); itemCost.clear();
        for (Map.Entry<Item, List<IBlockState>> e : droppedBy.entrySet()) {
            double best = Double.POSITIVE_INFINITY;
            for (IBlockState st : e.getValue()) best = Math.min(best, gatherCost(st) / rate(st, e.getKey()));
            if (best < Double.POSITIVE_INFINITY) {
                // the meta it drops: the block's own damageDropped for its states, else 0
                for (IBlockState st : e.getValue()) {
                    int meta = 0;
                    try { if (Item.getItemFromBlock(st.getBlock()) == e.getKey()) meta = st.getBlock().damageDropped(st); } catch (Throwable ignored) {}
                    setCost(new ItemStack(e.getKey(), 1, meta), gatherCost(st) / rate(st, e.getKey()));
                }
            }
        }
        for (Item it : huntFor.keySet()) setCost(new ItemStack(it), 60);
        for (ItemStack s : com.mrmcclean.tekkitbots.act.Dungeons.lootItems()) setCost(s, com.mrmcclean.tekkitbots.act.Dungeons.COST); // dungeon loot: a raid
        for (int round = 0; round < 16; round++) {
            changed = false;
            for (Map.Entry<Item, List<ItemStack>> e : smeltFrom.entrySet())
                for (ItemStack in : e.getValue()) {
                    ItemStack ex = in.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(in.getItem()) : in;
                    double ci = in.getMetadata() == OreDictionary.WILDCARD_VALUE ? itemCost.getOrDefault(in.getItem(), Double.POSITIVE_INFINITY) : cost(ex);
                    if (ci == Double.POSITIVE_INFINITY) continue;
                    ItemStack out = FurnaceRecipes.instance().getSmeltingResult(ex);
                    if (!out.isEmpty()) setCost(out, ci / Math.max(1, out.getCount()) + 15);
                }
            // things a tool gets from the world: a bucket of water or lava, resin from a rubber tree's spot (a treetap)
            if (cost(new ItemStack(Items.BUCKET)) < Double.POSITIVE_INFINITY) {
                setCost(new ItemStack(Items.WATER_BUCKET), cost(new ItemStack(Items.BUCKET)) + 20);
                setCost(new ItemStack(Items.LAVA_BUCKET), cost(new ItemStack(Items.BUCKET)) + 40);
                ItemStack oilB = com.mrmcclean.tekkitbots.act.GcTasks.oilBucket();
                if (!oilB.isEmpty()) setCost(oilB, cost(new ItemStack(Items.BUCKET)) + 60); // crude oil pools (Galacticraft)
            }
            if (!resin.isEmpty() && !treetap.isEmpty() && cost(treetap) < Double.POSITIVE_INFINITY) setCost(resin, 40);
            for (Machines.Recipe mr : Machines.all) {
                double ci = Double.POSITIVE_INFINITY;
                for (ItemStack in : mr.inputs) ci = Math.min(ci, in.getMetadata() == OreDictionary.WILDCARD_VALUE ? itemCost.getOrDefault(in.getItem(), Double.POSITIVE_INFINITY) : cost(in));
                if (ci < Double.POSITIVE_INFINITY) setCost(mr.output, ci * mr.amount / Math.max(1, mr.output.getCount()) + 90); // setting up a machine is work: smelting the ore itself stays cheaper
            }
            for (List<IRecipe> rs : recipesFor.values())
                for (IRecipe r : rs) {
                    double sum = 4;
                    ItemStack station = stationFor.get(r);
                    if (station != null) { double sc = cost(station); if (sc == Double.POSITIVE_INFINITY) continue; sum += 30; } // the machine, and coal for it
                    for (Ingredient ing : ingredientsOf(r)) {
                        if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
                        sum += ingredientCost(ing);
                        if (sum == Double.POSITIVE_INFINITY) break;
                    }
                    if (sum == Double.POSITIVE_INFINITY) continue;
                    ItemStack out = r.getRecipeOutput();
                    setCost(out, sum / Math.max(1, out.getCount()));
                }
            if (!changed) break;
        }
    }

    public static boolean sameItem(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty() || a.getItem() != b.getItem()) return false;
        return !a.getHasSubtypes() || a.getMetadata() == b.getMetadata() || a.getMetadata() == OreDictionary.WILDCARD_VALUE || b.getMetadata() == OreDictionary.WILDCARD_VALUE;
    }

    /** How often breaking this block drops the item (at least 1 in 32 if it was seen at all). */
    public static float rate(IBlockState s, Item it) {
        Float r = dropRate.get(Block.getStateId(s) + "|" + Item.getIdFromItem(it));
        return r == null ? 1f : Math.max(1 / 32f, r);
    }

    /** Work to find and break one of these blocks. */
    public static double gatherCost(IBlockState s) {
        Block b = s.getBlock();
        double base;
        if (isLog(s)) base = 12;
        else if (b == Blocks.STONE || b == Blocks.DIRT || b == Blocks.GRASS || b == Blocks.SAND || b == Blocks.GRAVEL || b == Blocks.NETHERRACK) base = 6;
        else if (isOre(s)) base = oreRarity(s);
        else if (b instanceof net.minecraft.block.BlockLeaves || b == Blocks.TALLGRASS) base = 10;
        else base = 120; // something unusual: only if nothing else gives it
        float h;
        try { h = s.getBlockHardness(null, BlockPos.ORIGIN); } catch (Throwable e) { h = 2; }
        if (h < 0) return Double.POSITIVE_INFINITY;
        return base + h * 4;
    }

    static double oreRarity(IBlockState s) {
        String n = String.valueOf(s.getBlock().getRegistryName()).toLowerCase(Locale.ROOT);
        try {
            ItemStack form = new ItemStack(s.getBlock(), 1, s.getBlock().damageDropped(s));
            for (int id : OreDictionary.getOreIDs(form)) n += " " + OreDictionary.getOreName(id).toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {}
        if (n.contains("coal")) return 25;
        if (n.contains("iron") || n.contains("copper") || n.contains("tin")) return 60;
        if (n.contains("redstone")) return 80;
        if (n.contains("gold") || n.contains("lapis") || n.contains("silver") || n.contains("lead")) return 120;
        if (n.contains("diamond")) return 400;
        if (n.contains("emerald")) return 600;
        if (n.contains("uranium")) return 200;
        return 150;
    }

    /** Usual depth (y) to look for an ore at, before the bot has its own numbers. */
    public static int oreDepth(IBlockState s) {
        String n = String.valueOf(s.getBlock().getRegistryName()).toLowerCase(Locale.ROOT);
        if (n.contains("coal")) return 48;
        if (n.contains("diamond") || n.contains("redstone") || n.contains("gold") || n.contains("lapis") || n.contains("emerald")) return 12;
        if (n.contains("iron")) return 32;
        if (n.contains("copper") || n.contains("tin")) return 40;
        if (n.contains("uranium")) return 20;
        return 30;
    }

    // ------------------------------------------------------------------ lookups

    /** Natural block states that drop something matching this. */
    public static List<IBlockState> sources(Want w) {
        List<IBlockState> out = new ArrayList<>();
        // any of the items it could be: "logs" means oak, birch, rubber wood... whichever is near
        boolean oneVariant = w.items.size() == 1 && !w.example.isEmpty() && w.example.getHasSubtypes();
        String crystal = MachineRecipes.crystalTag(w.example); // a vis crystal of one aspect: that aspect's cluster only
        for (Item it : w.items) {
            List<IBlockState> l = droppedBy.get(it);
            if (l == null) continue;
            for (IBlockState s : l) {
                if (out.contains(s)) continue;
                if (crystal != null && s.getBlock().getRegistryName() != null && !s.getBlock().getRegistryName().getPath().equals("crystal_" + crystal)) continue;
                if (oneVariant) { // only blocks seen to drop this very variant (not just the same item id)
                    Set<Integer> m = dropMetas.get(Block.getStateId(s) + "|" + Item.getIdFromItem(it));
                    if (m != null && !m.contains(w.example.getMetadata())) continue;
                }
                out.add(s);
            }
        }
        return out;
    }

    public static int burnTime(ItemStack s) { try { return TileEntityFurnace.getItemBurnTime(s); } catch (Throwable e) { return 0; } }

    /** Every item that's a tool of this class (pickaxe, axe, shovel) at or above a level, cheapest first. */
    public static List<ItemStack> toolsFor(String toolClass, int level) {
        List<ItemStack> out = new ArrayList<>();
        for (Item it : ForgeRegistries.ITEMS) {
            ItemStack st = new ItemStack(it);
            try {
                if (it.getToolClasses(st).contains(toolClass) && it.getHarvestLevel(st, toolClass, null, null) >= level) out.add(st);
            } catch (Throwable ignored) {}
        }
        out.sort(Comparator.comparingDouble(Knowledge::cost));
        return out;
    }
}
