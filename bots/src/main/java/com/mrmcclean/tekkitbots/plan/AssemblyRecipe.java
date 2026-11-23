package com.mrmcclean.tekkitbots.plan;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.util.NonNullList;
import net.minecraft.world.World;
import net.minecraftforge.registries.IForgeRegistryEntry;

/**
 * A recipe made at a machine with more parts than a crafting grid holds, or that isn't a grid at all: Galacticraft's
 * Circuit Fabricator, NASA Workbench (rockets, buggy), Refinery (oil to fuel) and Oxygen Compressor (filling a tank).
 * Read from the mod's own recipe lists; only the planner uses it (it isn't in the game's recipe registry). The bot
 * needs the machine with it (as with the compressor) and coal now and then for its power. A part in {@code keep}
 * (a NASA Workbench schematic) must be there but isn't used up.
 */
public final class AssemblyRecipe extends IForgeRegistryEntry.Impl<IRecipe> implements IRecipe {
    public final ItemStack output, station;
    public final NonNullList<Ingredient> parts;
    public final java.util.Set<Integer> keep = new java.util.HashSet<>();
    public final String machine;
    /** Powered (coal now and then), as Galacticraft's and Forestry's machines; a crafting grid or using an item isn't. */
    public boolean power = true;
    /** Made by the game's own code from the first part (writing a link into a Mystcraft book), else null: the output as read. */
    public java.util.function.BiFunction<net.minecraft.entity.player.EntityPlayer, ItemStack, ItemStack> finish;

    public AssemblyRecipe(String machine, ItemStack output, ItemStack station, NonNullList<Ingredient> parts) {
        this.machine = machine; this.output = output; this.station = station; this.parts = parts;
    }

    @Override public boolean matches(InventoryCrafting inv, World w) { return false; }
    @Override public ItemStack getCraftingResult(InventoryCrafting inv) { return output.copy(); }
    @Override public boolean canFit(int width, int height) { return false; }
    @Override public ItemStack getRecipeOutput() { return output; }
    @Override public NonNullList<Ingredient> getIngredients() { return parts; }
    @Override public boolean isDynamic() { return true; }
}
