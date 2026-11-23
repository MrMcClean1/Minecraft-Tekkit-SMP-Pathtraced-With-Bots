package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.travel.Dimensions;
import com.mrmcclean.tekkitbots.travel.Rockets;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.*;

/**
 * Galacticraft's dungeons, as a player does them: the schematics that no recipe makes (the Tier 2 rocket and the
 * buggy on the Moon; the Tier 3 rocket, the cargo rocket and the astro miner on Mars) are in the treasure chest at the
 * end of a dungeon. A raid finds the dungeon (its boss spawner or treasure chest in the loaded ground around), digs to
 * it, fights the boss that comes out, picks up the key it drops, unlocks the chest with it and takes everything in it.
 */
public final class Dungeons {
    private Dungeons() {}

    /** "item:meta" of a schematic -> the rocket tier of the place whose dungeon has it (1 the Moon, 2 Mars). */
    public static final Map<String, Integer> LOOT = new LinkedHashMap<>();
    static {
        LOOT.put("galacticraftcore:schematic:0", 1);   // the Moon buggy
        LOOT.put("galacticraftcore:schematic:1", 1);   // the Tier 2 rocket
        LOOT.put("galacticraftplanets:schematic:0", 2); // the Tier 3 rocket
        LOOT.put("galacticraftplanets:schematic:1", 2); // the cargo rocket
        LOOT.put("galacticraftplanets:schematic:2", 2); // the astro miner
    }

    /** What a raid is worth to the planner: a trip, a fight and a long look round (dearer than anything made at home). */
    public static final double COST = 5000;

    /** The place whose dungeon has this item, or MIN_VALUE if none. */
    public static int placeFor(ItemStack s) {
        if (s.isEmpty() || s.getItem().getRegistryName() == null) return Integer.MIN_VALUE;
        Integer tier = LOOT.get(s.getItem().getRegistryName() + ":" + s.getMetadata());
        if (tier == null) return Integer.MIN_VALUE;
        for (int id : net.minecraftforge.common.DimensionManager.getStaticDimensionIDs()) if (Rockets.tier(id) == tier) return id;
        return Integer.MIN_VALUE;
    }

