package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

/**
 * Turns what a player types ("iron", "16 oak logs", "a diamond pickaxe", "copper cable") into an item: common words
 * first (iron means iron ingots, wood means any logs), then every item's name in the game, modded ones included.
 */
public final class ItemNames {
    private ItemNames() {}

    private static final Map<String, String> WORDS = new HashMap<>();
    static {
        String[][] w = {
                {"iron", "ore:ingotIron"}, {"gold", "ore:ingotGold"}, {"copper", "ore:ingotCopper"}, {"tin", "ore:ingotTin"}, {"bronze", "ore:ingotBronze"},
                {"silver", "ore:ingotSilver"}, {"lead", "ore:ingotLead"}, {"steel", "ore:ingotSteel"}, {"refined iron", "ore:ingotRefinedIron"},
                {"diamond", "ore:gemDiamond"}, {"emerald", "ore:gemEmerald"}, {"coal", "minecraft:coal:0"}, {"charcoal", "minecraft:coal:1"},
                {"redstone", "ore:dustRedstone"}, {"lapis", "ore:gemLapis"}, {"quartz", "ore:gemQuartz"},
                {"wood", "ore:logWood"}, {"log", "ore:logWood"}, {"logs", "ore:logWood"}, {"plank", "ore:plankWood"}, {"planks", "ore:plankWood"},
                {"stick", "ore:stickWood"}, {"sticks", "ore:stickWood"}, {"stone", "minecraft:cobblestone"}, {"cobble", "minecraft:cobblestone"},
                {"cobblestone", "minecraft:cobblestone"}, {"dirt", "minecraft:dirt"}, {"sand", "minecraft:sand"}, {"glass", "minecraft:glass"},
                {"torch", "minecraft:torch"}, {"torches", "minecraft:torch"}, {"string", "minecraft:string"}, {"leather", "minecraft:leather"},
                {"wool", "minecraft:wool"}, {"bread", "minecraft:bread"}, {"food", "food"}, {"obsidian", "minecraft:obsidian"},
                {"rubber", "ore:itemRubber"}, {"resin", "ic2:misc_resource:4"}, {"uranium", "ore:ingotUranium"}, {"bucket", "minecraft:bucket"},
                {"water", "minecraft:water_bucket"}, {"lava", "minecraft:lava_bucket"}, {"bed", "minecraft:bed"}, {"chest", "minecraft:chest"},
                {"furnace", "minecraft:furnace"}, {"crafting table", "minecraft:crafting_table"}, {"table", "minecraft:crafting_table"},
        };
        for (String[] x : w) WORDS.put(x[0], x[1]);
    }

    private static List<Object[]> index; // {lowercase name, ItemStack}

    private static void build() {
        index = new ArrayList<>();
        for (Item it : ForgeRegistries.ITEMS) {
            NonNullList<ItemStack> subs = NonNullList.create();
            try { it.getSubItems(CreativeTabs.SEARCH, subs); } catch (Throwable ignored) {}
            if (subs.isEmpty()) subs.add(new ItemStack(it));
            for (ItemStack s : subs) {
                if (s.isEmpty()) continue;
                String n;
                try { n = s.getDisplayName(); } catch (Throwable e) { n = ""; }
                if (n == null || n.isEmpty() || n.contains(".name")) n = it.getRegistryName().getPath().replace('_', ' ');
                index.add(new Object[]{n.toLowerCase(Locale.ROOT), s.copy()});
            }
        }
    }

    /** The best item for these words, or null. */
    public static Want find(String words) {
        String q = words.toLowerCase(Locale.ROOT).trim().replaceAll("^(a|an|the|some|any|more)\\s+", "").replaceAll("[^a-z0-9 ]", "").trim();
        if (q.isEmpty()) return null;
        String single = q.endsWith("ies") ? q.substring(0, q.length() - 3) + "y" : q.endsWith("es") && !q.endsWith("ses") ? q.substring(0, q.length() - 2) : q.endsWith("s") ? q.substring(0, q.length() - 1) : q;
        for (String k : new String[]{q, single}) {
            String w = WORDS.get(k);
            if (w != null) { Want r = parse(w); if (r != null) return r; }
        }
        if (index == null) build();
        Object[] best = null;
        int bestScore = 0;
        for (Object[] e : index) {
            String n = (String) e[0];
            int sc = 0;
            if (n.equals(q) || n.equals(single)) sc = 1000;
            else if (n.startsWith(q) || n.startsWith(single)) sc = 500 - n.length();
            else {
                boolean all = true;
                for (String part : single.split(" ")) if (!n.contains(part)) { all = false; break; }
                if (all) sc = 300 - n.length();
            }
            if (sc > bestScore) { bestScore = sc; best = e; }
        }
        return best == null ? null : Want.of((ItemStack) best[1]);
    }

    /** "ore:name", "food", or "mod:item[:meta]". */
    public static Want parse(String spec) {
        if (spec.startsWith("ore:")) { Want w = Want.ore(spec.substring(4)); return w.example.isEmpty() ? null : w; }
        if (spec.equals("food")) return Want.food();
        String[] p = spec.split(":");
        Item it = ForgeRegistries.ITEMS.getValue(new net.minecraft.util.ResourceLocation(p[0], p.length > 1 ? p[1] : p[0]));
        if (it == null || it == net.minecraft.init.Items.AIR) return null;
        int meta = p.length > 2 ? Integer.parseInt(p[2]) : 0;
        return Want.of(new ItemStack(it, 1, p.length > 2 ? meta : (it.getHasSubtypes() ? 0 : OreDictionary.WILDCARD_VALUE)));
    }
}
