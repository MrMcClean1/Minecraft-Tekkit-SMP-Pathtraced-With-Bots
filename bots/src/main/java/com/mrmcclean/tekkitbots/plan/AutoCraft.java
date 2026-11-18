package com.mrmcclean.tekkitbots.plan;

import net.minecraft.block.BlockWorkbench;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.crafting.IShapedRecipe;
import net.minecraftforge.fml.common.FMLCommonHandler;

import java.util.*;

/**
 * Multi-level crafting from an inventory: to make a thing, first make the parts it needs (planks, then sticks,
 * then the pickaxe), as deep as needed. Works it all out on a copy of the inventory first, so nothing is used up
 * unless the whole chain works. 3 x 3 recipes need a crafting table within reach. For players (/craft) and bots.
 */
public final class AutoCraft {
    private AutoCraft() {}

    public static final int MAX_DEPTH = 8;

    /** One step of a plan: this recipe, this many times. */
    public static final class Step { public final IRecipe recipe; public int times; Step(IRecipe r, int t) { recipe = r; times = t; } }

    public static boolean tableNear(EntityPlayer p) {
        BlockPos f = p.getPosition();
        for (BlockPos q : BlockPos.getAllInBox(f.add(-4, -2, -4), f.add(4, 3, 4)))
            if (p.world.getBlockState(q).getBlock() instanceof BlockWorkbench) return true;
        return false;
    }

    /** Steps (parts first) to have count of want, or null with the reason in why[0]. */
    public static List<Step> plan(List<ItemStack> inventory, Want want, int count, boolean table, String[] why) {
        List<ItemStack> inv = new ArrayList<>();
        for (ItemStack s : inventory) inv.add(s.copy());
        List<Step> steps = new ArrayList<>();
        int have = take(inv, want, count, true);
        if (have >= count) { why[0] = "you already have " + count; return steps; }
        if (!make(inv, want, count - have, table, steps, new HashSet<>(), 0, why)) return null;
        return steps;
    }

    /** Counts (and removes, if take) up to n matching items from the simulated inventory. */
    private static int take(List<ItemStack> inv, java.util.function.Predicate<ItemStack> w, int n, boolean take) {
        int got = 0;
        for (ItemStack s : inv) {
            if (got >= n) break;
            if (s.isEmpty() || !w.test(s)) continue;
            int k = Math.min(n - got, s.getCount());
            got += k;
            if (take) s.shrink(k);
        }
        return got;
    }

