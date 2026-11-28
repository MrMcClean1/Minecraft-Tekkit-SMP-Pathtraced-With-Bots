package com.mrmcclean.tekkitbots;

import com.mrmcclean.tekkitbots.faction.Protection;
import net.minecraft.block.state.IBlockState;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.*;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

import java.util.function.Predicate;

/**
 * The bot's hands and eyes on its player entity: look at things, hold the right item, break and place blocks the
 * way a player's client would ask the server to (so every mod's events and protections see a player doing it),
 * use items, fight, and sort out its inventory.
 */
public final class Body {
    public final Bot bot;
    public Body(Bot bot) { this.bot = bot; }

    public EntityPlayerMP p() { return bot.entity; }
    public World world() { return bot.entity.world; }
    public BlockPos feet() { return new BlockPos(MathHelper.floor(p().posX), MathHelper.floor(p().posY + 0.01), MathHelper.floor(p().posZ)); }
    public Vec3d eyes() { return new Vec3d(p().posX, p().posY + p().getEyeHeight(), p().posZ); }
    public double reach() { return 4.5; }

    public boolean canReach(BlockPos pos) { return eyes().squareDistanceTo(new Vec3d(pos).add(0.5, 0.5, 0.5)) <= (reach() + 0.4) * (reach() + 0.4); }

    public void lookAt(double x, double y, double z) {
        EntityPlayerMP p = p();
        double dx = x - p.posX, dy = y - (p.posY + p.getEyeHeight()), dz = z - p.posZ;
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (MathHelper.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(MathHelper.atan2(dy, h) * 180 / Math.PI);
        p.rotationYaw = yaw; p.rotationYawHead = yaw; p.renderYawOffset = yaw;
        p.rotationPitch = MathHelper.clamp(pitch, -90, 90);
    }

    public void lookAt(BlockPos pos) { lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5); }
    public void lookAt(Entity e) { lookAt(e.posX, e.posY + e.getEyeHeight() * 0.8, e.posZ); }

    // ------------------------------------------------------------------ inventory

    public int count(Predicate<ItemStack> what) {
        int n = 0;
        for (ItemStack s : p().inventory.mainInventory) if (!s.isEmpty() && what.test(s)) n += s.getCount();
        for (ItemStack s : p().inventory.offHandInventory) if (!s.isEmpty() && what.test(s)) n += s.getCount();
        return n;
    }

    public int count(Item item, int meta) { return count(s -> s.getItem() == item && (meta == OreDictionary.WILDCARD_VALUE || s.getMetadata() == meta)); }

    public int slotOf(Predicate<ItemStack> what) {
        for (int i = 0; i < p().inventory.mainInventory.size(); i++) {
            ItemStack s = p().inventory.mainInventory.get(i);
            if (!s.isEmpty() && what.test(s)) return i;
        }
        return -1;
    }

    /** Puts a matching stack in the main hand (moving it into the hotbar if needed). False if there's none. */
    public boolean hold(Predicate<ItemStack> what) {
        EntityPlayerMP p = p();
        ItemStack cur = p.getHeldItemMainhand();
        if (!cur.isEmpty() && what.test(cur)) return true;
        int slot = slotOf(what);
        if (slot < 0) return false;
        if (slot < 9) { p.inventory.currentItem = slot; return true; }
        // swap it into the current hotbar slot
        int hb = p.inventory.currentItem;
        ItemStack a = p.inventory.mainInventory.get(hb), b = p.inventory.mainInventory.get(slot);
        p.inventory.mainInventory.set(hb, b);
        p.inventory.mainInventory.set(slot, a);
        return true;
    }

    public void holdNothingSpecial() {
        // a slot with no tool keeps tools from wearing out on things that don't need them
        for (int i = 0; i < 9; i++) if (p().inventory.mainInventory.get(i).isEmpty()) { p().inventory.currentItem = i; return; }
    }

    public boolean add(ItemStack s) { return p().inventory.addItemStackToInventory(s); }

    /** Takes up to n of what matches out of the inventory; how many it took. */
    public int take(Predicate<ItemStack> what, int n) {
        int got = 0;
        for (int i = 0; i < p().inventory.mainInventory.size() && got < n; i++) {
            ItemStack s = p().inventory.mainInventory.get(i);
            if (s.isEmpty() || !what.test(s)) continue;
            int k = Math.min(n - got, s.getCount());
            s.shrink(k);
            got += k;
        }
        return got;
    }

    /** Copies of up to n matching items, taken out of the inventory. */
    public java.util.List<ItemStack> takeStacks(Predicate<ItemStack> what, int n) {
        java.util.List<ItemStack> out = new java.util.ArrayList<>();
        int left = n;
        for (int i = 0; i < p().inventory.mainInventory.size() && left > 0; i++) {
            ItemStack s = p().inventory.mainInventory.get(i);
            if (s.isEmpty() || !what.test(s)) continue;
            int k = Math.min(left, s.getCount());
            out.add(s.splitStack(k));
            left -= k;
        }
        return out;
    }

