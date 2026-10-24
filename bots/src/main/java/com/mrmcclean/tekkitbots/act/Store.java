package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import net.minecraft.item.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/** Puts what it doesn't need on hand into its chest (keeps tools, armour, some food, torches and building blocks). */
public final class Store extends Task {
    final BlockPos chest;
    public Store(BlockPos chest) { this.chest = chest; }
    @Override public String describe() { return "putting things in my chest"; }

    @Override protected Status run(Bot b) {
        if (!Protection.canBotOpen(b, chest)) return fail("not my chest");
        if (!b.body.canReach(chest)) {
            Navigator.Status s = b.nav.moveNear(chest, true);
            if (s == Navigator.Status.FAILED) return fail("can't get to my chest");
            return Status.RUNNING;
        }
        b.nav.stop();
        b.body.lookAt(chest);
        TileEntity te = b.entity.world.getTileEntity(chest);
        IItemHandler h = te == null ? null : te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.UP);
        if (h == null) { b.memory.unplace("chest", b.dim()); return fail("the chest is gone"); }
        int keptBlocks = 0, keptFood = 0;
        for (int i = 0; i < b.entity.inventory.mainInventory.size(); i++) {
            ItemStack s = b.entity.inventory.mainInventory.get(i);
            if (s.isEmpty()) continue;
            Item it = s.getItem();
            if (it instanceof ItemTool || it instanceof ItemSword || it instanceof ItemArmor || it instanceof ItemBow || it instanceof ItemShears || it instanceof ItemHoe) continue;
            if (b.body.isFood(s) && keptFood < 16) { keptFood += s.getCount(); continue; }
            if (Body.throwaway(s) && keptBlocks < 96) { keptBlocks += s.getCount(); continue; }
            if (it == Item.getItemFromBlock(net.minecraft.init.Blocks.TORCH) || it == net.minecraft.init.Items.BUCKET) continue;
            ItemStack rest = ItemHandlerHelper.insertItem(h, s.copy(), false);
            b.entity.inventory.mainInventory.set(i, rest);
        }
        return Status.DONE;
    }
}
