package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Machines;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * Runs a machine as a player would: puts it down (and a generator against it, fed coal), loads the input, waits
 * by it and takes out what it makes.
 */
public final class Process extends Task {
    final Machines.Recipe recipe; final int times;
    BlockPos machine, gen; int loaded = -1, got, idle, lastGot;

    public Process(Machines.Recipe recipe, int times) { this.recipe = recipe; this.times = times; }

    @Override public String describe() { return "running the " + recipe.kind.name + (loaded > 0 ? " (" + got + "/" + loaded * recipe.output.getCount() / recipe.amount + ")" : ""); }

    @Override protected Status run(Bot b) {
        World w = b.entity.world;
        if (age > 20 * 60 * 8) return fail("the " + recipe.kind.name + " is too slow");
        boolean power = recipe.kind.powered && BotConfig.powerMachines && !Machines.generator.isEmpty();
        // the machine
        if (machine == null) {
            machine = valid(b, "machine:" + recipe.kind.name, recipe.kind.item);
            if (machine == null) machine = nearby(b, recipe.kind.item); // one already there: a teammate's, the base's (othersMachines)
            if (machine == null) {
                if (b.body.count(Want.of(recipe.kind.item)) == 0) return fail("I don't have a " + recipe.kind.name);
                return start(new Make.PlaceNear(Want.of(recipe.kind.item), "machine:" + recipe.kind.name));
            }
        }
        if (w.isBlockLoaded(machine) && !matches(w, machine, recipe.kind.item)) { b.memory.unplace("machine:" + recipe.kind.name, b.dim()); machine = null; return Status.RUNNING; }
        if (!b.body.canReach(machine)) {
            Navigator.Status s = b.nav.moveNear(machine, true);
            if (s == Navigator.Status.FAILED) return fail("couldn't get to the " + recipe.kind.name);
            return Status.RUNNING;
        }
        b.nav.stop();
        b.body.lookAt(machine);
        // power: a generator against it
        if (power) {
            if (gen == null) gen = valid(b, "generator:" + recipe.kind.name, Machines.generator);
            if (gen != null && gen.distanceSq(machine) > 1.01) gen = null;
            if (gen == null) {
                if (b.body.count(Want.of(Machines.generator)) == 0) return fail("no generator for the " + recipe.kind.name);
                for (EnumFacing f : EnumFacing.HORIZONTALS) {
                    BlockPos p = machine.offset(f);
                    if (!w.getBlockState(p).getBlock().isReplaceable(w, p) || Terrain.liquid(w.getBlockState(p)) || !Protection.canBotPlace(b, p)) continue;
                    if (b.entity.getEntityBoundingBox().intersects(new net.minecraft.util.math.AxisAlignedBB(p))) continue;
                    if (b.body.place(p, Want.of(Machines.generator))) { gen = p; b.memory.place("generator:" + recipe.kind.name, b.dim(), p); b.owned.add(p.toLong()); break; }
                }
                if (gen == null) return age > 200 ? fail("no room for a generator by the " + recipe.kind.name) : Status.RUNNING;
            }
            if (age % 40 == 0) fuel(b, w.getTileEntity(gen));
        }
        if (age % 5 != 0) return Status.RUNNING;
        TileEntity te = w.getTileEntity(machine);
        if (te == null) return fail("the " + recipe.kind.name + " isn't working");
        // load it
        if (loaded < 0) {
            int n = 0;
            for (ItemStack st : b.body.takeStacks(recipe::takes, recipe.amount * times)) {
                ItemStack rest = insert(te, st);
                n += st.getCount() - rest.getCount();
                if (!rest.isEmpty()) b.body.add(rest);
            }
            if (n == 0) return fail("the " + recipe.kind.name + " wouldn't take it");
            loaded = n / recipe.amount;
            b.memory.learned.put(recipe.kind.name + "|" + Knowledge.key(recipe.inputs.get(0)), net.minecraft.item.Item.getIdFromItem(recipe.output.getItem()));
        }
        // empty it
        for (EnumFacing f : new EnumFacing[]{EnumFacing.DOWN, null}) {
            IItemHandler h = Machines.handler(te, f);
            if (h == null) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack in = h.getStackInSlot(i);
                if (in.isEmpty() || recipe.takes(in) || in.getItem() == Items.COAL) continue;
                ItemStack out = h.extractItem(i, 64, false);
                if (out.isEmpty()) continue;
                got += out.getCount();
                b.body.add(out);
                if (!out.isEmpty()) b.body.drop(out);
            }
        }
        int expect = loaded * recipe.output.getCount();
        if (got >= expect) return Status.DONE;
        if (got != lastGot) { lastGot = got; idle = 0; }
        else if ((idle += 5) > 20 * 60) return got > 0 ? Status.DONE : fail("the " + recipe.kind.name + " isn't running (no power?)");
        if (age % 200 == 0) b.sayMaybe("machine", 0.05f);
        return Status.RUNNING;
    }

    /** The closest machine of this kind within 24 blocks that the bot may use. */
    private BlockPos nearby(Bot b, ItemStack item) {
        World w = b.entity.world; BlockPos best = null; double bd = 24 * 24;
        for (TileEntity te : w.loadedTileEntityList) {
            BlockPos p = te.getPos();
            double d = p.distanceSq(b.body.feet());
            if (d >= bd || !matches(w, p, item) || !Protection.canBotOpen(b, p)) continue;
            best = p; bd = d;
        }
        return best;
    }

    private BlockPos valid(Bot b, String name, ItemStack item) {
        BlockPos p = b.memory.place(name, b.dim());
        if (p == null) return null;
        if (!b.entity.world.isBlockLoaded(p)) return p;
        if (matches(b.entity.world, p, item)) return p;
        b.memory.unplace(name, b.dim());
        return null;
    }

    static boolean matches(World w, BlockPos p, ItemStack item) {
        net.minecraft.block.state.IBlockState s = w.getBlockState(p);
        try {
            ItemStack here = s.getBlock().getPickBlock(s, null, w, p, null);
            if (Knowledge.sameItem(here, item)) return true;
        } catch (Throwable ignored) {}
        return net.minecraft.item.Item.getItemFromBlock(s.getBlock()) == item.getItem();
    }

    private ItemStack insert(TileEntity te, ItemStack st) {
        for (EnumFacing f : new EnumFacing[]{EnumFacing.UP, EnumFacing.NORTH, EnumFacing.EAST, null}) {
            IItemHandler h = Machines.handler(te, f);
            if (h == null) continue;
            st = ItemHandlerHelper.insertItem(h, st, false);
            if (st.isEmpty()) break;
        }
        return st;
    }

    /** Coal into the generator (as much as the job needs, a little at a time). */
    private void fuel(Bot b, TileEntity te) {
        if (te == null) return;
        int coal = b.body.count(x -> x.getItem() == Items.COAL);
        if (coal == 0) return;
        for (EnumFacing f : new EnumFacing[]{EnumFacing.UP, EnumFacing.NORTH, null}) {
            IItemHandler h = Machines.handler(te, f);
            if (h == null) continue;
            int inside = 0;
            for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).getItem() == Items.COAL) inside += h.getStackInSlot(i).getCount();
            if (inside >= 2) return;
            for (ItemStack st : b.body.takeStacks(x -> x.getItem() == Items.COAL, 2)) {
                ItemStack rest = ItemHandlerHelper.insertItem(h, st, false);
                if (!rest.isEmpty()) b.body.add(rest);
                if (rest.getCount() < st.getCount() || rest.isEmpty()) return;
            }
        }
    }

    @Override protected Status subFinished(Bot b, Task s, Status st) {
        if (s instanceof Make.PlaceNear) { machine = null; if (st == Status.FAILED) return fail(s.failure); return null; }
        return super.subFinished(b, s, st);
    }
}
