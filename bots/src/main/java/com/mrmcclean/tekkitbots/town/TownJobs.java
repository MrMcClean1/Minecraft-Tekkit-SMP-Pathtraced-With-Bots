package com.mrmcclean.tekkitbots.town;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.act.*;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.plan.Blueprint;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.*;
import java.util.function.Predicate;

/**
 * What a town member does next, by its job. Builder: the market chest, then each plot's building, then a cobblestone
 * path from the street to its door. Farmer: the field south of the centre. Miner: cobblestone and coal for the
 * market. Guard: walks the street at night (fights are the bot's own reflex). Trader: collects other members' surplus
 * for the market, hands food to members who have none, and offers the town's spare goods to players nearby. At night
 * everyone but the guard waits inside the nearest finished building.
 */
public final class TownJobs {
    private TownJobs() {}

    static final Predicate<ItemStack> COBBLE = s -> s.getItem() == Item.getItemFromBlock(Blocks.COBBLESTONE);
    static final Predicate<ItemStack> WHEAT = s -> s.getItem() == Items.WHEAT;
    static final Predicate<ItemStack> BUILDING = s -> COBBLE.test(s) || Body.hasOre(s, "plankWood") || Body.hasOre(s, "logWood");
    /** What members hand in to the market: the bulk goods, never tools or what they need for their own job. */
    static Predicate<ItemStack> surplusOf(Town.Job j) {
        switch (j) {
            case MINER: return s -> COBBLE.test(s) || s.getItem() == Items.COAL || Body.oreNameStarts(s, "ore");
            case FARMER: return s -> WHEAT.test(s) || s.getItem() == Items.WHEAT_SEEDS && s.getCount() > 16;
            default: return s -> false;
        }
    }

    public static Task next(Bot b, long now) {
        Town t = Town.of(b);
        if (t == null) return null;
        World w = b.entity.world;
        t.grow(w);
        // the town is its home (else it would build a shelter of its own at night)
        if (b.home() == null || b.home().distanceSq(t.center) > 16 * 16) b.setHome(t.center);
        Town.Job job = t.jobOf(b);
        boolean night = !w.isDaytime();
        if (night && job != Town.Job.GUARD) {
            Town.Plot p = t.shelter(b.body.feet());
            if (p != null) return new Shelter(p);
        }
        switch (job) {
            case BUILDER: return builder(b, t, w);
            case FARMER:
                if (b.body.count(WHEAT) >= 16) return new Deposit(t, surplusOf(job));
                return new Stint(new Construct.Farm(t.field()), 20 * 90, "farming the town field");
            case MINER:
                if (b.body.count(COBBLE) >= 64 || b.body.count(s -> s.getItem() == Items.COAL) >= 16) return new Deposit(t, surplusOf(job));
                return quarry(b, t, 32, 20 * 120, "quarrying for the town");
            case GUARD:
                if (night) return new Patrol(t);
                return b.body.feet().distanceSq(t.center) > 6 * 6 ? new Basic.GoTo(t.center.add(0, 0, -2), 3, false, 400) : new Basic.Wait(200, "keeping watch over the town");
            case TRADER: return trader(b, t, w);
        }
        return null;
    }

    static Task builder(Bot b, Town t, World w) {
        if (!(w.getBlockState(t.chest()).getBlock() instanceof BlockChest)) {
            if (b.body.count(s -> s.getItem() == Item.getItemFromBlock(Blocks.CHEST)) == 0) return new Obtain(Want.of(new ItemStack(Blocks.CHEST)), 1);
            return new PlaceAt(t.chest(), s -> s.getItem() == Item.getItemFromBlock(Blocks.CHEST), "putting the market chest down");
        }
        Town.Plot p = t.nextToBuild();
        if (p != null) {
            // take building blocks from the market first, then build (BuildPlan gathers whatever is still short)
            if (b.body.count(BUILDING) < 32 && Market.count(w, t, BUILDING) > 0) return new Withdraw(t, BUILDING, 192);
            return new BuildPlot(t, p);
        }
        Town.Plot path = t.nextPath();
        if (path != null) {
            if (b.body.count(COBBLE) < 8) {
                if (Market.count(w, t, COBBLE) > 0) return new Withdraw(t, COBBLE, 64);
                return quarry(b, t, 24, 20 * 120, "quarrying stone for the path");
            }
            return new LayPath(t, path);
        }
        // nothing to build: help the miner keep the market stocked (the job with the most use just now)
        if (b.body.count(COBBLE) >= 64) return new Deposit(t, COBBLE);
        if (Market.count(w, t, COBBLE) < 128) return quarry(b, t, 32, 20 * 90, "quarrying until the town needs another building");
        return new Basic.Wait(400, "waiting for the town to need another building");
    }

