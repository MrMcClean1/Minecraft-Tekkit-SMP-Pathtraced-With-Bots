package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

/**
 * Works out the next thing to do to end up holding some item: craft it if the ingredients are there, else go after
 * the first missing ingredient (and so on down), smelt it, mine or chop the block it drops from, or hunt the mob
 * that drops it. The bot asks again after every step, so the plan follows what actually happened.
 */
public final class Planner {
    private Planner() {}

    public enum Kind { CRAFT, SMELT, GATHER, HUNT, FILL_BUCKET, TAP, NEED_TABLE, NEED_FURNACE, TRAVEL, MACHINE, RAID, UNKNOWN }

    public static final class Step {
        public final Kind kind;
        public final Want want;          // what this step gets
        public final int count;          // how many of it
        public IRecipe recipe;           // CRAFT
        public int times;                // CRAFT: how many crafts
        public ItemStack input;          // SMELT
        public List<IBlockState> blocks; // GATHER
        public String entity;            // HUNT
        public int dim;                  // TRAVEL
        public Machines.Recipe machine;  // MACHINE
        public String why = "";

        Step(Kind kind, Want want, int count) { this.kind = kind; this.want = want; this.count = count; }

        /** Which way of getting things this is, for the bot's experience. */
        public String method() {
            switch (kind) {
                case CRAFT: return "craft:" + (recipe.getRegistryName() == null ? want.key : recipe.getRegistryName().toString());
                case SMELT: return "smelt:" + (input == null ? want.key : Knowledge.key(input));
                case GATHER: return "gather:" + want.key;
                case HUNT: return "hunt:" + entity;
                case MACHINE: return "machine:" + machine.kind.name + ":" + want.key;
                case TRAVEL: return "travel:" + dim + ":" + want.key;
                default: return kind.name().toLowerCase() + ":" + want.key;
            }
        }

