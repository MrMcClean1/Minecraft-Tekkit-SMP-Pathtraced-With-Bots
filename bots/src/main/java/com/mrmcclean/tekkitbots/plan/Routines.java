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
        b.routineRest = now + 20 * 30;
        int r = b.routineStep++ % 7;
        BlockPos home = b.home(), chest = b.memory.place("chest", b.dim());
        switch (r) {
            case 0: return new Obtain(Want.of(Items.COAL), b.body.count(Want.of(Items.COAL)) + 16);
            case 1: return new Obtain(Want.ore("oreIron"), b.body.count(Want.ore("oreIron")) + 8);
            case 2: return new Obtain(Want.ore("logWood"), b.body.count(Want.ore("logWood")) + 16);
            case 3: {
                // build onto home: a house in a row east of it, one more each round (four at most)
                int built = b.stats.getOrDefault("routineHouses", 0);
                if (home == null || built >= 4) return chest != null ? new Store(chest) : new Explore(96);
                b.stats.put("routineHouses", built + 1);
                BlockPos at = b.entity.world.getTopSolidOrLiquidBlock(home.add(10 + built * 10, 0, 4));
                return new Construct.BuildPlan(Blueprint.of("house", 0), at, 0);
            }
            case 4: { // the pack's machines: ores and the like through the ones it knows (macerator first: two dusts an ore)
                for (Machines.Recipe mr : Machines.all) {
                    int have = b.body.count(mr.input());
                    if (have >= mr.amount) return new com.mrmcclean.tekkitbots.act.Process(mr, Math.min(16, have / mr.amount));
                }
                Task t = packItem(b);
                return t != null ? t : new Explore(128);
            }
            case 5: { Task t = packItem(b); if (t != null) return t; }
            // fall through: nothing new to make
            default:
                if (chest != null && b.body.freeSlots() < 12) return new Store(chest);
                return new Explore(128);
        }
    }
}