    static Task trader(Bot b, Town t, World w) {
        // a member with a load to spare: fetch it for the market
        for (Bot o : BotManager.INSTANCE.all()) {
            if (o == b || o.entity == null || o.dim() != b.dim() || t.jobOf(o) == null) continue;
            Predicate<ItemStack> sp = surplusOf(t.jobOf(o));
            if (o.body.count(sp) >= 32 && o.entity.getDistanceSq(b.entity) < 64 * 64) return new Collect(t, o, sp);
        }
        // a member with no food: bring it bread or wheat from the market
        for (Bot o : BotManager.INSTANCE.all()) {
            if (o == b || o.entity == null || t.jobOf(o) == null || o.body.count(o.body::isFood) > 0) continue;
            if (b.body.count(b.body::isFood) > 0) return new HandOver(t, o, b.body::isFood, 4);
            if (Market.count(w, t, x -> x.getItem() == Items.BREAD) > 0) return new Withdraw(t, x -> x.getItem() == Items.BREAD, 8);
        }
        // the town's spare goods for players nearby (the usual trade talk: "trade 4 iron for a diamond")
        for (EntityPlayer p : w.playerEntities) {
            if (BotManager.INSTANCE.isBot(p) || p.getDistanceSq(b.entity) > 32 * 32) continue;
            Long last = pitched.get(p.getUniqueID());
            if (last != null && w.getTotalWorldTime() - last < 20 * 60 * 10) continue;
            if (b.body.count(s -> COBBLE.test(s) || WHEAT.test(s)) < 16 && Market.count(w, t, s -> COBBLE.test(s) || WHEAT.test(s)) >= 16)
                return new Withdraw(t, s -> COBBLE.test(s) || WHEAT.test(s), 32);
            pitched.put(p.getUniqueID(), w.getTotalWorldTime());
            return new Pitch(p.getUniqueID());
        }
        return b.body.feet().distanceSq(t.center) > 6 * 6 ? new Basic.GoTo(t.center.add(2, 0, 0), 3, false, 400) : new Basic.Wait(200, "minding the market");
    }

    static final Map<UUID, Long> pitched = new HashMap<>();

    /** Stone for the town, from a dry quarry site outside the town strip (never under the town itself). */
    static Task quarry(Bot b, Town t, int n, int ticks, String what) {
        BlockPos q = t.findQuarry(b.entity.world);
        if (b.body.feet().distanceSq(q) > 8 * 8) return new Basic.GoTo(q, 4, true, 20 * 90);
        return new Stint(new Obtain(Want.of(new ItemStack(Blocks.COBBLESTONE)), b.body.count(COBBLE) + n), ticks, what);
    }

    // ------------------------------------------------------------------ the market chest

