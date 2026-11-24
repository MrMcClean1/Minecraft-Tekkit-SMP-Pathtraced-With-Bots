package com.mrmcclean.tekkitbots.travel;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.act.Task;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

/**
 * A Galacticraft rocket trip as a player makes it, with Galacticraft's own pieces: nine launch pads put down in a
 * square, the rocket set on them, its tank filled from buckets of fuel, oxygen gear on, aboard, ignited; Galacticraft
 * flies it up. At the top a player picks the place on a map: a bot can't, so it takes the transfer that pick makes
 * (WorldUtil.transferEntityToDimension) and comes down in Galacticraft's lander, then takes its rocket out of it.
 * Anything that doesn't work out (no flat ground, a pad that won't form) falls back to Rockets.launch and says why.
 */
public final class RocketFlight extends Task {
    final int dim;
    int step, wait;
    String phase = "getting ready";
    BlockPos pad;
    Entity rocket;
    /** For the bot test: what the last flight did (each stage reached) and why it fell back, if it did. */
    public static final java.util.List<String> lastStages = new java.util.ArrayList<>();
    public static String lastFallback;
    /** Where the last flight set down (for the test: a bot with nothing to do may fly home again before it looks). */
    public static int lastArrived = Integer.MIN_VALUE;

    public RocketFlight(int dim) { this.dim = dim; }

    @Override public String describe() { return "flying by rocket to " + Dimensions.displayName(dim) + ": " + phase; }
    @Override public boolean crossesDimensions() { return true; }

    static final String SHIP = "micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase";

    void stage(String s) { phase = s; lastStages.add(s); }