    /** The schematics as items (those in this pack). */
    public static List<ItemStack> lootItems() {
        List<ItemStack> out = new ArrayList<>();
        for (String k : LOOT.keySet()) {
            String[] p = k.split(":");
            Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation(p[0], p[1]));
            if (it != null) out.add(new ItemStack(it, 1, Integer.parseInt(p[2])));
        }
        return out;
    }

    static boolean isDungeonBlock(IBlockState s) {
        ResourceLocation n = s.getBlock().getRegistryName();
        if (n == null) return false;
        String id = n.toString();
        return id.equals("galacticraftcore:treasure_chest") || id.equals("galacticraftcore:boss_spawner") || id.startsWith("galacticraftplanets:treasure") || id.startsWith("galacticraftplanets:boss_spawner");
    }

    static boolean isChest(IBlockState s) {
        ResourceLocation n = s.getBlock().getRegistryName();
        return n != null && (n.toString().equals("galacticraftcore:treasure_chest") || n.toString().startsWith("galacticraftplanets:treasure"));
    }

    /** For the bot test: what the last raid did, stage by stage. */
    public static final List<String> lastStages = new ArrayList<>();

    /** The raid: find the dungeon here, the boss, the key, the chest. */
    public static final class Raid extends Task {
        int step, looks, waited;
        BlockPos chest, near, spawner;
        String phase = "looking for the dungeon";

        @Override public String describe() { return "raiding a dungeon: " + phase; }

        void stage(String s) { phase = s; lastStages.add(s); }

        @Override protected Status run(Bot b) {
            switch (step) {
                case 0: { // where is it? the boss spawner or the chest in the loaded ground around; else look further afield
                    if (looks == 0) lastStages.clear();
                    chest = b.scanFor(Dungeons::isChest, 96, false);
                    spawner = b.scanFor(s -> isDungeonBlock(s) && !isChest(s), 96, false);
                    near = spawner != null ? spawner : chest;
                    if (near == null) {
                        if (++looks > 12) return fail("no dungeon anywhere around here on " + Dimensions.displayName(b.dim()));
                        phase = "looking for the dungeon (" + looks + ")";
                        return start(new Explore(160));
                    }
                    stage("found the dungeon at " + near.getX() + " " + near.getY() + " " + near.getZ());
                    step = 1;
                    return Status.RUNNING;
                }
                case 1: { // down to it (digging where it has to)
                    if (b.entity.getDistanceSq(near) > 5 * 5) {
                        if (b.nav.moveNear(near, true) == com.mrmcclean.tekkitbots.nav.Navigator.Status.FAILED && age > 20 * 60 * 4) return fail("couldn't get into the dungeon");
                        phase = "going into the dungeon";
                        return Status.RUNNING;
                    }
                    stage("in the dungeon");
                    step = 2;
                    return Status.RUNNING;
                }
                case 2: { // the boss: it comes out when a player is in its room; fight it until it's down (gear and helpers as for any boss)
                    EntityLivingBase boss = Boss.near(b, 40);
                    if (boss == null && spawner != null && !bossDefeated(b, spawner) && waited++ < 20 * 90) {
                        if (b.entity.getDistanceSq(spawner) > 3 * 3) b.nav.moveNear(spawner, true); // the middle of the room
                        phase = "waiting in the boss's room";
                        return Status.RUNNING;
                    }
                    if (boss != null) {
                        if (!Boss.mayFight(b) && !Boss.solo()) { phase = "the boss is too strong alone: getting ready"; Task g = Boss.gearUp(b); return g != null ? start(g) : Status.RUNNING; }
                        stage("fighting the " + boss.getName());
                        return start(new Boss.Fight(boss));
                    }
                    if (chest == null) chest = b.scanFor(Dungeons::isChest, 48, false);
                    if (chest == null) return fail("no treasure chest in this dungeon");
                    step = 3;
                    return Status.RUNNING;
                }
                case 3: { // the key the boss dropped (or one it has already)
                    TileEntity te = b.entity.world.getTileEntity(chest);
                    int tier = tierOf(te);
                    if (Boss.near(b, 40) != null) { step = 2; return Status.RUNNING; } // the boss is out after all: that first
                    if (key(b, tier) == null) {
                        EntityItem k = null;
                        for (EntityItem e : b.entity.world.getEntitiesWithinAABB(EntityItem.class, b.entity.getEntityBoundingBox().grow(40)))
                            if (isKey(e.getItem(), tier)) k = e;
                        if (k == null) {
                            if (age > 20 * 60 * 8) return fail("no key for the treasure chest");
                            phase = "looking for the boss's key";
                            return Status.RUNNING;
                        }
                        if (b.entity.getDistanceSq(k) > 2.5 * 2.5) { b.nav.moveToEntity(k, 1.5, true); phase = "getting the key"; return Status.RUNNING; }
                        b.body.add(k.getItem().copy());
                        k.setDead();
                    }
                    stage("has the key");
                    step = 4;
                    return Status.RUNNING;
                }
                case 4: { // unlock the chest with the key and take everything in it
                    if (b.entity.getDistanceSq(chest) > 3.5 * 3.5) { b.nav.moveNear(chest, true); phase = "going to the treasure chest"; return Status.RUNNING; }
                    TileEntity te = b.entity.world.getTileEntity(chest);
                    if (!(te instanceof IInventory)) return fail("the treasure chest is gone");
                    try {
                        Class<?> keyable = Class.forName("micdoodle8.mods.galacticraft.api.item.IKeyable");
                        if (keyable.isInstance(te) && te.getClass().getField("locked").getBoolean(te)) {
                            ItemStack k = key(b, tierOf(te));
                            if (k == null) return fail("lost the key");
                            keyable.getMethod("onValidKeyActivated", net.minecraft.entity.player.EntityPlayer.class, ItemStack.class, EnumFacing.class).invoke(te, b.entity, k, EnumFacing.UP);
                            b.body.take(x -> x == k || ItemStack.areItemStacksEqual(x, k), 1);
                        }
                        try { te.getClass().getMethod("fillWithLoot", net.minecraft.entity.player.EntityPlayer.class).invoke(te, b.entity); } catch (NoSuchMethodException ignored) {}
                    } catch (Throwable t) { TekkitBots.LOG.warn("unlocking a treasure chest", t); }
                    IInventory inv = (IInventory) te;
                    List<String> took = new ArrayList<>();
                    for (int i = 0; i < inv.getSizeInventory(); i++) {
                        ItemStack s = inv.getStackInSlot(i);
                        if (s.isEmpty()) continue;
                        if (b.body.add(s.copy())) { took.add(s.getCount() + " " + s.getDisplayName()); inv.setInventorySlotContents(i, ItemStack.EMPTY); }
                    }
                    stage("opened the chest: " + (took.isEmpty() ? "nothing in it" : String.join(", ", took)));
                    TekkitBots.LOG.info("{} raided the dungeon on {}: {}", b.name, Dimensions.displayName(b.dim()), took);
                    return Status.DONE;
                }
            }
            return Status.RUNNING;
        }

        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (s instanceof Explore) return null;          // looked about: look again
            if (s instanceof Boss.Fight) return null;      // the boss down (or away): carry on
            return super.subFinished(b, s, st);
        }
    }

    /** The boss of this spawner is beaten already (Galacticraft's own flag). */
    static boolean bossDefeated(Bot b, BlockPos at) {
        TileEntity te = b.entity.world.getTileEntity(at);
        try { return te != null && te.getClass().getField("isBossDefeated").getBoolean(te); } catch (Throwable t) { return false; }
    }

    static int tierOf(TileEntity te) {
        try { return (Integer) Class.forName("micdoodle8.mods.galacticraft.api.item.IKeyable").getMethod("getTierOfKeyRequired").invoke(te); }
        catch (Throwable t) { return 1; }
    }

    static boolean isKey(ItemStack s, int tier) {
        try {
            Class<?> k = Class.forName("micdoodle8.mods.galacticraft.api.item.IKeyItem");
            return !s.isEmpty() && k.isInstance(s.getItem()) && (Integer) k.getMethod("getTier", ItemStack.class).invoke(s.getItem(), s) == tier;
        } catch (Throwable t) { return false; }
    }

    static ItemStack key(Bot b, int tier) {
        for (ItemStack s : b.entity.inventory.mainInventory) if (isKey(s, tier)) return s;
        return null;
    }

}