    private static boolean make(List<ItemStack> inv, Want want, int n, boolean table, List<Step> steps, Set<String> making, int depth, String[] why) {
        if (depth > MAX_DEPTH) { why[0] = "the recipe chain is too deep"; return false; }
        String last = "there's no recipe for " + want.name();
        for (net.minecraft.item.Item item : want.items.isEmpty() ? Collections.singletonList(want.example.getItem()) : want.items) {
            List<IRecipe> rs = Knowledge.recipesFor.get(item);
            if (rs == null) continue;
            for (IRecipe r : rs) {
                ItemStack out = r.getRecipeOutput();
                if (out.isEmpty() || !want.test(out)) continue;
                if (!r.canFit(2, 2) && !table) { last = want.name() + " needs a crafting table nearby"; continue; }
                String key = Knowledge.key(out);
                if (making.contains(key)) continue; // a loop (ingots <-> blocks)
                int times = (n + out.getCount() - 1) / out.getCount();
                List<ItemStack> trial = copy(inv);
                List<Step> trialSteps = new ArrayList<>();
                Set<String> mk = new HashSet<>(making); mk.add(key);
                boolean ok = true;
                // each ingredient slot, times over
                Map<Ingredient, Integer> need = new LinkedHashMap<>();
                for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) if (ing != Ingredient.EMPTY && ing.getMatchingStacks().length > 0) need.merge(ing, times, Integer::sum);
                for (Map.Entry<Ingredient, Integer> e : need.entrySet()) {
                    Ingredient ing = e.getKey(); int k = e.getValue();
                    int got = take(trial, ing::apply, k, true);
                    if (got >= k) continue;
                    Want part = Want.of(ing);
                    String[] w2 = new String[1];
                    if (!make(trial, part, k - got, table, trialSteps, mk, depth + 1, w2)) { ok = false; last = w2[0] != null ? w2[0] : "missing " + part.name(); break; }
                    take(trial, ing::apply, k - got, true); // the parts just made
                }
                if (!ok) continue;
                // commit: parts first, then this
                inv.clear(); inv.addAll(trial);
                steps.addAll(trialSteps);
                steps.add(new Step(r, times));
                ItemStack made = out.copy(); made.setCount(out.getCount() * times);
                inv.add(made);
                for (ItemStack rem : remaining(r)) if (!rem.isEmpty()) { ItemStack c = rem.copy(); c.setCount(c.getCount() * times); inv.add(c); }
                return true;
            }
        }
        why[0] = last;
        return false;
    }

    private static List<ItemStack> remaining(IRecipe r) {
        List<ItemStack> out = new ArrayList<>();
        for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) {
            ItemStack[] m = ing.getMatchingStacks();
            if (m.length > 0 && m[0].getItem().hasContainerItem(m[0])) out.add(m[0].getItem().getContainerItem(m[0]));
        }
        return out;
    }

    private static List<ItemStack> copy(List<ItemStack> inv) {
        List<ItemStack> c = new ArrayList<>();
        for (ItemStack s : inv) c.add(s.copy());
        return c;
    }

    /** Runs the steps on a real player's inventory; returns how many crafts were done, or -1 if one failed. */
    public static int run(EntityPlayer p, List<Step> steps) {
        int done = 0;
        for (Step st : steps)
            for (int i = 0; i < st.times; i++) {
                if (craftOnce(p, st.recipe, st.recipe.canFit(2, 2) ? 2 : 3) != null) return -1;
                done++;
            }
        p.inventoryContainer.detectAndSendChanges();
        return done;
    }

    /** One craft from a player's inventory, as a crafting grid would do it; null when it worked. */
    public static String craftOnce(EntityPlayer p, IRecipe recipe, int size) {
        Container dummy = new Container() { @Override public boolean canInteractWith(EntityPlayer playerIn) { return true; } };
        InventoryCrafting grid = new InventoryCrafting(dummy, size, size);
        NonNullList<Ingredient> ings = com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(recipe);
        int w = recipe instanceof IShapedRecipe ? ((IShapedRecipe) recipe).getRecipeWidth() : size;
        if (w > size) return "the grid is too small";
        List<Integer> taken = new ArrayList<>();
        for (int i = 0; i < ings.size(); i++) {
            Ingredient ing = ings.get(i);
            if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
            int slot = -1;
            for (int s = 0; s < p.inventory.mainInventory.size(); s++) {
                ItemStack st = p.inventory.mainInventory.get(s);
                if (st.isEmpty() || !ing.apply(st)) continue;
                int already = Collections.frequency(taken, s);
                if (st.getCount() > already) { slot = s; break; }
            }
            if (slot < 0) return "missing " + Want.of(ing).name();
            ItemStack one = p.inventory.mainInventory.get(slot).copy();
            one.setCount(1);
            int x = recipe instanceof IShapedRecipe ? i % w : i % size, y = recipe instanceof IShapedRecipe ? i / w : i / size;
            if (y >= size) return "the grid is too small";
            grid.setInventorySlotContents(x + y * size, one);
            taken.add(slot);
        }
        if (!recipe.matches(grid, p.world)) return "the recipe didn't take it";
        ItemStack result = recipe.getCraftingResult(grid);
        if (result.isEmpty()) return "nothing came out";
        ForgeHooks.setCraftingPlayer(p);
        NonNullList<ItemStack> left = recipe.getRemainingItems(grid);
        ForgeHooks.setCraftingPlayer(null);
        for (int s : taken) p.inventory.mainInventory.get(s).shrink(1);
        result.onCrafting(p.world, p, result.getCount());
        FMLCommonHandler.instance().firePlayerCraftingEvent(p, result, grid);
        if (!p.inventory.addItemStackToInventory(result)) p.dropItem(result, false);
        for (ItemStack l : left) if (!l.isEmpty() && !p.inventory.addItemStackToInventory(l)) p.dropItem(l, false);
        return null;
    }
}