    @Override protected Status run(Bot b) {
        EntityPlayerMP p = b.entity;
        World w = p.world;
        wait++;
        try {
            switch (step) {
                case 0: { // the launch pad: nine pads in a square on flat ground nearby
                    lastStages.clear(); lastFallback = null;
                    pad = flatSpot(b);
                    if (pad == null) return fallback(b, "no flat 3 by 3 ground with open sky here for a launch pad");
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        BlockPos at = pad.add(dx, 0, dz);
                        if (name(w.getBlockState(at).getBlock()).startsWith("galacticraftcore:landing_pad")) continue;
                        if (!use(b, Rockets.isItem("galacticraftcore:landing_pad"), at.down(), EnumFacing.UP)) return fallback(b, "couldn't put a launch pad down");
                    }
                    step = 10; wait = 0; // Galacticraft joins the nine into one pad on its next ticks
                    return Status.RUNNING;
                }
                case 10: {
                    if (!name(w.getBlockState(pad).getBlock()).equals("galacticraftcore:landing_pad_full")) {
                        if (wait < 40) return Status.RUNNING;
                        return fallback(b, "the pads didn't join into a launch pad");
                    }
                    stage("launch pad down at " + pad.getX() + " " + pad.getY() + " " + pad.getZ());
                    step = 1;
                    return Status.RUNNING;
                }
                case 1: { // the rocket on the pad
                    if (!use(b, Rockets.rocketAtLeast(Math.max(Rockets.tier(dim), Rockets.tier(b.dim()))), pad, EnumFacing.UP)) return fallback(b, "the rocket wouldn't go on the pad");
                    rocket = null;
                    for (Entity e : w.getEntitiesWithinAABBExcludingEntity(p, new net.minecraft.util.math.AxisAlignedBB(pad).grow(3, 6, 3)))
                        if (Class.forName(SHIP).isInstance(e)) rocket = e;
                    if (rocket == null) return fallback(b, "no rocket on the pad");
                    stage("rocket on the pad");
                    step = 2;
                    return Status.RUNNING;
                }
                case 2: { // fuel: buckets of fuel into its tank (the buckets come back)
                    net.minecraftforge.fluids.FluidTank tank = (net.minecraftforge.fluids.FluidTank) Class.forName(SHIP).getField("fuelTank").get(rocket);
                    net.minecraftforge.fluids.Fluid fuel = net.minecraftforge.fluids.FluidRegistry.getFluid("fuel");
                    if (tank == null || fuel == null) return fallback(b, "the rocket's fuel tank isn't there");
                    int buckets = 0;
                    while (tank.getFluidAmount() + 1000 <= tank.getCapacity() && b.body.count(Rockets.isItem("galacticraftcore:bucket_fuel")) > 0) {
                        b.body.take(Rockets.isItem("galacticraftcore:bucket_fuel"), 1);
                        b.body.add(new ItemStack(Items.BUCKET));
                        tank.fill(new net.minecraftforge.fluids.FluidStack(fuel, 1000), true);
                        buckets++;
                    }
                    if (tank.getFluidAmount() <= 0) return fallback(b, "no fuel for the rocket");
                    stage("fuelled (" + buckets + " buckets, " + tank.getFluidAmount() + " of " + tank.getCapacity() + " mB)");
                    step = 3;
                    return Status.RUNNING;
                }
                case 3: { // suited up, aboard, ignited
                    if (dim != 0) Rockets.suitUp(b);
                    p.startRiding(rocket, true);
                    if (p.getRidingEntity() != rocket) return fallback(b, "couldn't get aboard");
                    Class.forName(SHIP).getMethod("ignite").invoke(rocket);
                    stage("aboard, ignition");
                    step = 4; wait = 0;
                    return Status.RUNNING;
                }
                case 4: { // the flight up: Galacticraft flies it; at the top it asks the rider where to
                    Object stats = Rockets.stats(b);
                    boolean asked = stats != null && (Boolean) Class.forName("micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats").getMethod("isUsingPlanetSelectionGui").invoke(stats);
                    if (wait % 20 == 0) phase = "in flight, " + (int) p.posY + " high";
                    if (!asked) {
                        if (wait > 20 * 120) return fallback(b, "the rocket never got to the top");
                        return Status.RUNNING;
                    }
                    stage("reached the top at " + (int) p.posY + " high");
                    Class.forName("micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats").getMethod("setUsingPlanetSelectionGui", boolean.class).invoke(stats, false);
                    Class.forName("micdoodle8.mods.galacticraft.core.util.WorldUtil").getMethod("transferEntityToDimension", Entity.class, int.class, WorldServer.class).invoke(null, p, dim, (WorldServer) w);
                    step = 5; wait = 0;
                    return Status.RUNNING;
                }
                case 5: { // down in the lander: out once it's on the ground, the rocket and what's left of the fuel taken back
                    if (b.dim() != dim) return wait > 20 * 30 ? fallback(b, "the transfer didn't happen") : Status.RUNNING;
                    phase = "coming down";
                    Entity lander = p.getRidingEntity();
                    if (lander != null) {
                        // flying it down as a player would (the lander follows its rider's own client, which a bot hasn't got: so moved here):
                        // fast while high up, slow near the ground, and down when it's on it
                        int ground = w.getTopSolidOrLiquidBlock(new BlockPos(lander.posX, 0, lander.posZ)).getY();
                        boolean down = lander.onGround || lander.posY <= ground + 0.6;
                        if (!down) {
                            double step = lander.posY > ground + 24 ? 3.0 : 0.35;
                            lander.setPosition(lander.posX, Math.max(ground + 0.5, lander.posY - step), lander.posZ);
                            lander.motionY = 0;
                            if (wait % 20 == 0) phase = "coming down in the lander, " + (int) lander.posY + " high";
                            if (wait < 20 * 60 * 5) return Status.RUNNING;
                        }
                        p.dismountRidingEntity();
                        if (lander instanceof IInventory) {
                            IInventory inv = (IInventory) lander;
                            for (int i = 0; i < inv.getSizeInventory(); i++) {
                                ItemStack s = inv.getStackInSlot(i);
                                if (s.isEmpty()) continue;
                                if (b.body.add(s.copy())) inv.setInventorySlotContents(i, ItemStack.EMPTY);
                            }
                        }
                        stage("landed in the lander, rocket taken back");
                    } else stage("landed");
                    lastArrived = dim;
                    b.travelling = null;
                    return Status.DONE;
                }
            }
        } catch (Throwable t) {
            TekkitBots.LOG.warn("rocket flight", t);
            return fallback(b, "the flight went wrong (" + t.getClass().getSimpleName() + ")");
        }
        return Status.RUNNING;
    }

    /** What couldn't be acted out: the rocket taken back off the pad if it's there, then the plain trip (Rockets.launch). */
    Status fallback(Bot b, String why) {
        lastFallback = why;
        TekkitBots.LOG.info("{}: rocket flight to {} the plain way: {}", b.name, Dimensions.displayName(dim), why);
        if (rocket != null && !rocket.isDead && b.entity.getRidingEntity() != rocket) {
            try {
                for (ItemStack s : (java.util.List<ItemStack>) rocket.getClass().getMethod("getItemsDropped", net.minecraft.util.NonNullList.class).invoke(rocket, net.minecraft.util.NonNullList.create())) b.body.add(s);
            } catch (Throwable ignored) {}
            if (b.body.count(Rockets.rocketAtLeast(Rockets.tier(dim))) == 0) b.body.add(Rockets.rocket(Math.max(1, Rockets.tier(dim))));
            rocket.setDead();
        }
        if (b.entity.isRiding()) b.entity.dismountRidingEntity();
        String no = Rockets.launch(b, dim);
        if (no != null) return fail(why + "; " + no);
        b.travelling = null;
        return Status.DONE;
    }

    static String name(net.minecraft.block.Block bl) { return String.valueOf(bl.getRegistryName()); }

    /** Holds the item and uses it on the block's face (as a right click). */
    static boolean use(Bot b, java.util.function.Predicate<ItemStack> what, BlockPos on, EnumFacing face) {
        EntityPlayerMP p = b.entity;
        java.util.List<ItemStack> got = b.body.takeStacks(what, 1);
        if (got.isEmpty()) return false;
        ItemStack held = p.getHeldItemMainhand();
        p.setHeldItem(EnumHand.MAIN_HAND, got.get(0));
        net.minecraft.util.EnumActionResult r;
        try {
            // as a right click: the item's own first look (the Tier 2 and 3 rockets go on the pad here), then the usual use
            r = got.get(0).getItem().onItemUseFirst(p, p.world, on, face, 0.5f, 1f, 0.5f, EnumHand.MAIN_HAND);
            if (r == net.minecraft.util.EnumActionResult.PASS) r = got.get(0).onItemUse(p, p.world, on, EnumHand.MAIN_HAND, face, 0.5f, 1f, 0.5f);
        }
        finally {
            ItemStack left = p.getHeldItemMainhand();
            p.setHeldItem(EnumHand.MAIN_HAND, held);
            if (!left.isEmpty()) b.body.add(left);
        }
        return r == net.minecraft.util.EnumActionResult.SUCCESS;
    }

    /** A 3 by 3 of solid ground near the bot with room above (the pad's middle), or null. */
    static BlockPos flatSpot(Bot b) {
        World w = b.entity.world;
        BlockPos at = b.body.feet();
        for (int r = 2; r <= 10; r++)
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                BlockPos c = w.getTopSolidOrLiquidBlock(at.add(dx, 0, dz));
                boolean ok = true;
                for (int x = -1; x <= 1 && ok; x++) for (int z = -1; z <= 1 && ok; z++) {
                    BlockPos q = c.add(x, 0, z);
                    if (!w.getBlockState(q.down()).isFullCube() || w.getBlockState(q.down()).getMaterial().isLiquid()) ok = false;
                    for (int y = 0; y < 8 && ok; y++) if (!w.isAirBlock(q.up(y))) ok = false;
                }
                // nobody standing there (a pad won't go down on a player or a bot)
                if (ok && !w.getEntitiesWithinAABB(net.minecraft.entity.EntityLivingBase.class, new net.minecraft.util.math.AxisAlignedBB(c.add(-2, 0, -2), c.add(3, 3, 3))).isEmpty()) ok = false;
                if (ok) return c;
            }
        return null;
    }
}
