package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.plan.Planner;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Ends up holding count of an item, by whatever steps the planner gives: each step runs as its own task, then the
 * planner is asked again (the world may have given more, or less, than planned).
 */
public final class Obtain extends Task {
    public final Want want; public final int count;
    private final Map<String, Integer> fails = new HashMap<>();
    private Planner.Step step;
    public Obtain(Want want, int count) { this.want = want; this.count = count; }

    @Override public String describe() {
        Task l = sub == null ? null : sub.leaf();
        return "getting " + count + " " + want.name() + (l != null && l != this ? ": " + l.describe() : "");
    }

    @Override protected Status run(Bot b) {
        step = Planner.next(b, want, count);
        if (step == null) return Status.DONE;
        if (fails.getOrDefault(step.describe(), 0) >= 3) return fail("I keep failing to " + step.describe());
        switch (step.kind) {
            case CRAFT: return start(new Make.Craft(step.recipe, step.times));
            case SMELT: return start(new Make.Smelt(step.input, step.times));
            case GATHER: return start(new Gather(step.want, b.body.count(step.want) + step.count, step.blocks)); // step.count more than it has
            case HUNT: return start(new Combat.Hunt(step.entity, step.want, b.body.count(step.want) + step.count));
            case FILL_BUCKET:
                if (!GcTasks.oilBucket().isEmpty() && step.want.example.getItem() == GcTasks.oilBucket().getItem()) return start(new GcTasks.FillOil());
                return start(new Make.FillBucket(step.want.example.getItem() == Items.LAVA_BUCKET));
            case TAP: return start(new Make.Tap(step.want, b.body.count(step.want) + step.count));
            case NEED_TABLE: return start(new Make.PlaceNear(Want.of(new ItemStack(Blocks.CRAFTING_TABLE)), "table"));
            case TRAVEL: return start(new Travel(step.dim, "for " + step.want.name()));
            case RAID: return start(new Dungeons.Raid());
            case MACHINE: return start(new Process(step.machine, step.times));
            case NEED_FURNACE: return start(new Make.PlaceNear(Want.of(new ItemStack(Blocks.FURNACE)), "furnace"));
            default: return fail("I don't know how to get " + want.name() + " (" + step.why + ")");
        }
    }

    @Override protected Status subFinished(Bot b, Task s, Status st) {
        if (step != null) b.experience.result(step.method(), st == Status.DONE, s.age());
        if (st == Status.FAILED) {
            String k = step == null ? s.describe() : step.describe();
            fails.merge(k, 1, Integer::sum);
            b.lastProblem = s.failure;
        }
        return null;
    }
}
