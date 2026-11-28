package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.BlockFurnace;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.stats.StatList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.crafting.IShapedRecipe;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.List;

/** Crafting, smelting and putting blocks down. */
public final class Make {
    private Make() {}

    /**
     * Crafts with a recipe as a player at a crafting grid would: the ingredients come out of the inventory into a
     * grid, the recipe checks it, the result and leftovers (empty buckets...) go back, and the crafting events fire
     * (so achievements, quests and mods that watch crafting see it).
     */
    public static final class Craft extends Task {
        final IRecipe recipe; final int times; int done;
        public Craft(IRecipe recipe, int times) { this.recipe = recipe; this.times = times; }
        @Override public String describe() { return "crafting " + recipe.getRecipeOutput().getDisplayName() + (times > 1 ? " x" + times : ""); }
        @Override protected Status run(Bot b) {
            boolean station = Knowledge.stationFor.containsKey(recipe);
            boolean big = !recipe.canFit(2, 2);
            if (big && !station) {
                BlockPos table = b.tableAt();
                if (table == null) return fail("no crafting table");
                if (!b.body.canReach(table)) {
                    Navigator.Status s = b.nav.moveNear(table, true);
                    if (s == Navigator.Status.FAILED) return fail("couldn't get to the crafting table");
                    return Status.RUNNING;
                }
                b.nav.stop();
                b.body.lookAt(table);
            }
            if (age % 4 != 0) return Status.RUNNING; // a few ticks a craft
            if (done >= times) return Status.DONE;
            if (recipe instanceof com.mrmcclean.tekkitbots.plan.AssemblyRecipe) {
                // a Galacticraft machine: the parts go in, the result comes out (coal now and then for its power)
                com.mrmcclean.tekkitbots.plan.AssemblyRecipe a = (com.mrmcclean.tekkitbots.plan.AssemblyRecipe) recipe;
                if (b.body.count(x -> x.isItemEqual(a.station)) == 0) return fail("no " + a.machine);
                if (a.power && done % 4 == 0 && b.body.take(x -> x.getItem() == Items.COAL, 1) == 0) return done > 0 ? Status.DONE : fail("no coal to power the " + a.machine);
                String why = assemble(b, a);
                if (why != null) return done > 0 ? Status.DONE : fail(why);
                done++;
                return Status.RUNNING;
            }
            if (station && done % 4 == 0 && b.body.take(x -> x.getItem() == Items.COAL, 1) == 0) return done > 0 ? Status.DONE : fail("no coal for the " + Knowledge.stationFor.get(recipe).getDisplayName());
            String why = craftOnce(b, recipe, big || station ? 3 : 2);
            if (why != null) return done > 0 ? Status.DONE : fail(why);
            done++;
            return Status.RUNNING;
        }
    }

    /** Takes an assembly's parts (a schematic stays) and gives its result; null when done, else what's missing. */
    static String assemble(Bot b, com.mrmcclean.tekkitbots.plan.AssemblyRecipe a) {
        EntityPlayer p = b.entity;
        int[] use = new int[p.inventory.mainInventory.size()];
        ItemStack first = ItemStack.EMPTY;
        for (int i = 0; i < a.parts.size(); i++) {
            Ingredient ing = a.parts.get(i);
            int slot = -1;
            for (int s = 0; s < p.inventory.mainInventory.size(); s++) {
                ItemStack st = p.inventory.mainInventory.get(s);
                if (!st.isEmpty() && ing.apply(st) && st.getCount() > use[s]) { slot = s; break; }
            }
            if (slot < 0) return "missing " + Want.of(ing).name() + " for the " + a.machine;
            if (i == 0) { first = p.inventory.mainInventory.get(slot).copy(); first.setCount(1); }
            if (!a.keep.contains(i)) use[slot]++;
        }
        for (int s = 0; s < use.length; s++) if (use[s] > 0) {
            ItemStack st = p.inventory.mainInventory.get(s);
            boolean bucket = st.getItem() == Items.WATER_BUCKET || st.getItem() == Items.LAVA_BUCKET || st.getItem().getRegistryName() != null && st.getItem().getRegistryName().getPath().startsWith("bucket_");
            st.shrink(use[s]);
            if (bucket) b.body.add(new ItemStack(Items.BUCKET, use[s])); // the oil's bucket comes back... as the fuel's
        }
        ItemStack out = a.finish != null ? a.finish.apply(p, first) : a.output.copy();
        if (out == null || out.isEmpty()) return "the " + a.machine + " gave nothing";
        if (out.getItem().getRegistryName() != null && out.getItem().getRegistryName().getPath().startsWith("bucket_")) b.body.take(x -> x.getItem() == Items.BUCKET, 1);
        b.noteCrafted(out);
        com.mrmcclean.tekkitbots.quest.QuestBook.crafted(p, out);
        if (!b.body.add(out)) b.body.drop(out);
        return null;
    }