    static final class Market {
        static IItemHandler of(World w, Town t) {
            TileEntity te = w.getTileEntity(t.chest());
            return te == null ? null : te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.UP);
        }
        static int count(World w, Town t, Predicate<ItemStack> what) {
            IItemHandler h = of(w, t);
            if (h == null) return 0;
            int n = 0;
            for (int i = 0; i < h.getSlots(); i++) { ItemStack s = h.getStackInSlot(i); if (!s.isEmpty() && what.test(s)) n += s.getCount(); }
            return n;
        }
    }

    /** Walk to the market chest and do something with it. */
    abstract static class AtChest extends Task {
        final Town t;
        AtChest(Town t) { this.t = t; }
        abstract Status use(Bot b, IItemHandler h);
        @Override protected Status run(Bot b) {
            BlockPos c = t.chest();
            if (!b.body.canReach(c)) {
                if (age > 20 * 60) return fail("couldn't get to the market chest");
                if (b.nav.moveNear(c, true) == Navigator.Status.FAILED) return fail("can't get to the market chest");
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(c);
            IItemHandler h = Market.of(b.entity.world, t);
            if (h == null) return fail("the market chest is gone");
            return use(b, h);
        }
    }

    public static final class Deposit extends AtChest {
        final Predicate<ItemStack> what;
        Deposit(Town t, Predicate<ItemStack> what) { super(t); this.what = what; }
        @Override public String describe() { return "taking goods to the market"; }
        @Override Status use(Bot b, IItemHandler h) {
            int moved = 0;
            for (int i = 0; i < b.entity.inventory.mainInventory.size(); i++) {
                ItemStack s = b.entity.inventory.mainInventory.get(i);
                if (s.isEmpty() || !what.test(s)) continue;
                ItemStack rest = ItemHandlerHelper.insertItem(h, s.copy(), false);
                moved += s.getCount() - rest.getCount();
                b.entity.inventory.mainInventory.set(i, rest);
            }
            if (moved > 0) { t.deposits++; t.markDirty(); b.stats.merge("market", moved, Integer::sum); }
            return Status.DONE;
        }
    }

    public static final class Withdraw extends AtChest {
        final Predicate<ItemStack> what; final int n;
        Withdraw(Town t, Predicate<ItemStack> what, int n) { super(t); this.what = what; this.n = n; }
        @Override public String describe() { return "fetching from the market"; }
        @Override Status use(Bot b, IItemHandler h) {
            int got = 0;
            for (int i = 0; i < h.getSlots() && got < n; i++) {
                ItemStack s = h.getStackInSlot(i);
                if (s.isEmpty() || !what.test(s)) continue;
                ItemStack out = h.extractItem(i, Math.min(n - got, s.getCount()), false);
                got += out.getCount();
                if (!b.body.add(out)) { ItemHandlerHelper.insertItem(h, out, false); break; }
            }
            return Status.DONE;
        }
    }

    /** The trader walks up to a member and takes its surplus (both say so), then carries it to the market. */
    public static final class Collect extends Task {
        final Town t; final Bot from; final Predicate<ItemStack> what; boolean got;
        Collect(Town t, Bot from, Predicate<ItemStack> what) { this.t = t; this.from = from; this.what = what; }
        @Override public String describe() { return got ? "carrying " + from.name + "'s goods to the market" : "collecting " + from.name + "'s surplus"; }
        @Override protected Status run(Bot b) {
            if (got) return Status.DONE;
            if (from.entity == null || age > 20 * 90) return fail(from.name + " wasn't around");
            if (from.entity.getDistanceSq(b.entity) > 3.5 * 3.5) {
                if (b.nav.moveToEntity(from.entity, 2.5, false) == Navigator.Status.FAILED && age > 200) return fail("couldn't reach " + from.name);
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(from.entity);
            int n = 0;
            for (ItemStack s : from.body.takeStacks(what, 256)) { n += s.getCount(); if (!b.body.add(s)) from.body.add(s); }
            if (n == 0) return Status.DONE;
            got = true;
            t.trades++; t.note(b.entity.world, b.name + " took " + n + " goods from " + from.name + " to the market");
            b.stats.merge("trades", 1, Integer::sum);
            b.say(from.name + ", I'll take " + n + " of those to the market for you.");
            return start(new Deposit(t, what));
        }
    }

    /** Gives a member some of what it needs (food). */
    public static final class HandOver extends Task {
        final Town t; final Bot to; final Predicate<ItemStack> what; final int n; int navFails;
        HandOver(Town t, Bot to, Predicate<ItemStack> what, int n) { this.t = t; this.to = to; this.what = what; this.n = n; }
        @Override public String describe() { return "bringing " + to.name + " some food"; }
        @Override protected Status run(Bot b) {
            if (to.entity == null || age > 20 * 90) return fail(to.name + " wasn't around");
            if (to.entity.getDistanceSq(b.entity) > 3.5 * 3.5) {
                if (b.nav.moveToEntity(to.entity, 2.5, navFails > 0) == Navigator.Status.FAILED && ++navFails > 2) return fail("couldn't reach " + to.name);
                return Status.RUNNING;
            }
            b.nav.stop();
            for (ItemStack s : b.body.takeStacks(what, n)) if (!to.body.add(s)) b.body.add(s);
            t.trades++; t.markDirty();
            b.say("Here, " + to.name + ", something to eat.");
            return Status.DONE;
        }
    }

    /** One plot's building from the shared plans; marked built when the plan is finished. */
    public static final class BuildPlot extends Task {
        final Town t; final Town.Plot p;
        BuildPlot(Town t, Town.Plot p) { this.t = t; this.p = p; }
        @Override public String describe() { Task l = sub == null ? null : sub.leaf(); return "building the town's " + p.kind + (l != null ? ": " + l.describe() : ""); }
        @Override protected Status run(Bot b) {
            if (age == 1) return start(new Construct.BuildPlan(Blueprint.of(p.kind, 0), p.origin, p.facing));
            return Status.DONE;
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.DONE) {
                p.built = true; p.builtDay = Town.day(b.entity.world) - t.foundedDay;
                t.note(b.entity.world, b.name + " finished the " + p.kind + " at " + p.door.getX() + " " + p.door.getZ());
                b.say("The town's new " + p.kind + " is up.");
                return Status.DONE;
            }
            return super.subFinished(b, s, st);
        }
    }

    /** Cobblestone path: the street from the centre to the plot's row, then across to its door. */
    public static final class LayPath extends Task {
        final Town t; final Town.Plot p; final List<BlockPos> cells = new ArrayList<>(); int i, tries, placeTries; BlockPos cur;
        LayPath(Town t, Town.Plot p) {
            this.t = t; this.p = p;
            int x0 = t.center.getX(), z0 = t.center.getZ(), dz = Integer.signum(p.door.getZ() - z0);
            for (int z = z0 - 1; dz != 0 && z != p.door.getZ() + dz; z += dz) cells.add(new BlockPos(x0, 0, z));
            int dx = Integer.signum(p.door.getX() - x0);
            for (int x = x0 + dx; x != p.door.getX(); x += dx) cells.add(new BlockPos(x, 0, p.door.getZ()));
        }
        @Override public String describe() { return "laying a path to the " + p.kind + " (" + i + "/" + cells.size() + ")"; }
        @Override protected Status run(Bot b) {
            World w = b.entity.world;
            if (age > 20 * 300) return fail("the path took too long");
            while (i < cells.size()) {
                // the ground block of this square, read once (after it's dug out the hole is still the spot, not the dirt below)
                if (cur == null) cur = w.getTopSolidOrLiquidBlock(cells.get(i)).down();
                BlockPos top = cur;
                Block bl = w.getBlockState(top).getBlock();
                boolean hole = w.isAirBlock(top);
                if (!hole && (bl == Blocks.COBBLESTONE || bl == Blocks.GRAVEL || !(bl == Blocks.GRASS || bl == Blocks.DIRT || bl == Blocks.SAND) || !Protection.canBotBreak(b, top))) { i++; cur = null; continue; }
                // a square it can't get to after a while (in a wall, under water): leave it
                if (!b.body.canReach(top)) {
                    if (b.nav.moveNear(top, true) == Navigator.Status.FAILED || ++tries > 120) { i++; cur = null; tries = 0; }
                    return Status.RUNNING;
                }
                tries = 0;
                // never on the square it's working on (in the hole, nothing can be put there): step onto any clear neighbour
                BlockPos feet = b.body.feet();
                if (feet.getX() == top.getX() && feet.getZ() == top.getZ()) {
                    BlockPos back = null;
                    for (EnumFacing f : EnumFacing.HORIZONTALS) {
                        BlockPos cand = w.getTopSolidOrLiquidBlock(top.offset(f));
                        if (com.mrmcclean.tekkitbots.nav.Terrain.standable(w, cand) && !com.mrmcclean.tekkitbots.nav.Terrain.liquid(w.getBlockState(cand))) { back = cand; break; }
                    }
                    if (back == null) back = w.getTopSolidOrLiquidBlock(i == 0 ? t.center.add(1, 0, -1) : cells.get(i - 1));
                    if (b.nav.moveTo(back, 0.5, false) == Navigator.Status.FAILED || ++placeTries > 40) { i++; cur = null; placeTries = 0; }
                    return Status.RUNNING;
                }
                b.nav.stop();
                if (b.body.count(COBBLE) == 0) return fail("out of cobblestone for the path");
                // swap the ground block: dig it, then put cobblestone in the hole
                if (age % 4 != 0) return Status.RUNNING;
                if (!hole) return start(new Basic.Mine(top));
                b.body.place(top, COBBLE);
                // on to the next square once it's really there (a few tries, then leave it)
                if (!w.isAirBlock(top) || ++placeTries > 20) { i++; cur = null; placeTries = 0; }
                return Status.RUNNING;
            }
            p.path = true;
            t.note(w, b.name + " laid the path to the " + p.kind);
            return Status.DONE;
        }
    }

    /** Puts one block at a spot (the market chest). */
    public static final class PlaceAt extends Task {
        final BlockPos at; final Predicate<ItemStack> what; final String why; int stepTries;
        PlaceAt(BlockPos at, Predicate<ItemStack> what, String why) { this.at = at; this.what = what; this.why = why; }
        @Override public String describe() { return why; }
        @Override protected Status run(Bot b) {
            World w = b.entity.world;
            if (age > 20 * 60) return fail("couldn't put it down");
            if (b.body.feet().equals(at) || b.body.feet().up().equals(at)) {
                BlockPos step = null;
                for (EnumFacing f : EnumFacing.HORIZONTALS) {
                    BlockPos c = at.offset(f);
                    if (com.mrmcclean.tekkitbots.nav.Terrain.standable(w, c)) { step = c; break; }
                }
                if (step != null && stepTries++ < 60) { b.nav.moveTo(step, 0.4, true); return Status.RUNNING; }
            }
            if (!b.body.canReach(at)) {
                if (b.nav.moveNear(at, true) == Navigator.Status.FAILED && age > 20 * 15) return fail("couldn't reach where to place it");
                return Status.RUNNING;
            }
            b.nav.stop();
            if (!w.getBlockState(at).getBlock().isReplaceable(w, at)) { if (Protection.canBotBreak(b, at)) return start(new Basic.Mine(at)); return fail("something's in the way"); }
            return b.body.place(at, what) ? Status.DONE : Status.RUNNING;
        }
    }

    /** The guard walks up and down the street through the night. */
    public static final class Patrol extends Task {
        final Town t; BlockPos to; int legs;
        Patrol(Town t) { this.t = t; }
        @Override public String describe() { return "guarding the town"; }
        @Override protected Status run(Bot b) {
            if (b.entity.world.isDaytime() || legs > 6) return Status.DONE;
            if (to == null) {
                int rows = Math.max(1, (t.plots.size() + 1) / 2);
                int z = t.center.getZ() + 8 - b.rand.nextInt(rows * 10 + 12);
                to = b.entity.world.getTopSolidOrLiquidBlock(new BlockPos(t.center.getX() + b.rand.nextInt(9) - 4, 0, z));
            }
            Navigator.Status s = b.nav.moveTo(to, 2, false);
            if (s != Navigator.Status.MOVING) { to = null; legs++; }
            return Status.RUNNING;
        }
    }

    /** Waits inside a finished building until morning. */
    public static final class Shelter extends Task {
        final Town.Plot p; int navFails;
        public Shelter(Town.Plot p) { this.p = p; }
        @Override public String describe() { return "indoors for the night"; }
        @Override protected Status run(Bot b) {
            if (b.entity.world.isDaytime() || age > 20 * 60 * 3) return Status.DONE;
            int[] mid = Blueprint.place(new int[]{p.kind.equals("hut") ? 2 : 3, 0, p.kind.equals("hut") ? 2 : 3, 0}, p.origin.getX(), p.origin.getY(), p.origin.getZ(), p.facing);
            BlockPos in = new BlockPos(mid[0], mid[1], mid[2]);
            if (b.body.feet().distanceSq(in) > 2.5) {
                // well underground (a mine, a cave) is out of the night already: stay put rather than look for a way
                // up to the house all night (from deep down there may be none, and it stood still trying)
                BlockPos f = b.body.feet();
                if (f.getY() < b.surfaceY(f.getX(), f.getZ()) - 6 && !b.entity.world.canSeeSky(f.up())) { b.nav.stop(); return Status.RUNNING; }
                // walk toward the doorway first when still far, then step inside so closed doors open cleanly
                BlockPos goal = f.distanceSq(p.door) > 9 && f.distanceSq(in) > f.distanceSq(p.door) ? p.door : in;
                Navigator.Status st = b.nav.moveTo(goal, 1.2, false);
                if (st == Navigator.Status.FAILED && ++navFails >= 3) return fail("couldn't get inside the shelter");
                return Status.RUNNING;
            }
            b.nav.stop();
            return Status.RUNNING;
        }
    }

    /** Runs a task for at most this long (the farm runs forever by itself), so the job is looked at again. */
    public static final class Stint extends Task {
        final Task inner; final int ticks; final String what;
        Stint(Task inner, int ticks, String what) { this.inner = inner; this.ticks = ticks; this.what = what; }
        @Override public String describe() { Task l = inner.leaf(); return what + ": " + l.describe(); }
        @Override protected Status run(Bot b) {
            if (age > ticks) { inner.stop(b); return Status.DONE; }
            Status s = inner.tick(b);
            if (s == Status.FAILED) failure = inner.failure;
            return s;
        }
        @Override public void stop(Bot b) { inner.stop(b); super.stop(b); }
    }
}
