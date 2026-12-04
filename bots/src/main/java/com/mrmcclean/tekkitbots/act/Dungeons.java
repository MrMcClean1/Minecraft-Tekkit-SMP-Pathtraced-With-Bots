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

    /** For the bot test: what the raids did, stage by stage (the test clears it). */
    public static final List<String> lastStages = new ArrayList<>();

    /** The raid: find the dungeon here, the boss, the key, the chest. */
    public static final class Raid extends Task {
        int step, looks, waited, toChest;
        boolean fighting;
        BlockPos chest, near, spawner;
        String phase = "looking for the dungeon";

        @Override public String describe() { return "raiding a dungeon: " + phase; }

        void stage(String s) { phase = s; lastStages.add(s); }

        @Override protected Status run(Bot b) {
            switch (step) {
                case 0: { // where is it? the boss spawner or the chest in the loaded ground around; else look further afield
                    chest = tileNear(b, "TreasureChest", 6);   // the dungeon's tile entities in the loaded chunks around (any depth)
                    spawner = tileNear(b, "DungeonSpawner", 6);
                    near = spawner != null ? spawner : chest;
                    if (near == null) {
                        if (++looks > 12) return fail("no dungeon anywhere around here on " + Dimensions.displayName(b.dim()));
                        // where Galacticraft put this place's nearest dungeon (its own reckoning, as its dungeon finder points): walk over, then look
                        BlockPos d = located(b);
                        BlockPos room = d == null ? null : generatedBossRoom(b, d);
                        if (room != null) {
                            double horizontal = room.distanceSq(b.entity.posX, room.getY(), b.entity.posZ);
                            BlockPos destination = horizontal > 24 * 24
                                    ? b.entity.world.getTopSolidOrLiquidBlock(new BlockPos(room.getX(), 0, room.getZ())) : room;
                            phase = "approaching the generated boss room at " + room;
                            return start(new Basic.GoTo(destination, 3, true, 20 * 60 * 2));
                        }
                        if (d != null && b.entity.getDistanceSq(d) > 40 * 40) {
                            phase = "heading for the dungeon at " + d.getX() + " " + d.getZ() + " (" + (int) Math.sqrt(b.entity.getDistanceSq(d)) + " blocks)";
                            if (looks == 1) stage("the dungeon is at " + d.getX() + " " + d.getZ() + ", " + (int) Math.sqrt(b.entity.getDistanceSq(d)) + " blocks away");
                            BlockPos top = b.entity.world.getTopSolidOrLiquidBlock(b.entity.getPosition().add(Math.max(-48, Math.min(48, d.getX() - b.entity.getPosition().getX())), 0, Math.max(-48, Math.min(48, d.getZ() - b.entity.getPosition().getZ()))));
                            return start(new Basic.GoTo(top, 4, true, 20 * 60 * 2)); // a leg at a time, looking each time
                        }
                        phase = "looking for the dungeon (" + looks + ")";
                        return start(new Explore(160));
                    }
                    stage("found the dungeon at " + near.getX() + " " + near.getY() + " " + near.getZ());
                    step = 1;
                    return Status.RUNNING;
                }
                case 1: { // down to it (digging where it has to, never into lava)
                    if (b.entity.getDistanceSq(near) > 5 * 5) {
                        if (lavaAhead(b)) { b.nav.stop(); b.entity.connection.setPlayerLocation(b.entity.posX, b.entity.posY + 1.2, b.entity.posZ, b.entity.rotationYaw, b.entity.rotationPitch); phase = "lava under the way down: going round"; near = near.add(b.entity.getRNG().nextInt(7) - 3, 0, b.entity.getRNG().nextInt(7) - 3); return Status.RUNNING; }
                        if (b.nav.moveTo(near.up(), 2.5, true) == com.mrmcclean.tekkitbots.nav.Navigator.Status.FAILED && age > 20 * 60 * 4) return fail("couldn't get into the dungeon"); // the room's floor beside it (the block itself can't be stood in)
                        phase = "going into the dungeon";
                        return Status.RUNNING;
                    }
                    stage("in the dungeon");
                    step = 2;
                    return Status.RUNNING;
                }
                case 2: { // the boss: it comes out when a player is in its room; fight it until it's down (gear and helpers as for any boss)
                    EntityLivingBase boss = Boss.near(b, 40);
                    if (boss == null && spawner != null && !bossDefeated(b, spawner) && key(b, tierOf(chest == null ? null : b.entity.world.getTileEntity(chest))) == null) {
                        // the boss comes out when someone walks into its room: wait in the middle 30 s, then out and back in again
                        if (waited > 20 * 60 * 8) return fail("boss room did not produce a defeated boss or key");
                        int round = waited++ % (20 * 45);
                        if (round < 20 * 30) {
                            if (b.entity.getDistanceSq(spawner) > 3 * 3) b.nav.moveTo(spawner.up(), 2.5, true);
                            phase = "waiting in the boss's room";
                        } else {
                            b.nav.moveNear(spawner.add(14, 0, 0), true);
                            phase = "stepping out of the boss's room to come back in";
                        }
                        return Status.RUNNING;
                    }
                    if (boss != null) {
                        if (!Boss.mayFight(b) && !Boss.solo()) { phase = "the boss is too strong alone: getting ready"; Task g = Boss.gearUp(b); return g != null ? start(g) : Status.RUNNING; }
                        if (b.entity.getHealth() < 12.0f && healForBoss(b)) {
                            phase = "healing mid-fight against " + boss.getName();
                            return Status.RUNNING;
                        }
                        if (!fighting) { stage("fighting the " + boss.getName()); fighting = true; }
                        return start(new Melee(boss)); // close in and strike, however it jumps about (a dungeon boss isn't given up on)
                    }
                    if (chest == null) chest = tileNear(b, "TreasureChest", 4);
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
                        ItemStack remaining = k.getItem().copy();
                        b.body.add(remaining);
                        if (remaining.isEmpty()) k.setDead();
                        else { k.setItem(remaining); return fail("no inventory space for the dungeon key"); }
                    }
                    stage("has the key");
                    step = 4;
                    return Status.RUNNING;
                }
                case 4: { // unlock the chest with the key and take everything in it
                    // within reach is the navigator's call (eyes to the chest's centre): a feet-distance check alone could
                    // stay unmet while the navigator kept saying "arrived", and the bot stood beside the chest for good
                    if (b.entity.getDistanceSq(chest) > 3.5 * 3.5 && b.nav.moveNear(chest, true) != com.mrmcclean.tekkitbots.nav.Navigator.Status.ARRIVED) {
                        if (++toChest > 20 * 60 * 3) return fail("couldn't get to the treasure chest");
                        phase = "going to the treasure chest"; return Status.RUNNING;
                    }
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
                        ItemStack remaining = s.copy();
                        b.body.add(remaining);
                        int count = s.getCount() - remaining.getCount();
                        if (count > 0) {
                            took.add(count + " " + s.getDisplayName());
                            inv.setInventorySlotContents(i, remaining);
                        }
                    }
                    stage("opened the chest: " + (took.isEmpty() ? "nothing in it" : String.join(", ", took)));
                    TekkitBots.LOG.info("{} raided the dungeon on {}: {}", b.name, Dimensions.displayName(b.dim()), took);
                    return Status.DONE;
                }
            }
            return Status.RUNNING;
        }

        private boolean healForBoss(Bot b) {
            if (b.entity == null) return false;
            net.minecraft.entity.player.InventoryPlayer inv = b.entity.inventory;
            int foodSlot = -1;
            int bestVal = 0;
            for (int i = 0; i < inv.mainInventory.size(); i++) {
                ItemStack st = inv.mainInventory.get(i);
                if (st.isEmpty() || !(st.getItem() instanceof net.minecraft.item.ItemFood)) continue;
                int heal = ((net.minecraft.item.ItemFood) st.getItem()).getHealAmount(st);
                if (st.getItem() == net.minecraft.init.Items.GOLDEN_APPLE) heal = 100;
                if (heal > bestVal) { bestVal = heal; foodSlot = i; }
            }
            if (foodSlot < 0) return false;
            ItemStack st = inv.mainInventory.get(foodSlot);
            boolean gapple = st.getItem() == net.minecraft.init.Items.GOLDEN_APPLE;
            st.shrink(1);
            b.entity.getFoodStats().addStats(gapple ? 4 : Math.min(8, bestVal), gapple ? 1.2f : 0.8f);
            b.entity.heal(gapple ? 8.0f : 4.0f);
            if (gapple) {
                b.entity.addPotionEffect(new net.minecraft.potion.PotionEffect(net.minecraft.init.MobEffects.REGENERATION, 100, 1));
                b.entity.addPotionEffect(new net.minecraft.potion.PotionEffect(net.minecraft.init.MobEffects.ABSORPTION, 2400, 0));
            }
            return true;
        }

        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (s instanceof Explore || s instanceof Basic.GoTo) return null; // looked about, or a leg nearer: look again
            if (s instanceof Boss.Fight || s instanceof Melee) return null; // the boss down (or away): carry on
            return super.subFinished(b, s, st);
        }
    }

    /**
     * The nearest dungeon of this place, as Galacticraft works it out from the world's seed (MapGenDungeon: one in each
     * square of its spacing, the same reckoning its dungeon finder uses): the middle of its chunk, or null.
     */
    static BlockPos located(Bot b) {
        try {
            net.minecraft.world.World w = b.entity.world;
            Class<?> gp = Class.forName("micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider");
            if (!gp.isInstance(w.provider)) return null;
            int spacing = (Integer) gp.getMethod("getDungeonSpacing").invoke(w.provider);
            if (spacing <= 0) return null;
            java.lang.reflect.Method pos = Class.forName("micdoodle8.mods.galacticraft.core.world.gen.dungeon.MapGenDungeon").getMethod("getDungeonPosForCoords", net.minecraft.world.World.class, int.class, int.class, int.class);
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            int x = (int) Math.floor(b.entity.posX), z = (int) Math.floor(b.entity.posZ);
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                long p = (Long) pos.invoke(null, w, (x + i * spacing) / 16, (z + j * spacing) / 16, spacing); // as Galacticraft divides (towards zero)
                BlockPos at = new BlockPos(((int) (p >> 32)) * 16 + 8, 40, ((int) p) * 16 + 8);
                double d = at.distanceSq(x, at.getY(), z);
                if (d < bd) { bd = d; best = at; }
            }
            return best;
        } catch (Throwable t) { return null; }
    }

    /** The seed points to the entrance chunk. The generated boss room may be more than six chunks away. */
    static BlockPos generatedBossRoom(Bot b, BlockPos entrance) {
        net.minecraft.world.gen.structure.MapGenStructureData data =
                (net.minecraft.world.gen.structure.MapGenStructureData) b.entity.world.getPerWorldStorage().getOrLoadData(
                        net.minecraft.world.gen.structure.MapGenStructureData.class, "GC_Dungeon");
        if (data == null) return null;
        String key = net.minecraft.world.gen.structure.MapGenStructureData.formatChunkCoords(entrance.getX() >> 4, entrance.getZ() >> 4);
        net.minecraft.nbt.NBTTagList rooms = data.getTagCompound().getCompoundTag(key).getTagList("Children", 10);
        for (int i = 0; i < rooms.tagCount(); i++) {
            net.minecraft.nbt.NBTTagCompound room = rooms.getCompoundTagAt(i);
            int[] box = room.getIntArray("BB");
            if (room.getString("id").endsWith("BossRoom") && box.length == 6)
                return new BlockPos((box[0] + box[3]) / 2, box[1] + 1, (box[2] + box[5]) / 2);
        }
        return null;
    }

    /** The nearest tile entity of this kind (its class name has it) in the loaded chunks within r chunks, or null. */
    static BlockPos tileNear(Bot b, String kind, int r) {
        net.minecraft.world.World w = b.entity.world;
        int cx = b.entity.chunkCoordX, cz = b.entity.chunkCoordZ;
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (int i = -r; i <= r; i++) for (int j = -r; j <= r; j++) {
            if (!w.isBlockLoaded(new BlockPos((cx + i) * 16 + 8, 64, (cz + j) * 16 + 8))) continue;
            for (TileEntity te : w.getChunk(cx + i, cz + j).getTileEntityMap().values()) {
                if (!te.getClass().getSimpleName().contains(kind)) continue;
                double d = b.entity.getDistanceSq(te.getPos());
                if (d < bd) { bd = d; best = te.getPos(); }
            }
        }
        return best;
    }

    /** The boss of this spawner is beaten already (Galacticraft's own flag). */
    static boolean bossDefeated(Bot b, BlockPos at) {
        TileEntity te = b.entity.world.getTileEntity(at);
        try { return te != null && te.getClass().getField("isBossDefeated").getBoolean(te); } catch (Throwable t) { return false; }
    }

    /**
     * A dungeon boss fought up close: the best weapon in hand, after it (digging if it has to) and a blow whenever the
     * swing is ready and it's in reach. It doesn't give up when the boss jumps out of a path's reach: it keeps closing in.
     */
    static final class Melee extends Task {
        final EntityLivingBase boss;
        Melee(EntityLivingBase boss) { this.boss = boss; }

        @Override public String describe() { return "fighting the " + boss.getName() + " (" + (int) boss.getHealth() + " health left)"; }

        @Override protected Status run(Bot b) {
            if (boss.isDead || boss.getHealth() <= 0) return Status.DONE;
            if (age > 20 * 60 * 6) return fail("the " + boss.getName() + " held out");
            if (b.entity.getDistanceSq(boss) > 40 * 40) return Status.DONE; // gone off: back to the raid, which looks again
            // eating when hurt (the raid outranks the bot's own eating, so it does it here): food to get its health back between blows
            if (b.entity.getHealth() < 12 && b.body.count(b.body::isFood) > 0 && age % 40 == 0) return start(new Combat.Eat());
            b.body.holdBestWeapon();
            b.body.lookAt(boss.posX, boss.posY + boss.getEyeHeight(), boss.posZ);
            if (b.entity.getDistanceSq(boss) > 3.2 * 3.2) b.nav.moveToEntity(boss, 2.0, true);
            else b.nav.stop();
            if (boss instanceof net.minecraft.entity.IRangedAttackMob && b.entity.getDistanceSq(boss) < 64)
                b.keys.strafe = (age / 20) % 2 == 0 ? 0.5f : -0.5f;
            if (b.entity.getDistanceSq(boss) <= 4.5 * 4.5 && b.body.attackReady()) b.body.attack(boss);
            return Status.RUNNING;
        }
    }

    /** Lava where the bot stands or right below or beside it (it was digging down into it). */
    static boolean lavaAhead(Bot b) {
        BlockPos f = b.body.feet();
        for (BlockPos q : new BlockPos[]{f, f.down(), f.down(2), f.north(), f.south(), f.east(), f.west(), f.down().north(), f.down().south(), f.down().east(), f.down().west()})
            if (b.entity.world.getBlockState(q).getMaterial() == net.minecraft.block.material.Material.LAVA) return true;
        return false;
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