    /** A shaped recipe's width read from its own field (recipeWidth / width), for mods whose recipes aren't IShapedRecipe. */
    static int shapedWidth(IRecipe r, int size) {
        for (Class<?> c = r.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (java.lang.reflect.Field f : c.getDeclaredFields())
                if (f.getType() == int.class && (f.getName().equals("recipeWidth") || f.getName().equals("width")))
                    try { f.setAccessible(true); int v = f.getInt(r); if (v > 0 && v <= 3) return v; } catch (Throwable ignored) {}
        return size;
    }
    static boolean hasWidth(IRecipe r) { return shapedWidth(r, -1) != -1; }

    /** One craft from the inventory; null when it worked, else why not. */
    public static String craftOnce(Bot b, IRecipe recipe, int size) {
        EntityPlayer p = b.entity;
        Container dummy = new Container() { @Override public boolean canInteractWith(EntityPlayer playerIn) { return true; } };
        InventoryCrafting grid = new InventoryCrafting(dummy, size, size);
        NonNullList<Ingredient> ings = com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(recipe);
        int w = recipe instanceof IShapedRecipe ? ((IShapedRecipe) recipe).getRecipeWidth() : shapedWidth(recipe, size);
        boolean shaped = recipe instanceof IShapedRecipe || w != size || hasWidth(recipe);
        if (w > size) return "the grid is too small";
        List<int[]> taken = new ArrayList<>(); // {inventory slot}
        List<ItemStack> takenStacks = new ArrayList<>();
        for (int i = 0; i < ings.size(); i++) {
            Ingredient ing = ings.get(i);
            if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
            int slot = -1;
            for (int s = 0; s < p.inventory.mainInventory.size(); s++) {
                ItemStack st = p.inventory.mainInventory.get(s);
                if (st.isEmpty() || !ing.apply(st)) continue;
                int alreadyTaken = 0;
                for (int[] t : taken) if (t[0] == s) alreadyTaken++;
                if (st.getCount() > alreadyTaken) { slot = s; break; }
            }
            if (slot < 0) return "missing " + Want.of(ing).name();
            ItemStack one = p.inventory.mainInventory.get(slot).copy();
            one.setCount(1);
            int x = shaped ? i % w : i % size, y = shaped ? i / w : i / size;
            if (y >= size) return "the grid is too small";
            grid.setInventorySlotContents(x + y * size, one);
            taken.add(new int[]{slot});
            takenStacks.add(one);
        }
        if (!recipe.matches(grid, p.world)) return "the recipe didn't take it";
        ItemStack result = recipe.getCraftingResult(grid);
        if (result.isEmpty()) return "nothing came out";
        ForgeHooks.setCraftingPlayer(p);
        NonNullList<ItemStack> left = recipe.getRemainingItems(grid);
        ForgeHooks.setCraftingPlayer(null);
        for (int[] t : taken) p.inventory.mainInventory.get(t[0]).shrink(1);
        result.onCrafting(p.world, p, result.getCount());
        FMLCommonHandler.instance().firePlayerCraftingEvent(p, result, grid);
        p.addStat(StatList.getCraftStats(result.getItem()));
        b.body.add(result);
        if (!result.isEmpty()) b.body.drop(result);
        for (ItemStack l : left) if (!l.isEmpty()) { b.body.add(l); if (!l.isEmpty()) b.body.drop(l); }
        b.noteCrafted(recipe.getRecipeOutput());
        return null;
    }

    /**
     * Smelts in a furnace (its own, or one it puts down): input in the top, fuel in the side, results out of the
     * bottom, as a hopper would. Waits by the furnace meanwhile.
     */
    public static final class Smelt extends Task {
        final ItemStack input; final int count; BlockPos furnace; int put = -1, waited;
        public Smelt(ItemStack input, int count) { this.input = input.copy(); this.count = Math.min(64, count); }
        @Override public String describe() { return "smelting " + input.getDisplayName() + (count > 1 ? " x" + count : ""); }
        @Override protected Status run(Bot b) {
            if (furnace == null) {
                furnace = b.furnaceAt();
                if (furnace == null) {
                    if (b.body.count(Want.of(new ItemStack(Blocks.FURNACE))) == 0) return fail("no furnace");
                    return start(new PlaceNear(Want.of(new ItemStack(Blocks.FURNACE)), "furnace"));
                }
            }
            if (!(b.entity.world.getTileEntity(furnace) instanceof TileEntityFurnace)) { b.memory.unplace("furnace", b.dim()); furnace = null; return age > 600 ? fail("lost the furnace") : Status.RUNNING; }
            if (!b.body.canReach(furnace)) {
                Navigator.Status s = b.nav.moveNear(furnace, true);
                if (s == Navigator.Status.FAILED) return fail("couldn't get to the furnace");
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(furnace);
            TileEntity te = b.entity.world.getTileEntity(furnace);
            IItemHandler top = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.UP);
            IItemHandler side = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.NORTH);
            IItemHandler bottom = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.DOWN);
            if (top == null || side == null || bottom == null) return fail("that furnace has no slots");
            if (put < 0) {
                // input, and enough fuel for it
                Want in = Want.of(input);
                int n = 0;
                for (ItemStack st : b.body.takeStacks(in, count)) {
                    ItemStack rest = ItemHandlerHelper.insertItem(top, st, false);
                    n += st.getCount() - rest.getCount();
                    if (!rest.isEmpty()) b.body.add(rest);
                }
                if (n == 0) return fail("no " + input.getDisplayName() + " to smelt");
                put = n;
                fuel(b, side, n * 200);
            }
            // results as they come
            for (int i = 0; i < bottom.getSlots(); i++) {
                ItemStack out = bottom.extractItem(i, 64, false);
                if (!out.isEmpty()) { FMLCommonHandler.instance().firePlayerSmeltedEvent(b.entity, out); b.body.add(out); if (!out.isEmpty()) b.body.drop(out); }
            }
            TileEntityFurnace f = (TileEntityFurnace) te;
            boolean inputLeft = !f.getStackInSlot(0).isEmpty();
            if (!inputLeft && !f.isBurning() || !inputLeft && f.getStackInSlot(2).isEmpty() && waited > 20) {
                // take back leftover fuel only if nothing is left to smelt
                return Status.DONE;
            }
            if (inputLeft && !f.isBurning() && f.getStackInSlot(1).isEmpty()) {
                if (!fuel(b, side, 200 * f.getStackInSlot(0).getCount())) return fail("out of fuel");
            }
            if (++waited > put * 220 + 600) return fail("the furnace is too slow");
            if (waited % 40 == 0) b.sayMaybe("smelting", 0.02f);
            return Status.RUNNING;
        }

