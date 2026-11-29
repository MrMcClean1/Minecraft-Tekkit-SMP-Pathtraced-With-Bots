package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.act.*;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * Infinite progression (with the progression guide, on by default): a bot with nothing else to do (no orders, no
 * quest it can work on, no job of its own) keeps going with routines in turn: stocks up on coal, iron and logs and
 * puts them in its chest, adds a house beside its home (a few at most), runs its ores through the machines it has,
 * works through the pack (one new mod item at a time, cheapest first, remembered), and explores. So it carries on
 * after the quest book is done, through every mod the planner knows a way into.
 */
public final class Routines {
    private Routines() {}

    /** Mod items the planner knows a way to, cheapest first (worked out once per game). */
    static List<ItemStack> packItems;

    public static List<ItemStack> packItems() {
        if (packItems != null) return packItems;
        List<ItemStack> l = new ArrayList<>();
        for (net.minecraft.item.Item it : net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS) {
            if (it.getRegistryName() == null || it.getRegistryName().getNamespace().equals("minecraft")) continue;
            ItemStack st = new ItemStack(it);
            double c = Knowledge.cost(st);
            if (c < 2000) l.add(st); // reachable, and not a whole expedition away
        }
        l.sort(Comparator.comparingDouble(Knowledge::cost));
        return packItems = l;
    }

    /** Works through the pack: the cheapest mod item it hasn't made yet, made and kept (stored with the rest). */
    public static Task packItem(Bot b) {
        for (ItemStack st : packItems()) {
            String key = "made:" + st.getItem().getRegistryName() + ":" + st.getMetadata();
            if (b.stats.containsKey(key) || b.body.count(Want.of(st)) > 0) continue;
            b.stats.put(key, 1);
            return new Obtain(Want.of(st), 1);
        }
        return null;
    }

    /** The next routine for this bot, or null (guide off, or resting between rounds). */
    public static Task next(Bot b) {
        if (!BotConfig.progressionGuide || b.entity == null) return null;
        long now = b.entity.world.getTotalWorldTime();
        if (now < b.routineRest) return null;
        b.routineRest = now + 20 * 25;
        BlockPos home = b.home(), chest = b.memory.place("chest", b.dim());
        // Independent player foundation: establish a furnished base (shelter, chest, table, furnace, machines) first
        if (home == null && b.dim() == 0) {
            return new Home.Base();
        }
        // If carrying any newly crafted machine that isn't placed at home yet, go place it at base
        if (home != null && b.dim() == 0 && BotConfig.useMachines) {
            for (Machines.Kind k : Machines.kinds) {
                String key = "machine:" + k.name;
                BlockPos had = b.memory.place(key, b.dim());
                if ((had == null || had.distanceSq(home) >= 16 * 16) && b.body.count(Want.of(k.item)) > 0) {
                    return new Home.Base();
                }
            }
        }
        int r = b.routineStep++ % 10;
        switch (r) {
            case 0: return new Obtain(Want.of(Items.COAL), b.body.count(Want.of(Items.COAL)) + 16);
            case 1: return new Obtain(Want.ore("oreIron"), b.body.count(Want.ore("oreIron")) + 8);
            case 2: return new Obtain(Want.ore("logWood"), b.body.count(Want.ore("logWood")) + 16);
            case 3: {
                // personal wheat farm beside home
                if (home != null && b.dim() == 0) {
                    BlockPos farm = b.memory.place("farm", b.dim());
                    if (farm == null) {
                        farm = b.entity.world.getTopSolidOrLiquidBlock(home.add(0, 0, 10));
                        b.memory.place("farm", b.dim(), farm);
                    }
                    return new Construct.Farm(farm);
                }
                return new Obtain(Want.of(Items.BREAD), b.body.count(Want.of(Items.BREAD)) + 4);
            }
            case 4: {
                // expand base around home with varied structures (up to 8, ending with a castle)
                int built = b.stats.getOrDefault("routineHouses", 0);
                if (home == null || b.dim() != 0 || built >= 8) return chest != null ? new Store(chest) : new Explore(96);
                String[] kinds = {"house", "barn", "greenhouse", "watchtower", "tower", "wall", "bridge", "castle"};
                String kind = kinds[Math.min(built, kinds.length - 1)];
                int[][] ring = {{12, 0}, {-14, 0}, {0, -14}, {14, 14}, {-14, -14}, {14, -14}, {-14, 14}, {22, 0}};
                int[] off = ring[built % ring.length];
                b.stats.put("routineHouses", built + 1);
                BlockPos at = b.entity.world.getTopSolidOrLiquidBlock(home.add(off[0], 0, off[1]));
                return new Construct.BuildPlan(Blueprint.of(kind, kind.equals("wall") ? 11 : kind.equals("bridge") ? 7 : 0), at, built & 3);
            }
            case 5: { // the pack's machines: ores and the like through the ones it knows (macerator first: two dusts an ore)
                for (Machines.Recipe mr : Machines.all) {
                    int have = b.body.count(mr.input());
                    if (have >= mr.amount) return new com.mrmcclean.tekkitbots.act.Process(mr, Math.min(16, have / mr.amount));
                }
                Task t = packItem(b);
                return t != null ? t : new Explore(128);
            }
            case 6: {
                // work through modded items & machines for the base
                Task t = packItem(b);
                if (t != null) return t;
            }
            case 7:
                if (chest != null && b.body.freeSlots() < 16) return new Store(chest);
                // fall through
            case 8: {
                // independent neighbourly visit & trade when peaceful
                if ("off".equals(BotConfig.pvpMode)) {
                    Task visit = socialTradeTask(b);
                    if (visit != null) return visit;
                }
                return new Explore(128);
            }
            default:
                return new Explore(128);
        }
    }

