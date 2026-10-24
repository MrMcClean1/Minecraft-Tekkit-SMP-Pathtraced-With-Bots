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

    public enum Kind { CRAFT, SMELT, GATHER, HUNT, FILL_BUCKET, NEED_TABLE, NEED_FURNACE, UNKNOWN }

    public static final class Step {
        public final Kind kind;
        public final Want want;          // what this step gets
        public final int count;          // how many of it
        public IRecipe recipe;           // CRAFT
        public int times;                // CRAFT: how many crafts
        public ItemStack input;          // SMELT
        public List<IBlockState> blocks; // GATHER
        public String entity;            // HUNT
        public String why = "";

        Step(Kind kind, Want want, int count) { this.kind = kind; this.want = want; this.count = count; }

        /** Which way of getting things this is, for the bot's experience. */
        public String method() {
            switch (kind) {
                case CRAFT: return "craft:" + (recipe.getRegistryName() == null ? want.key : recipe.getRegistryName().toString());
                case SMELT: return "smelt:" + (input == null ? want.key : Knowledge.key(input));
                case GATHER: return "gather:" + want.key;
                case HUNT: return "hunt:" + entity;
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
                    for (Ingredient ing : r.getIngredients()) if (ing != Ingredient.EMPTY && ing.getMatchingStacks().length > 0 && b.body.count(ing::apply) == 0) return false;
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
        for (Ingredient ing : r.getIngredients()) {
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
        for (Ingredient ing : r.getIngredients()) {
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

    /** The ingredient as something to go and get: the matching item the bot has most of, else the cheapest one. */
    static Want cheapest(Bot b, Ingredient ing) {
        ItemStack most = null, cheap = null;
        int mostN = 0;
        double bc = Double.POSITIVE_INFINITY;
        for (ItemStack m : ing.getMatchingStacks()) {
            ItemStack ex = m.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m.getItem()) : m;
            int have = b.body.count(x -> x.getItem() == ex.getItem() && ing.apply(x));
            if (have > mostN) { mostN = have; most = ex; }
            double c = Knowledge.cost(ex) * (readyToMake(b, ex) ? 0.1 : 1);
            if (c < bc) { bc = c; cheap = ex; }
        }
        ItemStack example = most != null ? most : cheap != null ? cheap : ItemStack.EMPTY;
        return Want.of(ing, example);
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
            for (Ingredient ing : r.getIngredients()) if (ing != Ingredient.EMPTY && ing.getMatchingStacks().length > 0 && b.body.count(ing::apply) == 0) { all = false; break; }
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

    private static Step gatherStep(Bot b, Want want, int need, List<IBlockState> src, Set<String> visiting, int depth) {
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
}