        /** Fuel for this many ticks of burning, cheapest fuel first (not what's being smelted). */
        private boolean fuel(Bot b, IItemHandler side, int ticks) {
            int need = ticks;
            boolean any = false;
            for (int pass = 0; pass < 2 && need > 0; pass++) {
                for (int s = 0; s < b.entity.inventory.mainInventory.size() && need > 0; s++) {
                    ItemStack st = b.entity.inventory.mainInventory.get(s);
                    if (st.isEmpty() || Knowledge.sameItem(st, input)) continue;
                    int bt = Knowledge.burnTime(st);
                    if (bt <= 0) continue;
                    // logs and planks only on the second pass (they're worth more as wood)
                    boolean wood = Body.hasOre(st, "logWood") || Body.hasOre(st, "plankWood");
                    if (pass == 0 && wood) continue;
                    if (st.getItem() == Items.LAVA_BUCKET) continue;
                    int k = Math.min(st.getCount(), (need + bt - 1) / bt);
                    ItemStack go = st.splitStack(k);
                    ItemStack rest = ItemHandlerHelper.insertItem(side, go, false);
                    int used = go.getCount() - rest.getCount();
                    if (!rest.isEmpty()) b.body.add(rest);
                    need -= used * bt;
                    if (used > 0) any = true;
                }
            }
            return any;
        }
    }

    /**
     * Puts a block down next to where the bot stands (a furnace, a crafting table, a chest) and remembers it by name.
     */
    public static final class PlaceNear extends Task {
        final Want what; final String name;
        public PlaceNear(Want what, String name) { this.what = what; this.name = name; }
        @Override public String describe() { return "putting down a " + what.name(); }
        @Override protected Status run(Bot b) {
            if (b.body.count(what) == 0) return fail("no " + what.name());
            BlockPos feet = b.body.feet();
            List<BlockPos> spots = new ArrayList<>();
            for (int r = 1; r <= 3; r++)
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos s = feet.add(dx, dy, dz);
                        if (b.entity.world.getBlockState(s).getBlock().isReplaceable(b.entity.world, s) && !Terrain.liquid(b.entity.world.getBlockState(s))
                                && Terrain.floor(b.entity.world, s.down()) && Terrain.passable(b.entity.world, s.up()) && Protection.canBotPlace(b, s)
                                && b.body.canReach(s) && !b.entity.getEntityBoundingBox().intersects(new net.minecraft.util.math.AxisAlignedBB(s)))
                            spots.add(s);
                    }
                }
            for (BlockPos s : spots) {
                if (b.body.place(s, what)) {
                    b.memory.place(name, b.dim(), s);
                    b.owned.add(s.toLong());
                    return Status.DONE;
                }
            }
            if (age > 200) return fail("no room to put it down");
            // move a little and try again
            if (age % 40 == 1) return start(new Basic.GoTo(feet.add(b.rand.nextInt(7) - 3, 0, b.rand.nextInt(7) - 3), 1.5, false, 200));
            return Status.RUNNING;
        }
        @Override protected Status subFinished(Bot b, Task sub, Status s) { return null; } // a failed shuffle doesn't matter
    }

    /** Fills an empty bucket at the nearest water (or lava) source. */
    public static final class FillBucket extends Task {
        final boolean lava; BlockPos src;
        public FillBucket(boolean lava) { this.lava = lava; }
        @Override public String describe() { return "filling a bucket with " + (lava ? "lava" : "water"); }
        @Override protected Status run(Bot b) {
            if (b.body.count(Want.of(lava ? Items.LAVA_BUCKET : Items.WATER_BUCKET)) > 0 && age > 1) return Status.DONE;
            if (b.body.count(Want.of(Items.BUCKET)) == 0) return fail("no bucket");
            if (src == null || !isSource(b, src)) {
                src = b.scanFor(s -> s.getMaterial() == (lava ? Material.LAVA : Material.WATER) && s.getBlock() instanceof net.minecraft.block.BlockLiquid
                        && s.getValue(net.minecraft.block.BlockLiquid.LEVEL) == 0, 48, false);
                if (src == null) return age > 20 ? start(new Explore(96)) : Status.RUNNING;
            }
            if (!b.body.canReach(src)) {
                Navigator.Status s = b.nav.moveNear(src, false);
                if (s == Navigator.Status.FAILED) { src = null; return age > 2400 ? fail("couldn't reach any") : Status.RUNNING; }
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.hold(Want.of(Items.BUCKET));
            b.body.lookAt(src.getX() + 0.5, src.getY() + 0.9, src.getZ() + 0.5);
            b.body.useHeld();
            if (age > 4000) return fail("the bucket stayed empty");
            return Status.RUNNING;
        }
        boolean isSource(Bot b, BlockPos p) {
            net.minecraft.block.state.IBlockState s = b.entity.world.getBlockState(p);
            return s.getBlock() instanceof net.minecraft.block.BlockLiquid && s.getMaterial() == (lava ? Material.LAVA : Material.WATER) && s.getValue(net.minecraft.block.BlockLiquid.LEVEL) == 0;
        }
        @Override protected Status subFinished(Bot b, Task sub, Status s) { return null; }
    }

    /** Resin from rubber trees: finds a log with a resin spot and uses a treetap on that face (IndustrialCraft). */
    public static final class Tap extends Task {
        final Want want; final int target; BlockPos log; int taps, logTaps;
        final java.util.Set<BlockPos> bad = new java.util.HashSet<>();
        public Tap(Want want, int target) { this.want = want; this.target = target; }
        @Override public String describe() { return "tapping rubber trees for " + want.name(); }
        @Override protected Status run(Bot b) {
            if (b.body.count(want) >= target) return Status.DONE;
            if (b.body.count(Want.of(Knowledge.treetap)) == 0) return fail("no treetap");
            if (log == null || Knowledge.tapFace(b.entity.world.getBlockState(log)) == null) {
                if (log != null && logTaps > 0) { BlockPos at = log; log = null; logTaps = 0; return start(new Basic.CollectDrops(at, 4, 60)); } // the resin popped out
                log = b.scanFor((pos, s) -> !bad.contains(pos) && Knowledge.tapFace(s) != null, 48, false);
                logTaps = 0;
                if (log == null) return age > 20 ? start(new Explore(96)) : Status.RUNNING;
            }
            if (!b.body.canReach(log)) {
                Navigator.Status s = b.nav.moveNear(log, true);
                if (s == Navigator.Status.FAILED) {
                    bad.add(log); log = null; logTaps = 0;
                    return age > 3600 ? fail("couldn't reach a rubber tree") : Status.RUNNING;
                }
                return Status.RUNNING;
            }
            b.nav.stop();
            if (age % 10 != 0) return Status.RUNNING;
            b.body.hold(Want.of(Knowledge.treetap));
            b.body.use(log, Knowledge.tapFace(b.entity.world.getBlockState(log)));
            if (++logTaps > 12) { bad.add(log); log = null; logTaps = 0; }
            if (++taps > 400 || age > 12000) return fail("the rubber trees gave no resin");
            return Status.RUNNING;
        }
        @Override protected Status subFinished(Bot b, Task sub, Status s) { return null; }
    }
}
