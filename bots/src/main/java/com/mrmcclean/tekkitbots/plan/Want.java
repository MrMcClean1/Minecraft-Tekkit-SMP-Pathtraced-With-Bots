package com.mrmcclean.tekkitbots.plan;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.Ingredient;
import net.minecraftforge.oredict.OreDictionary;

import java.util.function.Predicate;

/**
 * An item someone wants, loosely: an exact item, any damage of an item, an ore dictionary name, or a recipe
 * ingredient. "example" is one concrete stack it stands for (for names, costs and recipes).
 */
public final class Want implements Predicate<ItemStack> {
    public final Predicate<ItemStack> test;
    public final ItemStack example;
    public final String key;

    /** Every item it could be (for an ore name or an ingredient: all of them), for finding blocks that drop one. */
    public final java.util.List<Item> items = new java.util.ArrayList<>();

    private Want(Predicate<ItemStack> test, ItemStack example, String key) {
        this.test = test; this.example = example; this.key = key;
        if (!example.isEmpty()) items.add(example.getItem());
    }

    private Want with(Iterable<ItemStack> all) {
        for (ItemStack s : all) if (!s.isEmpty() && !items.contains(s.getItem())) items.add(s.getItem());
        return this;
    }

    @Override public boolean test(ItemStack s) { return !s.isEmpty() && test.test(s); }

    public static Want of(ItemStack s) {
        final Item item = s.getItem();
        final int meta = s.getMetadata();
        String crystal = MachineRecipes.crystalTag(s);
        if (crystal != null)
            return new Want(x -> crystal.equals(MachineRecipes.crystalTag(x)), s.copy(), item.getRegistryName() + ":" + crystal);
        if (s.getHasSubtypes() && meta != OreDictionary.WILDCARD_VALUE)
            return new Want(x -> x.getItem() == item && x.getMetadata() == meta, s.copy(), item.getRegistryName() + ":" + meta);
        return new Want(x -> x.getItem() == item, new ItemStack(item, 1, meta == OreDictionary.WILDCARD_VALUE ? 0 : meta), String.valueOf(item.getRegistryName()));
    }

    public static Want of(Item item) { return of(new ItemStack(item)); }

    /** Anything good to eat, planned for as cooked beef (hunt a cow, cook it). */
    public static Want food() {
        return new Want(x -> x.getItem() instanceof net.minecraft.item.ItemFood && x.getItem() != net.minecraft.init.Items.ROTTEN_FLESH
                && x.getItem() != net.minecraft.init.Items.SPIDER_EYE && x.getItem() != net.minecraft.init.Items.POISONOUS_POTATO,
                new ItemStack(net.minecraft.init.Items.COOKED_BEEF), "food");
    }

    public static Want ore(String name) {
        java.util.List<ItemStack> l = OreDictionary.getOres(name, false);
        ItemStack ex = l.isEmpty() ? ItemStack.EMPTY : l.get(0).copy();
        if (!ex.isEmpty() && ex.getMetadata() == OreDictionary.WILDCARD_VALUE) ex = new ItemStack(ex.getItem(), 1, 0);
        return new Want(x -> {
            for (int id : OreDictionary.getOreIDs(x)) if (OreDictionary.getOreName(id).equals(name)) return true;
            return false;
        }, ex, "ore:" + name).with(l);
    }

    public static Want of(Ingredient ing) {
        ItemStack[] m = ing.getMatchingStacks();
        ItemStack ex = m.length == 0 ? ItemStack.EMPTY : m[0].copy();
        if (!ex.isEmpty() && ex.getMetadata() == OreDictionary.WILDCARD_VALUE) ex = new ItemStack(ex.getItem(), 1, 0);
        if (m.length == 1 && MachineRecipes.crystalTag(ex) != null) return of(ex);
        StringBuilder k = new StringBuilder("ing:");
        for (ItemStack x : m) k.append(x.getItem().getRegistryName()).append(':').append(x.getMetadata()).append(',');
        return new Want(ing::apply, ex, k.toString()).with(java.util.Arrays.asList(m));
    }

    /** Any item the ingredient takes (any planks), planned for as the given example. */
    public static Want of(Ingredient ing, ItemStack example) {
        if (example.isEmpty()) return of(ing);
        ItemStack ex = example.copy();
        ex.setCount(1);
        return new Want(ing::apply, ex, "ing:" + ex.getItem().getRegistryName() + ":" + ex.getMetadata()).with(java.util.Arrays.asList(ing.getMatchingStacks()));
    }

    public String name() {
        if (example.isEmpty()) return key;
        try { return example.getDisplayName(); } catch (Throwable e) { return String.valueOf(example.getItem().getRegistryName()); }
    }

    @Override public String toString() { return name(); }
}
