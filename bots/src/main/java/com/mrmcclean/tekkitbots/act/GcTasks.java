package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fluids.BlockFluidBase;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

/** Galacticraft jobs that aren't crafting: a bucket of crude oil from an oil pool. (Rockets: travel.Rockets.) */
public final class GcTasks {
    private GcTasks() {}

    public static ItemStack oilBucket() {
        Item i = ForgeRegistries.ITEMS.getValue(new ResourceLocation("galacticraftcore:bucket_oil"));
        return i == null ? ItemStack.EMPTY : new ItemStack(i);
    }

    static boolean oilSource(IBlockState s) {
        if (s.getBlock().getRegistryName() == null || !s.getBlock().getRegistryName().toString().equals("galacticraftcore:crude_oil_still")) return false;
        try { return !(s.getBlock() instanceof BlockFluidBase) || s.getValue(BlockFluidBase.LEVEL) == 0; } catch (Throwable t) { return true; }
    }

    /** A bucket filled at an oil pool's source block (the source is taken, as a player's bucket takes it). */
    public static final class FillOil extends Task {
        BlockPos src;
        @Override public String describe() { return "filling a bucket with crude oil"; }
        @Override protected Status run(Bot b) {
            ItemStack oil = oilBucket();
            if (oil.isEmpty()) return fail("no Galacticraft here");
            if (age > 1 && b.body.count(Want.of(oil)) > 0) return Status.DONE;
            if (b.body.count(Want.of(Items.BUCKET)) == 0) return fail("no bucket");
            if (src == null || !oilSource(b.entity.world.getBlockState(src))) {
                src = b.scanFor(GcTasks::oilSource, 64, false);
                if (src == null) return age > 20 ? start(new Explore(128)) : Status.RUNNING;
            }
            if (!b.body.canReach(src)) {
                Navigator.Status s = b.nav.moveNear(src, false);
                if (s == Navigator.Status.FAILED) { src = null; return age > 3600 ? fail("couldn't reach any crude oil") : Status.RUNNING; }
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(src);
            if (age % 10 != 0) return Status.RUNNING;
            b.entity.world.setBlockToAir(src);
            b.body.take(x -> x.getItem() == Items.BUCKET, 1);
            b.body.add(oil);
            return Status.DONE;
        }
        @Override protected Status subFinished(Bot b, Task sub, Status s) { return null; }
    }
}
