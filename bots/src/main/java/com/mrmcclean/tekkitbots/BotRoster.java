package com.mrmcclean.tekkitbots;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.*;

/**
 * Cross-version Bot Roster export and import (/bot export [name], /bot import [name]) and Through the Ages
 * chapter progress writer (~/.minecraft-through-the-ages/bot-roster.properties and chapters.properties).
 * Shares the exact portable .properties format used by Classic, Indev, Alpha, Beta, and Beta Modpack.
 */
public final class BotRoster {
    private BotRoster() {}

    public static final String ERA_NAME = "Tekkit SMP 1.12.2";
    public static final String CHAPTER_KEY = "tekkit";

    public static File ttaDir() {
        return new File(System.getProperty("user.home"), ".minecraft-through-the-ages");
    }

    public static File rosterFile() {
        return new File(ttaDir(), "bot-roster.properties");
    }

    /** Builds the Patchouli Through the Ages Chapter 5 Handbook stack (empty if Patchouli is toggled off). */
    public static ItemStack makeHandbook() {
        net.minecraft.item.Item book = net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.getValue(new net.minecraft.util.ResourceLocation("patchouli", "guide_book"));
        if (book == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(book, 1);
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        tag.setString("patchouli:book", "patchouli:through_the_ages");
        stack.setTagCompound(tag);
        return stack;
    }

    public static void recordChapter(String key, String player, int done, int total) {
        try {
            File dir = ttaDir();
            dir.mkdirs();
            File f = new File(dir, "chapters.properties");
            Properties p = loadProps(f);
            int prev = 0;
            try { prev = Integer.parseInt(p.getProperty(key + ".done", "0").trim()); } catch (Exception ignored) {}
            if (done >= prev) {
                p.setProperty(key + ".done", String.valueOf(done));
                p.setProperty(key + ".total", String.valueOf(total));
                if (player != null && !player.isEmpty()) p.setProperty(key + ".player", player);
                if (total > 0 && done >= total) p.setProperty(key + ".completed", "true");
                try (FileOutputStream out = new FileOutputStream(f)) {
                    p.store(out, "Through the Ages: cross-version chapter progression");
                }
            }
        } catch (Throwable ignored) {}
    }

    public static String exportBots(String filterName, String ownerName) {
        List<Bot> picked = new ArrayList<>();
        for (Bot b : BotManager.INSTANCE.all()) {
            if (filterName != null && !b.name.equalsIgnoreCase(filterName)) continue;
            picked.add(b);
        }
        if (picked.isEmpty()) return filterName == null ? "No bots in this world to export." : "No bot named " + filterName + " found.";

        File f = rosterFile();
        Map<String, Map<String, String>> entries = readEntries(loadProps(f));
        for (Bot b : picked) {
            String key = b.name.toLowerCase(Locale.ROOT);
            Map<String, String> row = entries.computeIfAbsent(key, k -> new LinkedHashMap<>());
            row.put("name", b.name);
            row.put("owner", ownerName == null ? "" : ownerName);
            row.put("archetype", archetypeOf(b.personality.role));
            row.put("origin", ERA_NAME);
            String keepsake = pickKeepsake(b);
            if (!keepsake.isEmpty()) row.put("keepsake", keepsake);
            String diary = recentDiary(b);
            if (!diary.isEmpty()) row.put("diary", diary);
            row.put("chapters", mergeChapter(row.getOrDefault("chapters", ""), ERA_NAME));
            long worldDays = b.entity != null && b.entity.world != null ? Math.max(1L, (b.entity.world.getWorldTime() / 24000L) + 1L) : 1L;
            row.put("stats", "days=" + worldDays + ",role=" + b.personality.role.name().toLowerCase(Locale.ROOT));
        }
        if (!writeEntries(f, entries)) return "Could not write roster file: " + f.getAbsolutePath();
        return "Exported " + picked.size() + " bot" + (picked.size() == 1 ? "" : "s") + " to " + f.getName() + " (Through the Ages roster).";
    }

    public static String importBots(EntityPlayerMP sender, String filterName) {
        File f = rosterFile();
        if (!f.isFile()) return "No bot roster found yet (" + f.getAbsolutePath() + "). Use /bot export in another version first.";
        Map<String, Map<String, String>> entries = readEntries(loadProps(f));
        if (entries.isEmpty()) return "The bot roster file is empty.";

        BlockPos at = sender != null ? new BlockPos(sender.getPositionVector()) : null;
        int imported = 0;
        StringBuilder names = new StringBuilder();
        for (Map<String, String> row : entries.values()) {
            String name = row.getOrDefault("name", "").trim();
            if (name.isEmpty()) continue;
            if (filterName != null && !name.equalsIgnoreCase(filterName)) continue;
            if (BotManager.INSTANCE.byName(name) != null) continue;
            if (BotManager.INSTANCE.all().size() >= BotConfig.maxBots) break;

            Bot b = BotManager.INSTANCE.spawn(name, at);
            if (b == null) continue;
            String arch = row.getOrDefault("archetype", "");
            b.personality.role = roleFromArchetype(arch);
            if (sender != null) b.leader = sender.getUniqueID();
            String origin = row.getOrDefault("origin", "another age");
            String keepsake = row.getOrDefault("keepsake", "");
            ItemStack ks = resolveKeepsake(keepsake);
            if (ks != null && b.entity != null) b.entity.inventory.addItemStackToInventory(ks);
            String diary = row.getOrDefault("diary", "");
            if (!diary.isEmpty()) {
                for (String note : diary.split("\\|")) {
                    String trimmed = note.trim();
                    if (!trimmed.isEmpty()) b.talk.diary(trimmed);
                }
            }
            b.talk.diary("arrived from " + origin);
            String ksText = ks == null ? "" : " Still got my " + keepsake.replace('_', ' ') + ".";
            String chaptersVisited = row.getOrDefault("chapters", "");
            String chText = chaptersVisited.contains(",") ? " Been through: " + chaptersVisited + "." : "";
            String who = sender == null ? "" : ", " + sender.getName();
            b.say("Made it here from " + origin + who + "!" + ksText + chText);
            imported++;
            if (names.length() > 0) names.append(", ");
            names.append(name);
        }
        if (imported == 0) {
            return filterName != null ? "Could not import " + filterName + " (already here, not in roster, or maxBots reached)."
                    : "No new bots to import (already here or maxBots reached).";
        }
        return "Imported " + imported + " bot" + (imported == 1 ? "" : "s") + ": " + names + ".";
    }

    private static String archetypeOf(Personality.Role r) {
        if (r == null) return "explorer";
        switch (r) {
            case BUILDER: return "architect";
            case MINER: return "miner";
            case LUMBERJACK: case TRADER: return "farmer";
            case TECHNICIAN: return "tinkerer";
            default: return "explorer";
        }
    }

    private static Personality.Role roleFromArchetype(String arch) {
        if (arch == null) return Personality.Role.GENERALIST;
        switch (arch.toLowerCase(Locale.ROOT)) {
            case "architect": return Personality.Role.BUILDER;
            case "miner": return Personality.Role.MINER;
            case "farmer": return Personality.Role.TRADER;
            case "tinkerer": return Personality.Role.TECHNICIAN;
            case "explorer": return Personality.Role.EXPLORER;
            default: return Personality.Role.GENERALIST;
        }
    }

    private static Item itemFor(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "diamond_pickaxe": return Items.DIAMOND_PICKAXE;
            case "diamond_sword": return Items.DIAMOND_SWORD;
            case "diamond": return Items.DIAMOND;
            case "golden_apple": return Items.GOLDEN_APPLE;
            case "gold_ingot": return Items.GOLD_INGOT;
            case "iron_pickaxe": return Items.IRON_PICKAXE;
            case "iron_sword": return Items.IRON_SWORD;
            case "iron_ingot": return Items.IRON_INGOT;
            case "compass": return Items.COMPASS;
            case "clock": return Items.CLOCK;
            case "bow": return Items.BOW;
            case "bread": return Items.BREAD;
            case "stone_pickaxe": return Items.STONE_PICKAXE;
            case "torch": return Item.getItemFromBlock(Blocks.TORCH);
            case "wooden_pickaxe": return Items.WOODEN_PICKAXE;
            case "gold_block": return Item.getItemFromBlock(Blocks.GOLD_BLOCK);
            case "obsidian": return Item.getItemFromBlock(Blocks.OBSIDIAN);
            case "wood": return Item.getItemFromBlock(Blocks.LOG);
            case "cobblestone": return Item.getItemFromBlock(Blocks.COBBLESTONE);
            default: return null;
        }
    }