    public int freeSlots() {
        int n = 0;
        for (ItemStack s : p().inventory.mainInventory) if (s.isEmpty()) n++;
        return n;
    }

    // ------------------------------------------------------------------ tools and weapons

    /** How fast this bot breaks the block with the given stack in hand (the game's own sum). */
    public float relativeHardness(IBlockState s, BlockPos pos, ItemStack in) {
        EntityPlayerMP p = p();
        int cur = p.inventory.currentItem;
        ItemStack was = p.inventory.mainInventory.get(cur);
        p.inventory.mainInventory.set(cur, in);
        try { return s.getPlayerRelativeBlockHardness(p, world(), pos); }
        catch (Throwable e) { return -1; }
        finally { p.inventory.mainInventory.set(cur, was); }
    }

    /** The inventory slot whose item breaks this block fastest (and can harvest it), or -1 for bare hands. */
    public int bestToolSlot(IBlockState s, BlockPos pos) {
        double bestScore = toolScore(s, pos, ItemStack.EMPTY);
        int bestSlot = -1;
        for (int i = 0; i < p().inventory.mainInventory.size(); i++) {
            ItemStack st = p().inventory.mainInventory.get(i);
            if (st.isEmpty()) continue;
            if (st.isItemStackDamageable() && st.getMaxDamage() - st.getItemDamage() < 2) continue; // about to break
            // Skip plain non-tool items (blocks, food, ores) without invoking Forge BreakSpeed events 30x per lookup
            if (st.getDestroySpeed(s) <= 1.0f && (s.getMaterial().isToolNotRequired() || !canHarvest(s, st))) continue;
            double sc = toolScore(s, pos, st);
            if (sc > bestScore * 1.0001) { bestScore = sc; bestSlot = i; }
        }
        return bestSlot;
    }

    private double toolScore(IBlockState s, BlockPos pos, ItemStack st) {
        float h = relativeHardness(s, pos, st);
        return (canHarvest(s, st) ? 1000 : 0) + Math.max(0, h) * 100;
    }

    public boolean canHarvest(IBlockState s, ItemStack tool) {
        if (s.getMaterial().isToolNotRequired()) return true;
        String need = s.getBlock().getHarvestTool(s);
        if (need == null) return !tool.isEmpty() && tool.canHarvestBlock(s);
        int level = s.getBlock().getHarvestLevel(s);
        return !tool.isEmpty() && tool.getItem().getHarvestLevel(tool, need, p(), s) >= level;
    }

    /** True if something in the inventory harvests this block (gets its drops). */
    public boolean canHarvestWithInventory(IBlockState s) {
        if (canHarvest(s, ItemStack.EMPTY)) return true;
        for (ItemStack st : p().inventory.mainInventory) if (!st.isEmpty() && canHarvest(s, st)) return true;
        return false;
    }

    public float breakTicks(BlockPos pos, IBlockState s) {
        int slot = bestToolSlot(s, pos);
        float h = relativeHardness(s, pos, slot < 0 ? ItemStack.EMPTY : p().inventory.mainInventory.get(slot));
        if (h <= 0) return -1;
        return 1f / h;
    }

    public double attackDamage(ItemStack st) {
        double d = 1;
        for (net.minecraft.entity.ai.attributes.AttributeModifier m : st.getAttributeModifiers(EntityEquipmentSlot.MAINHAND).get(SharedMonsterAttributes.ATTACK_DAMAGE.getName()))
            d += m.getAmount();
        return d;
    }

    public void holdBestWeapon() {
        int best = -1;
        double dmg = 1.01;
        for (int i = 0; i < p().inventory.mainInventory.size(); i++) {
            ItemStack st = p().inventory.mainInventory.get(i);
            if (st.isEmpty()) continue;
            double d = attackDamage(st);
            if (d > dmg) { dmg = d; best = i; }
        }
        if (best >= 0) { final ItemStack want = p().inventory.mainInventory.get(best); hold(s -> s == want); }
    }

    /** Wears the best armour it carries. */
    public void wearBestArmour() {
        EntityPlayerMP p = p();
        for (int i = 0; i < p.inventory.mainInventory.size(); i++) {
            ItemStack st = p.inventory.mainInventory.get(i);
            if (st.isEmpty() || !(st.getItem() instanceof ItemArmor)) continue;
            ItemArmor a = (ItemArmor) st.getItem();
            EntityEquipmentSlot slot = a.armorType;
            ItemStack worn = p.getItemStackFromSlot(slot);
            int wornDef = worn.getItem() instanceof ItemArmor ? ((ItemArmor) worn.getItem()).damageReduceAmount : -1;
            if (a.damageReduceAmount > wornDef) {
                p.setItemStackToSlot(slot, st.copy());
                p.inventory.mainInventory.set(i, worn.copy());
            }
        }
    }