        public String describe() {
            switch (kind) {
                case CRAFT: return "craft " + count + " " + want.name();
                case SMELT: return "smelt " + count + " " + want.name();
                case GATHER: return "gather " + count + " " + want.name();
                case HUNT: return "hunt for " + want.name();
                case FILL_BUCKET: return "fill a bucket";
                case RAID: return "raid the dungeon on " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim) + " for " + want.name();
                case TAP: return "tap rubber trees for " + count + " " + want.name();
                case MACHINE: return "put " + want.name() + " through the " + machine.kind.name;
                case TRAVEL: return "go to " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim) + " for " + want.name();
                default: return kind.name().toLowerCase() + " " + want.name() + (why.isEmpty() ? "" : " (" + why + ")");
            }
        }
    }

    /** The next step towards having count of want, or null if the bot already has them. */
    public static Step next(Bot b, Want want, int count) {
        return next(b, want, count, new HashSet<>(), 0);
    }

    private static Step next(Bot b, Want want, int count, Set<String> visiting, int depth) {
        Body body = b.body;
        int have = body.count(want);
        if (have >= count) return null;
        int need = count - have;
        if (want.example.isEmpty()) return unknown(want, need, "no such item");
        if (depth > 10 || !visiting.add(want.key)) return unknown(want, need, "goes round in circles");
        try {
            // the ways to get it, cheapest first
            List<Option> opts = options(b, want);
            String lastWhy = "nothing makes it";
            for (Option o : opts) {
                Step s = o.step(b, want, need, visiting, depth);
                if (s != null && s.kind != Kind.UNKNOWN) return s;
                if (s != null) lastWhy = s.why;
            }
            return unknown(want, need, lastWhy);
        } finally {
            visiting.remove(want.key);
        }
    }

    private static Step unknown(Want w, int n, String why) { Step s = new Step(Kind.UNKNOWN, w, n); s.why = why; return s; }

    private interface Option { double cost(); String method(); Step step(Bot b, Want want, int need, Set<String> visiting, int depth); default boolean ready(Bot b) { return false; } }

    private static List<Option> options(Bot bot, Want want) {
        List<Option> out = new ArrayList<>();
        ItemStack ex = want.example;
        // water and lava in a bucket
        if (ex.getItem() == Items.WATER_BUCKET || ex.getItem() == Items.LAVA_BUCKET) {
            out.add(new Option() {
                public double cost() { return 20; }
                public String method() { return "fill:" + want.key; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) {
                    Step pre = next(b, Want.of(Items.BUCKET), 1, v, d + 1);
                    if (pre != null) return pre;
                    return new Step(Kind.FILL_BUCKET, w, need);
                }
            });
        }
        // a Galacticraft schematic no recipe makes: the treasure chest at the end of a dungeon on the Moon or Mars
        int raidAt = com.mrmcclean.tekkitbots.act.Dungeons.placeFor(ex);
        if (raidAt != Integer.MIN_VALUE) {
            out.add(new Option() {
                public double cost() { return com.mrmcclean.tekkitbots.act.Dungeons.COST; }
                public String method() { return "raid:" + want.key; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) {
                    Step s = new Step(b.dim() == raidAt ? Kind.RAID : Kind.TRAVEL, w, need);
                    s.dim = raidAt;
                    return s;
                }
            });
        }
        // crude oil in a bucket, from an oil pool (Galacticraft)
        ItemStack oilB = com.mrmcclean.tekkitbots.act.GcTasks.oilBucket();
        if (!oilB.isEmpty() && ex.getItem() == oilB.getItem()) {
            out.add(new Option() {
                public double cost() { return 60; }
                public String method() { return "fill:oil"; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) {
                    Step pre = next(b, Want.of(Items.BUCKET), 1, v, d + 1);
                    if (pre != null) return pre;
                    return new Step(Kind.FILL_BUCKET, w, need);
                }
            });
        }
        // resin from a rubber tree's spot, with a treetap (IndustrialCraft)
        if (!Knowledge.resin.isEmpty() && Knowledge.sameItem(ex, Knowledge.resin)) {
            out.add(new Option() {
                public double cost() { return 40; }
                public String method() { return "tap:" + want.key; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) {
                    Step pre = next(b, Want.of(Knowledge.treetap), 1, v, d + 1);
                    if (pre != null) return pre;
                    return new Step(Kind.TAP, w, need);
                }
            });
        }
        // crafting
        List<IRecipe> rs = Knowledge.recipesFor.get(ex.getItem());
        if (rs != null) for (IRecipe r : rs) {
            if (!want.test(r.getRecipeOutput())) continue;
            final double c = recipeCost(r);
            if (c == Double.POSITIVE_INFINITY) continue;
            out.add(new Option() {
                public double cost() { return c; }
                public String method() { return "craft:" + (r.getRegistryName() == null ? want.key : r.getRegistryName().toString()); }
                public boolean ready(Bot b) {
                    for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) if (ing != Ingredient.EMPTY && ing.getMatchingStacks().length > 0 && b.body.count(ing::apply) == 0) return false;
                    return true;
                }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) { return craftStep(b, w, need, r, v, d); }
            });
        }
        // smelting
        List<ItemStack> ins = Knowledge.smeltFrom.get(ex.getItem());
        if (ins != null) for (ItemStack in : ins) {
            ItemStack input = in.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(in.getItem()) : in;
            if (!want.test(FurnaceRecipes.instance().getSmeltingResult(input))) continue;
            final double c = Knowledge.cost(input) + 15;
            if (c == Double.POSITIVE_INFINITY) continue;
            out.add(new Option() {
                public double cost() { return c; }
                public String method() { return "smelt:" + Knowledge.key(input); }
                public boolean ready(Bot b) { return b.body.count(Want.of(input)) > 0; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) { return smeltStep(b, w, need, input, v, d); }
            });
        }
        // machines (macerator, extractor, compressor)
        if (com.mrmcclean.tekkitbots.BotConfig.useMachines) for (Machines.Recipe mr : Machines.forOutput(ex.getItem())) {
            if (!want.test(mr.output)) continue;
            double ci = Double.POSITIVE_INFINITY;
            for (ItemStack in : mr.inputs) ci = Math.min(ci, Knowledge.cost(in));
            if (ci == Double.POSITIVE_INFINITY) continue;
            final double c = ci * mr.amount / Math.max(1, mr.output.getCount()) + 30 + (machineReady(bot, mr) ? 0 : 200);
            out.add(new Option() {
                public double cost() { return c; }
                public String method() { return "machine:" + mr.kind.name + ":" + want.key; }
                public boolean ready(Bot b) { return machineReady(b, mr) && b.body.count(mr::takes) >= mr.amount; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) { return machineStep(b, w, need, mr, v, d); }
            });
        }
        // gathering from blocks
        List<IBlockState> src = Knowledge.sources(want);
        if (!src.isEmpty()) {
            double c = Double.POSITIVE_INFINITY;
            for (IBlockState s : src) c = Math.min(c, Knowledge.gatherCost(s) / Knowledge.rate(s, ex.getItem()));
            // only the blocks that drop it often enough to be worth it (not grass for a rare dust)
            final float bestRate;
            { float br = 0; for (IBlockState s : src) br = Math.max(br, Knowledge.rate(s, ex.getItem())); bestRate = br; }
            src.removeIf(s -> Knowledge.rate(s, ex.getItem()) < bestRate / 4);
            final double cc = c;
            out.add(new Option() {
                public double cost() { return cc; }
                public String method() { return "gather:" + want.key; }
                public Step step(Bot b, Want w, int need, Set<String> v, int d) { return gatherStep(b, w, need, src, v, d); }
            });
        }
        // hunting
        String mob = Knowledge.huntFor.get(ex.getItem());
        if (mob != null) out.add(new Option() {
            public double cost() { return 60; }
            public String method() { return "hunt:" + mob; }
            public Step step(Bot b, Want w, int need, Set<String> v, int d) { Step s = new Step(Kind.HUNT, w, need); s.entity = mob; return s; }
        });
        // what this bot has learned: ways that failed it cost more, ways it's quick at cost less
        out.sort(Comparator.comparingDouble(o -> o.cost() * bot.experience.factor(o.method(), o.cost() * 20) * (o.ready(bot) ? 0.1 : 1)));
        return out;
    }

    private static double recipeCost(IRecipe r) {
        double sum = 4;
        for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) {
            if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
            double best = Double.POSITIVE_INFINITY;
            for (ItemStack m : ing.getMatchingStacks()) {
                ItemStack ex = m.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m.getItem()) : m;
                best = Math.min(best, Knowledge.cost(ex));
            }
            sum += best;
        }
        return sum / Math.max(1, r.getRecipeOutput().getCount());
    }

    private static Step craftStep(Bot b, Want want, int need, IRecipe r, Set<String> visiting, int depth) {
        int per = Math.max(1, r.getRecipeOutput().getCount());
        int times = (need + per - 1) / per;
        times = Math.min(times, 64);
        // identical ingredients add up
        List<Ingredient> ings = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        outer:
        for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) {
            if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
            for (int i = 0; i < ings.size(); i++) if (sameIngredient(ings.get(i), ing)) { counts.set(i, counts.get(i) + 1); continue outer; }
            ings.add(ing); counts.add(1);
        }
        for (int i = 0; i < ings.size(); i++) {
            Want iw = cheapest(b, ings.get(i));
            int req = counts.get(i) * times;
            if (b.body.count(iw) >= req) continue;
            Step s = next(b, iw, req, visiting, depth + 1);
            if (s != null) return s;
        }
        // made at a machine (Galacticraft's compressor): the machine in the bag and coal to run it, no table
        ItemStack station = Knowledge.stationFor.get(r);
        if (station != null) {
            if (b.body.count(Want.of(station)) == 0) { Step s = next(b, Want.of(station), 1, visiting, depth + 1); if (s != null) return s; }
            if (b.body.count(x -> x.getItem() == Items.COAL) < (times + 3) / 4) { Step s = next(b, Want.of(Items.COAL), (times + 3) / 4, visiting, depth + 1); if (s != null && s.kind != Kind.UNKNOWN) return s; }
            Step s = new Step(Kind.CRAFT, want, need);
            s.recipe = r; s.times = times;
            return s;
        }
        // a 3x3 recipe needs a crafting table close by, or one to put down
        if (!r.canFit(2, 2) && !b.tableNear()) {
            if (b.body.count(Want.of(new ItemStack(Blocks.CRAFTING_TABLE))) == 0) {
                Step s = next(b, Want.of(new ItemStack(Blocks.CRAFTING_TABLE)), 1, visiting, depth + 1);
                if (s != null) return s;
            }
            Step s = new Step(Kind.NEED_TABLE, want, need);
            s.recipe = r; s.times = times;
            return s;
        }
        Step s = new Step(Kind.CRAFT, want, need);
        s.recipe = r; s.times = times;
        return s;
    }

    /**
     * The ingredient as something to go and get: the matching item the bot has most of, else the cheapest one. Among
     * ones that cost about the same (any planks, any logs), the one whose source it has seen nearby, else a vanilla
     * one: "planks" shouldn't mean a kind of tree that doesn't grow round here (a pack's Balsa before oak).
     */
    static Want cheapest(Bot b, Ingredient ing) {
        ItemStack most = null, cheap = null;
        int mostN = 0;
        double bc = Double.POSITIVE_INFINITY;
        List<ItemStack> opts = new ArrayList<>();
        List<Double> costs = new ArrayList<>();
        for (ItemStack m : ing.getMatchingStacks()) {
            ItemStack ex = m.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m.getItem()) : m;
            int have = b.body.count(x -> x.getItem() == ex.getItem() && ing.apply(x));
            if (have > mostN) { mostN = have; most = ex; }
            double c = Knowledge.cost(ex) * (readyToMake(b, ex) ? 0.1 : 1);
            opts.add(ex); costs.add(c);
            if (c < bc) { bc = c; cheap = ex; }
        }
        if (most == null && cheap != null && opts.size() > 1 && bc < Double.POSITIVE_INFINITY) {
            ItemStack near = null, vanilla = null;
            for (int i = 0; i < opts.size(); i++) {
                if (costs.get(i) > bc * 1.5 + 1) continue; // about the same work
                ItemStack ex = opts.get(i);
                if (near == null && seenNear(b, ex, 1)) near = ex;
                if (vanilla == null && ex.getItem().getRegistryName() != null && ex.getItem().getRegistryName().getNamespace().equals("minecraft")) vanilla = ex;
            }
            if (near != null) cheap = near; else if (vanilla != null) cheap = vanilla;
        }
        ItemStack example = most != null ? most : cheap != null ? cheap : ItemStack.EMPTY;
        return Want.of(ing, example);
    }

    /** Something it remembers seeing nearby gives this: its block (oak logs), or (one step on) what it's made from (oak planks). */
    static boolean seenNear(Bot b, ItemStack ex, int depth) {
        List<IBlockState> src = Knowledge.sources(Want.of(ex));
        if (!src.isEmpty()) return b.memory.nearest(b.dim(), src::contains, b.body.feet(), 96) != null;
        if (depth <= 0) return false;
        List<IRecipe> rs = Knowledge.recipesFor.get(ex.getItem());
        if (rs == null) return false;
        for (IRecipe r : rs) {
            if (!Knowledge.sameItem(r.getRecipeOutput(), ex) && ex.getHasSubtypes()) continue;
            for (Ingredient g : r.getIngredients())
                for (ItemStack m : g.getMatchingStacks()) if (seenNear(b, m.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m.getItem()) : m, depth - 1)) return true;
            break; // its first recipe only
        }
        return false;
    }

    /**
     * True if this item can be made straight from what's in the inventory (oak planks with oak logs on hand, iron
     * ingots with ore on hand): among items that are all the same to a recipe, those come first.
     */
    static boolean readyToMake(Bot b, ItemStack ex) {
        List<IRecipe> rs = Knowledge.recipesFor.get(ex.getItem());
        if (rs != null) for (IRecipe r : rs) {
            if (!Knowledge.sameItem(r.getRecipeOutput(), ex)) continue;
            boolean all = true;
            for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) if (ing != Ingredient.EMPTY && ing.getMatchingStacks().length > 0 && b.body.count(ing::apply) == 0) { all = false; break; }
            if (all) return true;
        }
        List<ItemStack> ins = Knowledge.smeltFrom.get(ex.getItem());
        if (ins != null) for (ItemStack in : ins) if (b.body.count(x -> x.getItem() == in.getItem()) > 0) return true;
        return false;
    }

    private static boolean sameIngredient(Ingredient a, Ingredient b) {
        if (a == b) return true;
        ItemStack[] x = a.getMatchingStacks(), y = b.getMatchingStacks();
        if (x.length != y.length) return false;
        for (int i = 0; i < x.length; i++) if (!ItemStack.areItemStacksEqual(x[i], y[i])) return false;
        return true;
    }

    private static Step smeltStep(Bot b, Want want, int need, ItemStack input, Set<String> visiting, int depth) {
        ItemStack res = FurnaceRecipes.instance().getSmeltingResult(input);
        int per = Math.max(1, res.getCount());
        int inputs = (need + per - 1) / per;
        Want in = Want.of(input);
        if (b.body.count(in) < inputs) {
            Step s = next(b, in, inputs, visiting, depth + 1);
            if (s != null) return s;
        }
        // fuel: an item of coal does 8
        int fuelTicks = 0;
        for (ItemStack st : b.entity.inventory.mainInventory) if (!st.isEmpty() && !in.test(st)) fuelTicks += Knowledge.burnTime(st) * st.getCount();
        if (fuelTicks < inputs * 200 + 200) {
            Step s = next(b, Want.ore("coal").example.isEmpty() ? Want.of(Items.COAL) : Want.of(new ItemStack(Items.COAL)), (inputs + 7) / 8, visiting, depth + 1);
            if (s != null && s.kind != Kind.UNKNOWN) return s;
            Step logs = next(b, Want.ore("logWood"), (inputs + 1) / 2, visiting, depth + 1);
            if (logs != null) return logs;
        }
        if (!b.furnaceNear() && b.body.count(Want.of(new ItemStack(Blocks.FURNACE))) == 0) {
            Step s = next(b, Want.of(new ItemStack(Blocks.FURNACE)), 1, visiting, depth + 1);
            if (s != null) return s;
        }
        Step s = new Step(Kind.SMELT, want, need);
        s.input = input.copy();
        s.times = inputs;
        return s;
    }

    /** Is a machine of this kind (and its generator) already down, or in the bag? */
    static boolean machineReady(Bot b, Machines.Recipe mr) {
        boolean m = b.body.count(Want.of(mr.kind.item)) > 0 || b.memory.place("machine:" + mr.kind.name, b.dim()) != null;
        if (!mr.kind.powered || !com.mrmcclean.tekkitbots.BotConfig.powerMachines || Machines.generator.isEmpty()) return m;
        return m && (b.body.count(Want.of(Machines.generator)) > 0 || b.memory.place("generator:" + mr.kind.name, b.dim()) != null);
    }

    private static Step machineStep(Bot b, Want want, int need, Machines.Recipe mr, Set<String> visiting, int depth) {
        int per = Math.max(1, mr.output.getCount());
        int times = Math.min(64, (need + per - 1) / per);
        Want in = Want.of(mr.inputs.get(0));
        for (ItemStack i : mr.inputs) if (b.body.count(Want.of(i)) >= mr.amount * times) { in = Want.of(i); break; }
        if (b.body.count(mr::takes) < mr.amount * times) {
            Step s = next(b, in, mr.amount * times, visiting, depth + 1);
            if (s != null) return s;
        }
        if (b.body.count(Want.of(mr.kind.item)) == 0 && b.memory.place("machine:" + mr.kind.name, b.dim()) == null) {
            Step s = next(b, Want.of(mr.kind.item), 1, visiting, depth + 1);
            if (s != null) return s;
        }
        if (mr.kind.powered && com.mrmcclean.tekkitbots.BotConfig.powerMachines && !Machines.generator.isEmpty()) {
            if (b.body.count(Want.of(Machines.generator)) == 0 && b.memory.place("generator:" + mr.kind.name, b.dim()) == null) {
                Step s = next(b, Want.of(Machines.generator), 1, visiting, depth + 1);
                if (s != null) return s;
            }
            int coal = b.body.count(x -> x.getItem() == Items.COAL);
            if (coal < times / 4 + 1) {
                Step s = next(b, Want.of(Items.COAL), times / 4 + 1, visiting, depth + 1);
                if (s != null && s.kind != Kind.UNKNOWN) return s;
            }
        }
        Step s = new Step(Kind.MACHINE, want, need);
        s.machine = mr;
        s.times = times;
        return s;
    }

    private static Step gatherStep(Bot b, Want want, int need, List<IBlockState> src, Set<String> visiting, int depth) {
        // only what's found in this dimension; the rest may mean a trip
        int here = b.dim();
        List<IBlockState> local = new ArrayList<>(), away = new ArrayList<>();
        for (IBlockState s : src) (foundIn(s, here) ? local : away).add(s);
        if (local.isEmpty() && !away.isEmpty()) {
            Integer there = com.mrmcclean.tekkitbots.travel.Dimensions.homeOf(away.get(0));
            int to = there == null ? 0 : there;
            if (to != here && (to == 0 || com.mrmcclean.tekkitbots.travel.Dimensions.canTravelTo(to))) {
                Step s = new Step(Kind.TRAVEL, want, need);
                s.dim = to;
                return s;
            }
            return unknown(want, need, "it's only found in " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(to));
        }
        if (!local.isEmpty()) src = local;
        // a tool that harvests it, if bare hands don't
        boolean ok = false;
        IBlockState hardest = null;
        for (IBlockState s : src) {
            if (b.body.canHarvestWithInventory(s)) { ok = true; break; }
            if (hardest == null) hardest = s;
        }
        if (!ok && hardest != null) {
            String tool = hardest.getBlock().getHarvestTool(hardest);
            int level = hardest.getBlock().getHarvestLevel(hardest);
            if (tool != null) {
                for (ItemStack t : Knowledge.toolsFor(tool, level)) {
                    if (Knowledge.cost(t) == Double.POSITIVE_INFINITY) continue;
                    Step s = next(b, Want.of(t), 1, visiting, depth + 1);
                    if (s == null) break; // has it (shouldn't happen)
                    if (s.kind != Kind.UNKNOWN) return s;
                }
                return unknown(want, need, "needs a " + tool + " of level " + level);
            }
        }
        Step s = new Step(Kind.GATHER, want, need);
        s.blocks = src;
        return s;
    }

    /** Could this block turn up in this dimension? Overworld kinds of block are in the Twilight Forest too. */
    static boolean foundIn(IBlockState s, int dim) {
        Integer home = com.mrmcclean.tekkitbots.travel.Dimensions.homeOf(s);
        if (home != null) return home == dim;
        com.mrmcclean.tekkitbots.travel.Dimensions.Kind k = com.mrmcclean.tekkitbots.travel.Dimensions.kind(dim);
        return k == com.mrmcclean.tekkitbots.travel.Dimensions.Kind.OVERWORLD || k == com.mrmcclean.tekkitbots.travel.Dimensions.Kind.TWILIGHT || k == com.mrmcclean.tekkitbots.travel.Dimensions.Kind.OTHER;
    }
}