    private static final String[] KEEPSAKE_ORDER = {
            "diamond_pickaxe", "diamond_sword", "diamond", "golden_apple", "gold_ingot",
            "iron_pickaxe", "iron_sword", "iron_ingot", "compass", "clock",
            "bow", "bread", "stone_pickaxe", "torch", "wooden_pickaxe"
    };

    private static String pickKeepsake(Bot b) {
        if (b.entity != null) {
            for (String k : KEEPSAKE_ORDER) {
                Item target = itemFor(k);
                if (target == null) continue;
                for (ItemStack s : b.entity.inventory.mainInventory) {
                    if (!s.isEmpty() && s.getItem() == target) return k;
                }
            }
        }
        return "wooden_pickaxe";
    }

    private static ItemStack resolveKeepsake(String keepsake) {
        if (keepsake != null && !keepsake.isEmpty()) {
            Item it = itemFor(keepsake);
            if (it != null) return new ItemStack(it, 1);
            if (keepsake.contains("trophy")) return new ItemStack(Items.GOLDEN_APPLE, 1);
        }
        return new ItemStack(Items.WOODEN_PICKAXE, 1);
    }

    private static String recentDiary(Bot b) {
        if (b.outcomes == null || b.outcomes.isEmpty()) return "";
        int from = Math.max(0, b.outcomes.size() - 3);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < b.outcomes.size(); i++) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(b.outcomes.get(i).replace('\n', ' '));
        }
        return sb.toString();
    }

    private static String mergeChapter(String prev, String era) {
        Set<String> set = new LinkedHashSet<>();
        for (String s : prev.split(",")) if (!s.trim().isEmpty()) set.add(s.trim());
        set.add(era);
        return String.join(", ", set);
    }

    private static Properties loadProps(File f) {
        Properties pr = new Properties();
        if (f.isFile()) try (FileInputStream in = new FileInputStream(f)) { pr.load(in); } catch (Exception ignored) {}
        return pr;
    }

    private static Map<String, Map<String, String>> readEntries(Properties pr) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        int count = 0;
        try { count = Integer.parseInt(pr.getProperty("count", "0").trim()); } catch (Exception ignored) {}
        for (int i = 0; i < count; i++) {
            String pre = "bot." + i + ".";
            String name = pr.getProperty(pre + "name", "").trim();
            if (name.isEmpty()) continue;
            Map<String, String> row = new LinkedHashMap<>();
            for (String k : new String[]{"name", "owner", "archetype", "origin", "keepsake", "diary", "chapters", "stats"}) {
                String v = pr.getProperty(pre + k);
                if (v != null) row.put(k, v);
            }
            out.put(name.toLowerCase(Locale.ROOT), row);
        }
        return out;
    }

    private static boolean writeEntries(File f, Map<String, Map<String, String>> entries) {
        Properties pr = new Properties();
        pr.setProperty("count", String.valueOf(entries.size()));
        int i = 0;
        for (Map<String, String> row : entries.values()) {
            String pre = "bot." + i + ".";
            for (Map.Entry<String, String> e : row.entrySet()) pr.setProperty(pre + e.getKey(), e.getValue());
            i++;
        }
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            pr.store(out, "Through the Ages: portable cross-version bot roster (/bot export, /bot import)");
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