    /** Picks a nearby independent bot to visit and swap surplus supplies with. */
    public static Task socialTradeTask(Bot b) {
        if (!"off".equals(BotConfig.pvpMode) || b.entity == null) return null;
        Bot peer = null;
        double bestD = 48 * 48;
        for (Bot o : com.mrmcclean.tekkitbots.BotManager.INSTANCE.all()) {
            if (o == b || o.entity == null || o.dim() != b.dim()) continue;
            double d = o.entity.getDistanceSq(b.entity);
            if (d < bestD && d > 9) { bestD = d; peer = o; }
        }
        if (peer == null) return null;
        final Bot target = peer;
        return new Task() {
            boolean done;
            @Override public String describe() { return "visiting " + target.name + " to trade"; }
            @Override protected Status run(Bot self) {
                if (done || target.entity == null || target.dim() != self.dim() || age > 20 * 25) return Status.DONE;
                if (self.entity.getDistanceSq(target.entity) > 16) {
                    return start(new Basic.GoTo(target.body.feet(), 2.5, false, 20 * 20));
                }
                // swap a spare stack if we have extra cobble/coal/logs
                net.minecraft.item.Item[] offer = {net.minecraft.item.Item.getItemFromBlock(Blocks.COBBLESTONE), Items.COAL, Items.BREAD, Items.IRON_INGOT};
                for (net.minecraft.item.Item it : offer) {
                    int have = self.body.count(Want.of(it));
                    int peerHas = target.body.count(Want.of(it));
                    if (have >= 16 && peerHas < 8) {
                        int give = Math.min(8, have / 2);
                        ItemStack stack = new ItemStack(it, give);
                        if (self.body.take(Want.of(it), give) > 0 && target.entity.inventory.addItemStackToInventory(stack)) {
                            self.say("Dropped off " + give + " " + stack.getDisplayName() + " for " + target.name + ".");
                            self.talk.diary("traded " + give + " " + stack.getDisplayName() + " with " + target.name);
                            break;
                        }
                    }
                }
                done = true;
                return Status.DONE;
            }
        };
    }
}