    // ------------------------------------------------------------------ the world

    /** Starts breaking a block, as a client's "start digging"; the game finishes it after the right number of ticks. */
    public boolean startBreaking(BlockPos pos) {
        if (!Protection.canBotBreak(bot, pos)) return false;
        IBlockState s = world().getBlockState(pos);
        int slot = bestToolSlot(s, pos);
        if (slot >= 0) { final ItemStack want = p().inventory.mainInventory.get(slot); hold(x -> x == want); }
        else holdNothingSpecial();
        lookAt(pos);
        EnumFacing face = faceToward(pos);
        resetDigging();
        com.mrmcclean.tekkitbots.faction.Rollback.get().record(bot, world(), pos);
        // if bot timber is disabled, sneak during log breaks so TreeCapitator skips this bot
        boolean suppressTimber = !BotConfig.timber && com.mrmcclean.tekkitbots.act.BotTimber.isLog(world(), pos, s);
        if (suppressTimber) p().setSneaking(true);
        p().interactionManager.onBlockClicked(pos, face);
        if (!world().isAirBlock(pos)) p().interactionManager.blockRemoving(pos); // "stop digging": the server finishes it when it's time
        p().swingArm(EnumHand.MAIN_HAND);
        return true;
    }

    public void cancelBreaking() { try { p().interactionManager.cancelDestroyingBlock(); } catch (Throwable ignored) {} resetDigging(); }

    /**
     * Forget any block still half-dug. The game finishes a block a client has said "stop digging" on by itself, and
     * while one is pending it ignores the next: a bot that walked away from one would then never break another.
     */
    private void resetDigging() {
        try {
            net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(net.minecraft.server.management.PlayerInteractionManager.class,
                    p().interactionManager, false, "field_73097_j"); // receivedFinishDiggingPacket
            net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(net.minecraft.server.management.PlayerInteractionManager.class,
                    p().interactionManager, false, "field_73088_d"); // isDestroyingBlock
        } catch (Throwable ignored) {}
    }

