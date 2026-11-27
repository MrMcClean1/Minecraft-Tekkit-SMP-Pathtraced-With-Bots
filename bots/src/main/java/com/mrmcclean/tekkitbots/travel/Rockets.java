package com.mrmcclean.tekkitbots.travel;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.entity.Entity;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Teleporter;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Galacticraft travel for bots: a rocket of the tier the place needs (the Moon 1, Mars 2, the asteroids and Venus 3),
 * a bucket of fuel for each trip, and oxygen gear to breathe there (mask, gear, a full tank, worn in Galacticraft's
 * own gear slots). A launch uses the fuel and takes the bot to the surface by the place's spawn; the rocket comes
 * with it for the trip back. (The launch pad and the flight itself aren't acted out: the parts and the fuel are.)
 */
public final class Rockets {
    private Rockets() {}

    public static int tier(int dim) {
        String n = Dimensions.name(dim);
        if (n.contains("moon")) return 1;
        if (n.contains("mars")) return 2;
        if (n.contains("asteroid") || n.contains("venus")) return 3;
        return 0;
    }

    public static boolean isRocketDim(int dim) { return tier(dim) > 0; }

    static ItemStack item(String id, int meta) {
        Item i = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        return i == null ? ItemStack.EMPTY : new ItemStack(i, 1, meta);
    }

    public static ItemStack rocket(int tier) {
        return tier <= 1 ? item("galacticraftcore:rocket_t1", 0) : tier == 2 ? item("galacticraftplanets:rocket_t2", 0) : item("galacticraftplanets:rocket_t3", 0);
    }

    public static Predicate<ItemStack> isItem(String id) { return s -> s.getItem().getRegistryName() != null && s.getItem().getRegistryName().toString().equals(id); }

    /** A rocket of at least this tier (any of its kinds: with or without storage). */
    public static Predicate<ItemStack> rocketAtLeast(int tier) {
        return s -> { if (s.getItem().getRegistryName() == null) return false; String n = s.getItem().getRegistryName().toString();
            return n.equals("galacticraftplanets:rocket_t3") || tier <= 2 && n.equals("galacticraftplanets:rocket_t2") && s.getMetadata() < 10 || tier <= 1 && n.equals("galacticraftcore:rocket_t1"); };
    }

    static final Predicate<ItemStack> FULL_TANK = s -> { if (s.getItem().getRegistryName() == null) return false; String n = s.getItem().getRegistryName().toString(); return n.startsWith("galacticraftcore:oxygen_tank_") && s.getItemDamage() < s.getMaxDamage() / 2; };

    /** What the bot still needs for a trip to dim (in the order to get them), empty when it can go. */
    public static List<Want> missing(Bot b, int dim) {
        int t = Math.max(tier(dim), tier(b.dim()));
        List<Want> out = new ArrayList<>();
        if (b.body.count(rocketAtLeast(t)) == 0) out.add(Want.of(rocket(t)));
        if (b.body.count(isItem("galacticraftcore:bucket_fuel")) == 0) out.add(Want.of(item("galacticraftcore:bucket_fuel", 0)));
        // a launch pad to set the rocket on (nine pads in a square): one for each way, the last one stays where it was put down
        if (b.body.count(isItem("galacticraftcore:landing_pad")) < 9 && !item("galacticraftcore:landing_pad", 0).isEmpty()) out.add(Want.of(item("galacticraftcore:landing_pad", 0)));
        if (dim != 0) {
            if (b.body.count(isItem("galacticraftcore:oxygen_mask")) == 0 && !wearing(b, 0)) out.add(Want.of(item("galacticraftcore:oxygen_mask", 0)));
            if (b.body.count(isItem("galacticraftcore:oxygen_gear")) == 0 && !wearing(b, 1)) out.add(Want.of(item("galacticraftcore:oxygen_gear", 0)));
            // two full tanks: one worn, one spare (a light tank runs out in a few minutes, too soon for a dungeon)
            int tanks = b.body.count(FULL_TANK) + (wearing(b, 2) ? 1 : 0) + (wearing(b, 3) ? 1 : 0);
            if (tanks < 2) out.add(Want.of(item("galacticraftcore:oxygen_tank_light_full", 0)));
            // the asteroids are cold: thermal padding, all four pieces (worn in Galacticraft's slots 6 to 9)
            if (tier(dim) >= 3) for (int k = 0; k < 4; k++) {
                ItemStack pad = item("galacticraftplanets:thermal_padding", k);
                if (pad.isEmpty()) break;
                final int meta = k;
                if (b.body.count(s -> isItem("galacticraftplanets:thermal_padding").test(s) && s.getMetadata() == meta) == 0 && !wearing(b, 6 + k)) out.add(Want.of(pad));
            }
        }
        return out;
    }

    /** How many of this the trip needs (nine launch pads, else one). */
    public static int amount(Want w) { return w.example.getItem().getRegistryName() != null && w.example.getItem().getRegistryName().toString().equals("galacticraftcore:landing_pad") ? 9 : 1; }

    /** Galacticraft's stats for the bot (GCPlayerStats), or null. */
    public static Object stats(Bot b) {
        try { return Class.forName("micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats").getMethod("get", Entity.class).invoke(null, b.entity); }
        catch (Throwable t) { return null; }
    }

    /** Galacticraft's own gear inventory for a player (0 mask, 1 gear, 2 and 3 tanks, 6 to 9 thermal padding), or null. */
    static IInventory gear(Bot b) {
        try {
            Object stats = Class.forName("micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats").getMethod("get", Entity.class).invoke(null, b.entity);
            return (IInventory) stats.getClass().getMethod("getExtendedInventory").invoke(stats);
        } catch (Throwable t) { return null; }
    }

    static boolean wearing(Bot b, int slot) { IInventory g = gear(b); return g != null && !g.getStackInSlot(slot).isEmpty(); }

    /** Puts on the mask, gear and a tank from its bag (what isn't worn yet). */
    public static void suitUp(Bot b) {
        IInventory g = gear(b);
        if (g == null) return;
        Predicate<ItemStack> thermal = isItem("galacticraftplanets:thermal_padding");
        Object[][] wear = {{0, isItem("galacticraftcore:oxygen_mask")}, {1, isItem("galacticraftcore:oxygen_gear")}, {2, FULL_TANK}, {3, FULL_TANK},
                {6, thermal.and(s -> s.getMetadata() == 0)}, {7, thermal.and(s -> s.getMetadata() == 1)}, {8, thermal.and(s -> s.getMetadata() == 2)}, {9, thermal.and(s -> s.getMetadata() == 3)}};
        for (Object[] w : wear) {
            int slot = (Integer) w[0];
            ItemStack worn = g.getStackInSlot(slot);
            boolean emptyTank = (slot == 2 || slot == 3) && !worn.isEmpty() && worn.isItemStackDamageable()
                    && worn.getItemDamage() >= worn.getMaxDamage();
            if (!worn.isEmpty() && !emptyTank) continue;
            @SuppressWarnings("unchecked") List<ItemStack> got = b.body.takeStacks((Predicate<ItemStack>) w[1], 1);
            if (!got.isEmpty()) {
                g.setInventorySlotContents(slot, got.get(0));
                if (!worn.isEmpty() && !b.body.add(worn)) b.body.drop(worn);
            }
        }
    }

    /** The launch: suited up, a bucket of fuel used, off to dim's surface. Null when it went, else why not. */
    public static String launch(Bot b, int dim) {
        for (Want w : missing(b, dim)) if (amount(w) == 1) return "not ready to launch: no " + w.name(); // (the plain trip needs no launch pad)
        WorldServer to = b.entity.server.getWorld(dim);
        if (to == null) return "no such place";
        if (dim != 0) suitUp(b);
        b.body.take(isItem("galacticraftcore:bucket_fuel"), 1);
        b.body.add(new ItemStack(Items.BUCKET));
        TekkitBots.LOG.info("{} launches to {}", b.name, Dimensions.displayName(dim));
        b.entity.server.getPlayerList().transferPlayerToDimension(b.entity, dim, new Landing(to));
        return null;
    }

    /** Sets the bot down on the surface by the place's spawn (no portal is made). */
    static final class Landing extends Teleporter {
        final WorldServer w;
        Landing(WorldServer w) { super(w); this.w = w; }
        @Override public void placeInPortal(Entity e, float yaw) {
            BlockPos sp = w.getSpawnPoint();
            BlockPos top = w.getTopSolidOrLiquidBlock(sp);
            if (top.getY() < 2) top = new BlockPos(sp.getX(), 80, sp.getZ());
            e.setLocationAndAngles(top.getX() + 0.5, top.getY() + 0.1, top.getZ() + 0.5, yaw, 0);
            e.motionX = e.motionY = e.motionZ = 0;
        }
        @Override public boolean placeInExistingPortal(Entity e, float yaw) { placeInPortal(e, yaw); return true; }
        @Override public boolean makePortal(Entity e) { return true; }
        @Override public void removeStalePortalLocations(long t) {}
    }
}