    public EnumFacing faceToward(BlockPos pos) {
        Vec3d e = eyes();
        double dx = e.x - (pos.getX() + 0.5), dy = e.y - (pos.getY() + 0.5), dz = e.z - (pos.getZ() + 0.5);
        if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > Math.abs(dz)) return dy > 0 ? EnumFacing.UP : EnumFacing.DOWN;
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? EnumFacing.EAST : EnumFacing.WEST;
        return dz > 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }

    /**
     * Places the held-or-found item at pos by clicking a solid neighbour's face, as a client would. True if
     * something is there afterwards.
     */
    public boolean place(BlockPos pos, Predicate<ItemStack> what) {
        if (!Protection.canBotPlace(bot, pos)) return false;
        World w = world();
        if (!w.getBlockState(pos).getBlock().isReplaceable(w, pos)) return false;
        if (!hold(what)) return false;
        for (EnumFacing f : EnumFacing.values()) {
            BlockPos n = pos.offset(f);
            IBlockState ns = w.getBlockState(n);
            if (ns.getBlock().isReplaceable(w, n) || ns.getMaterial().isLiquid()) continue;
            if (ns.getBlock().getCollisionBoundingBox(ns, w, n) == null) continue;
            EnumFacing clickFace = f.getOpposite();
            float hx = 0.5f + clickFace.getXOffset() * 0.5f, hy = 0.5f + clickFace.getYOffset() * 0.5f, hz = 0.5f + clickFace.getZOffset() * 0.5f;
            lookAt(n.getX() + hx, n.getY() + hy, n.getZ() + hz);
            ItemStack held = p().getHeldItemMainhand();
            com.mrmcclean.tekkitbots.faction.Rollback.get().record(bot, w, pos);
            boolean wasSneaking = p().isSneaking();
            p().setSneaking(true); // don't open the neighbour's GUI (a chest, a machine) instead
            EnumActionResult r;
            try { r = p().interactionManager.processRightClickBlock(p(), w, held, EnumHand.MAIN_HAND, n, clickFace, hx, hy, hz); }
            finally { p().setSneaking(wasSneaking); }
            p().swingArm(EnumHand.MAIN_HAND);
            if (!w.getBlockState(pos).getBlock().isReplaceable(w, pos)) {
                Protection.botPlaced(bot, w, pos);
                return true;
            }
            if (r == EnumActionResult.SUCCESS) return true;
        }
        return false;
    }

    /** Right-clicks a block with whatever is held (doors, levers, a treetap on rubber wood, a bucket on water). */
    public EnumActionResult use(BlockPos pos, EnumFacing face) {
        lookAt(pos);
        ItemStack held = p().getHeldItemMainhand();
        EnumActionResult r = p().interactionManager.processRightClickBlock(p(), world(), held, EnumHand.MAIN_HAND, pos, face,
                0.5f + face.getXOffset() * 0.5f, 0.5f + face.getYOffset() * 0.5f, 0.5f + face.getZOffset() * 0.5f);
        p().swingArm(EnumHand.MAIN_HAND);
        return r;
    }

    /**
     * Empties a water bucket into a block, the way the bucket itself does it (aiming a bucket at a spot inside a pit
     * from a few blocks away often hits its rim instead). True if the water went in.
     */
    public boolean pourWater(BlockPos pos) {
        if (!Protection.canBotPlace(bot, pos) || !hold(x -> x.getItem() == net.minecraft.init.Items.WATER_BUCKET)) return false;
        lookAt(pos);
        com.mrmcclean.tekkitbots.faction.Rollback.get().record(bot, world(), pos);
        boolean ok = ((net.minecraft.item.ItemBucket) net.minecraft.init.Items.WATER_BUCKET).tryPlaceContainedLiquid(p(), world(), pos);
        if (ok) p().setHeldItem(EnumHand.MAIN_HAND, new ItemStack(net.minecraft.init.Items.BUCKET));
        p().swingArm(EnumHand.MAIN_HAND);
        return ok;
    }

    /** Fills an empty bucket from a water source block. */
    public boolean scoopWater(BlockPos pos) {
        IBlockState s = world().getBlockState(pos);
        if (s.getMaterial() != net.minecraft.block.material.Material.WATER || !(s.getBlock() instanceof net.minecraft.block.BlockLiquid) || s.getValue(net.minecraft.block.BlockLiquid.LEVEL) != 0) return false;
        if (!hold(x -> x.getItem() == net.minecraft.init.Items.BUCKET)) return false;
        lookAt(pos);
        world().setBlockToAir(pos);
        ItemStack held = p().getHeldItemMainhand();
        held.shrink(1);
        ItemStack full = new ItemStack(net.minecraft.init.Items.WATER_BUCKET);
        if (held.isEmpty()) p().setHeldItem(EnumHand.MAIN_HAND, full);
        else if (!add(full)) drop(full);
        p().swingArm(EnumHand.MAIN_HAND);
        return true;
    }

    /** Right-clicks the air with the held item (eat, drink, throw, a bucket on what it looks at). */
    public EnumActionResult useHeld() {
        return p().interactionManager.processRightClick(p(), world(), p().getHeldItemMainhand(), EnumHand.MAIN_HAND);
    }

    public void attack(Entity e) {
        lookAt(e);
        p().attackTargetEntityWithCurrentItem(e);
        p().swingArm(EnumHand.MAIN_HAND);
    }

    public boolean attackReady() { return p().getCooledAttackStrength(0.5f) >= 0.95f; }

    public void drop(ItemStack s) {
        if (s.isEmpty()) return;
        p().dropItem(s, false, true);
    }

    /** Things it can build with and lose without a second thought. */
    public static boolean throwaway(ItemStack s) {
        if (s.isEmpty() || !(s.getItem() instanceof ItemBlock)) return false;
        net.minecraft.block.Block b = ((ItemBlock) s.getItem()).getBlock();
        return b == Blocks.COBBLESTONE || b == Blocks.DIRT || b == Blocks.NETHERRACK || b == Blocks.STONE && s.getMetadata() != 0
                || b == Blocks.SANDSTONE || b == Blocks.END_STONE || hasOre(s, "cobblestone") || hasOre(s, "stone") && b != Blocks.STONE;
    }

    public static boolean hasOre(ItemStack s, String name) {
        if (s.isEmpty()) return false;
        for (int id : OreDictionary.getOreIDs(s)) if (OreDictionary.getOreName(id).equals(name)) return true;
        return false;
    }

    public static boolean oreNameStarts(ItemStack s, String prefix) {
        if (s.isEmpty()) return false;
        for (int id : OreDictionary.getOreIDs(s)) if (OreDictionary.getOreName(id).startsWith(prefix)) return true;
        return false;
    }

    public int throwawayCount() { return count(Body::throwaway); }

    public boolean isFood(ItemStack s) { return s.getItem() instanceof ItemFood && !(s.getItem() == Items.ROTTEN_FLESH || s.getItem() == Items.SPIDER_EYE || s.getItem() == Items.POISONOUS_POTATO || s.getItem() == Items.CHICKEN); }

    public EntityLivingBase living() { return p(); }

    public static int fortune(EntityPlayerMP p) { return EnchantmentHelper.getMaxEnchantmentLevel(net.minecraft.init.Enchantments.FORTUNE, p); }
}
