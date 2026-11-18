package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.Personality;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Machines;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a bot remembers of talking and doing, and the facts it answers from. The scripted side uses all of it; the
 * local model gets it as context so its words stay true to the game.
 *
 *  - Conversation: the last few lines with each player (both sides), kept while the server runs.
 *  - Notes: a few lasting things about each player ("gave MrMcClean 16 Iron Ingot", "MrMcClean thanked me"), saved.
 *  - Diary: what it did each day (quests, deaths, trips, finds, how much it mined and crafted), saved.
 *  - Facts: how to make an item, read from the pack's real recipes, machines and block drops.
 *  - Roles: a player can give a bot a job ("you're our miner") or nudge its manner ("be quieter").
 */
public final class Talk {
    private final Bot b;
    private final Map<UUID, ArrayDeque<String>> lines = new HashMap<>();
    private final Map<UUID, LinkedList<String>> notes = new HashMap<>();
    private final ArrayDeque<long[]> diaryDays = new ArrayDeque<>(); // parallel to diaryText: {day}
    private final ArrayDeque<String> diaryText = new ArrayDeque<>();
    private long statsDay = -1;
    private final Map<String, Integer> statsAtDayStart = new HashMap<>();

    public Talk(Bot b) { this.b = b; }

    // ------------------------------------------------------------------ conversation and notes

    public void heard(EntityPlayer from, String text) { line(from.getUniqueID(), from.getName() + ": " + text); }
    public void said(EntityPlayer to, String text) { if (to != null) line(to.getUniqueID(), b.name + ": " + text); }

    private void line(UUID who, String l) {
        ArrayDeque<String> d = lines.computeIfAbsent(who, k -> new ArrayDeque<>());
        d.addLast(l.length() > 160 ? l.substring(0, 160) : l);
        while (d.size() > BotConfig.modelMemoryLines) d.pollFirst();
    }

    /** Something worth remembering about a player, newest last; the same note again just moves to the end. */
    public void note(UUID who, String text) {
        if (who == null) return;
        LinkedList<String> l = notes.computeIfAbsent(who, k -> new LinkedList<>());
        l.remove(text);
        l.addLast(text);
        while (l.size() > 6) l.removeFirst();
        if (notes.size() > 32) { Iterator<UUID> it = notes.keySet().iterator(); it.next(); it.remove(); }
    }

    /** For the model: what it remembers of this player, and the last lines between them. */
    public String context(EntityPlayer p) {
        StringBuilder s = new StringBuilder();
        UUID u = p.getUniqueID();
        int op = b.opinion.getOrDefault(u, 0);
        s.append("How you feel about ").append(p.getName()).append(": ").append(op > 30 ? "good friends" : op > 5 ? "friendly" : op < -30 ? "you dislike them" : op < -5 ? "wary" : "neutral").append(". ");
        if (u.equals(b.leader)) s.append("You're teamed up with them. ");
        String fav = b.experience.favourite(u);
        if (fav != null) { Want w = ItemNames.parse(fav); if (w != null) s.append("They often ask you for ").append(w.name()).append(". "); }
        LinkedList<String> n = notes.get(u);
        if (n != null && !n.isEmpty()) s.append("You remember: ").append(String.join("; ", n)).append(". ");
        ArrayDeque<String> l = lines.get(u);
        if (l != null && !l.isEmpty()) s.append("\nRecent chat:\n").append(String.join("\n", l));
        return s.toString();
    }

    public int remembered(UUID who) { ArrayDeque<String> l = lines.get(who); return l == null ? 0 : l.size(); }

    // ------------------------------------------------------------------ diary

    public static long day(Bot b) { return b.entity == null ? 0 : b.entity.world.getTotalWorldTime() / 24000L; }

    public void diary(String what) {
        long d = day(b);
        diaryDays.addLast(new long[]{d});
        diaryText.addLast(what);
        while (diaryText.size() > 48) { diaryText.pollFirst(); diaryDays.pollFirst(); }
    }

    /** Once a think: at a new day, remember where the counts stood. */
    public void tick() {
        long d = day(b);
        if (d == statsDay) return;
        statsDay = d;
        statsAtDayStart.clear();
        statsAtDayStart.putAll(b.stats);
    }

    /** Today's (or yesterday's) diary as plain facts. */
    public String summary(boolean yesterday) {
        long want = day(b) - (yesterday ? 1 : 0);
        List<String> l = new ArrayList<>();
        Iterator<long[]> di = diaryDays.iterator();
        for (String t : diaryText) { long d = di.next()[0]; if (d == want && !l.contains(t)) l.add(t); }
        if (!yesterday) {
            int mined = b.stats.getOrDefault("mined", 0) - statsAtDayStart.getOrDefault("mined", 0);
            int crafted = b.stats.getOrDefault("crafted", 0) - statsAtDayStart.getOrDefault("crafted", 0);
            int kills = b.stats.getOrDefault("kills", 0) - statsAtDayStart.getOrDefault("kills", 0);
            if (mined > 0) l.add("mined " + mined + " blocks");
            if (crafted > 0) l.add("crafted " + crafted + " things");
            if (kills > 0) l.add("fought off " + kills + (kills == 1 ? " monster" : " monsters"));
            if (b.task != null) l.add("right now: " + b.task.describe());
        }
        if (l.isEmpty()) return "";
        if (l.size() > 8) l = l.subList(l.size() - 8, l.size());
        return String.join(", ", l);
    }

    // ------------------------------------------------------------------ recipe facts

    /** How to get an item, in a line: its recipe (with real counts), furnace, machine, the block it drops from, or the mob. */
    public static String howTo(Want w) {
        if (w == null || w.example.isEmpty()) return null;
        ItemStack ex = w.example;
        List<IRecipe> rs = Knowledge.recipesFor.get(ex.getItem());
        IRecipe best = null;
        double bc = Double.POSITIVE_INFINITY;
        if (rs != null) for (IRecipe r : rs) {
            if (!w.test(r.getRecipeOutput())) continue;
            double c = 0;
            for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(r)) {
                if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
                double m = Double.POSITIVE_INFINITY;
                for (ItemStack s : ing.getMatchingStacks()) m = Math.min(m, Knowledge.cost(s.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(s.getItem()) : s));
                c += m;
            }
            if (c < bc) { bc = c; best = r; }
        }
        if (best != null) {
            Map<String, Integer> parts = new LinkedHashMap<>();
            for (Ingredient ing : com.mrmcclean.tekkitbots.plan.Knowledge.ingredientsOf(best)) {
                if (ing == Ingredient.EMPTY || ing.getMatchingStacks().length == 0) continue;
                parts.merge(ingredientName(ing), 1, Integer::sum);
            }
            StringBuilder s = new StringBuilder();
            for (Map.Entry<String, Integer> e : parts.entrySet()) s.append(s.length() == 0 ? "" : ", ").append(e.getValue()).append(' ').append(e.getKey());
            int out = best.getRecipeOutput().getCount();
            return "craft it from " + s + (best.canFit(2, 2) ? "" : " on a crafting table") + (out > 1 ? " (makes " + out + ")" : "");
        }
        List<ItemStack> smelt = Knowledge.smeltFrom.get(ex.getItem());
        if (smelt != null) for (ItemStack in : smelt) {
            ItemStack i = in.getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(in.getItem()) : in;
            if (w.test(FurnaceRecipes.instance().getSmeltingResult(i))) return "smelt " + name(i) + " in a furnace";
        }
        for (Machines.Recipe mr : Machines.forOutput(ex.getItem()))
            if (w.test(mr.output)) return "put " + mr.amount + " " + name(mr.inputs.get(0)) + " through a " + mr.kind.name + " (it needs power: a generator next to it)";
        List<IBlockState> src = Knowledge.sources(w);
        if (!src.isEmpty()) {
            IBlockState s = src.get(0);
            Integer dim = com.mrmcclean.tekkitbots.travel.Dimensions.homeOf(s);
            String tool = s.getBlock().getHarvestTool(s);
            int level = s.getBlock().getHarvestLevel(s);
            String with = tool == null ? "" : " with a " + (level >= 3 ? "diamond " : level == 2 ? "iron " : level == 1 ? "stone " : "") + tool;
            return "break " + blockName(s) + with + (dim == null ? "" : " (it's found in " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim) + ")");
        }
        String mob = Knowledge.huntFor.get(ex.getItem());
        if (mob != null) return "it drops from " + mob.replace("minecraft:", "").replace('_', ' ') + "s";
        return null;
    }

    private static String ingredientName(Ingredient ing) {
        ItemStack[] m = ing.getMatchingStacks();
        // "any planks" rather than the first kind of plank
        for (String ore : new String[]{"plankWood", "logWood", "stickWood", "slabWood", "stone", "cobblestone", "ingotIron", "ingotCopper", "ingotTin", "dustRedstone", "gemDiamond"}) {
            boolean all = m.length > 1;
            for (ItemStack s : m) if (!com.mrmcclean.tekkitbots.Body.hasOre(s, ore)) { all = false; break; }
            if (all) return "any " + ore.replaceAll("([A-Z])", " $1").toLowerCase(Locale.ROOT).replace("wood", "").trim();
        }
        return name(m[0].getMetadata() == OreDictionary.WILDCARD_VALUE ? new ItemStack(m[0].getItem()) : m[0]);
    }

    private static String name(ItemStack s) { try { return s.getDisplayName(); } catch (Throwable e) { return String.valueOf(s.getItem().getRegistryName()); } }
    private static String blockName(IBlockState s) { try { return new ItemStack(s.getBlock(), 1, s.getBlock().damageDropped(s)).getDisplayName(); } catch (Throwable e) { return String.valueOf(s.getBlock().getRegistryName()); } }

    private static final Pattern HOW = Pattern.compile("\\b(?:how (?:do|can|would|should|to) (?:i |you |we |one )?(?:make|craft|get|build|smelt|obtain|find)|how is|how are|what do (?:i|you|we) need (?:for|to make|to craft)|recipe for|what's the recipe for|whats the recipe for)\\s+(?:a |an |some |the )?(.+?)(?: made)?\\s*$");

    /** "how do I make a bucket?" -> the item asked about, or null. */
    public static String howToQuestion(String lower) {
        Matcher m = HOW.matcher(lower.replaceAll("[?!.]", "").trim());
        return m.find() ? m.group(1).trim() : null;
    }

    // ------------------------------------------------------------------ roles and manner

    private static final Pattern ROLE = Pattern.compile("\\b(?:you're|youre|you are|be|become|your job is|you can be|you'll be|youll be)\\s+(?:our|the|a|my|an)?\\s*(miner|lumberjack|woodcutter|builder|explorer|scout|fighter|guard|warrior|trader|merchant|technician|engineer)\\b");

    /** A job given in chat; null if the line doesn't give one. */
    private static final Pattern QUEST_WORD = Pattern.compile("\\bquest(?:s|ing|book| book)?\\b");
    private static final Pattern FOR_N = Pattern.compile("(\\d+|an?|half an?)\\s*(min|minute|minutes|mins|hour|hours|hr|hrs)\\b");
    private static final Pattern FULL_TIME = Pattern.compile("\\b(full[- ]?time|permanent(?:ly)?|for good|from now on|forever)\\b");

    /**
     * Taking it off quests or putting it back: 0 back on, minutes for a break, -1 for good. Null: not about that.
     * "stop questing", "take a 30 minute break from quests", "you're our miner full-time", "go back to questing".
     */
    public static Integer questsIn(String lower) {
        boolean quest = QUEST_WORD.matcher(lower).find();
        boolean full = FULL_TIME.matcher(lower).find();
        if (!quest) return full && ROLE.matcher(lower).find() ? -1 : null;
        if (lower.matches(".*\\b(back to|resume|start|restart|keep|carry on|continue|again|back on|turn on|on again)\\b.*")
                && !lower.matches(".*\\b(stop|no more|quit|don't|dont|off|break|pause)\\b.*")) return 0;
        if (!lower.matches(".*\\b(stop|no more|no|quit|don't|dont|off|break|pause|leave|skip|forget|without|instead of|enough)\\b.*")) return null;
        java.util.regex.Matcher m = FOR_N.matcher(lower);
        if (m.find() && !full) {
            String n = m.group(1);
            int v = n.startsWith("half") ? 30 : Character.isDigit(n.charAt(0)) ? Integer.parseInt(n) : 1;
            if (m.group(2).startsWith("h")) v = n.startsWith("half") ? 30 : v * 60;
            return Math.max(1, Math.min(v, 24 * 60));
        }
        if (!full && lower.matches(".*\\b(break|pause|for now|for a bit|for a while|a while)\\b.*")) return 20;
        return -1;
    }

    private static final Pattern JOB_ASK = Pattern.compile("\\b(your job|be your job|job from now on|in charge of|responsible for|full[- ]?time|from now on|your role|main job|take care of)\\b");

    /** A job described in other words: "can digging ores be your job from now on?" */
    static Personality.Role roleFromWork(String lower) {
        if (!JOB_ASK.matcher(lower).find()) return null;
        if (lower.matches(".*\\b(dig|digging|mine|mining|ores?|coal|iron)\\b.*")) return Personality.Role.MINER;
        if (lower.matches(".*\\b(chop|chopping|wood|trees?|logs?|lumber)\\b.*")) return Personality.Role.LUMBERJACK;
        if (lower.matches(".*\\b(build|building|houses?|walls?|base)\\b.*")) return Personality.Role.BUILDER;
        if (lower.matches(".*\\b(explore|exploring|scout|scouting|map)\\b.*")) return Personality.Role.EXPLORER;
        if (lower.matches(".*\\b(guard|guarding|protect|protecting|fight|fighting|defend|mobs)\\b.*")) return Personality.Role.FIGHTER;
        if (lower.matches(".*\\b(trade|trading|sell|selling|buy|shop)\\b.*")) return Personality.Role.TRADER;
        if (lower.matches(".*\\b(machines?|power|tech|wiring|generators?|reactor)\\b.*")) return Personality.Role.TECHNICIAN;
        return null;
    }

    public static Personality.Role roleIn(String lower) {
        Matcher m = ROLE.matcher(lower);
        if (!m.find()) return roleFromWork(lower);
        switch (m.group(1)) {
            case "miner": return Personality.Role.MINER;
            case "lumberjack": case "woodcutter": return Personality.Role.LUMBERJACK;
            case "builder": return Personality.Role.BUILDER;
            case "explorer": case "scout": return Personality.Role.EXPLORER;
            case "fighter": case "guard": case "warrior": return Personality.Role.FIGHTER;
            case "trader": case "merchant": return Personality.Role.TRADER;
            default: return Personality.Role.TECHNICIAN;
        }
    }

    /** "be quieter", "be braver"...: the trait and how far to move it, or null. */
    public static Object[] mannerIn(String lower) {
        String t = " " + lower + " ";
        if (t.matches(".*\\b(be quiet|be quieter|talk less|shut up|stop talking|less chatty)\\b.*")) return new Object[]{"chatty", -0.3f};
        if (t.matches(".*\\b(talk more|be chattier|be more talkative|be talkative|more chatty)\\b.*")) return new Object[]{"chatty", 0.3f};
        if (t.matches(".*\\b(be braver|be brave|be bolder|toughen up|don't be scared|dont be scared)\\b.*")) return new Object[]{"bravery", 0.3f};
        if (t.matches(".*\\b(be careful|be more careful|play it safe|be safer)\\b.*")) return new Object[]{"bravery", -0.3f};
        if (t.matches(".*\\b(be generous|be more generous|lower your prices|cheaper prices)\\b.*")) return new Object[]{"greed", -0.25f};
        if (t.matches(".*\\b(drive a hard bargain|raise your prices|be greedier)\\b.*")) return new Object[]{"greed", 0.25f};
        if (t.matches(".*\\b(be more helpful|help out more)\\b.*")) return new Object[]{"helping", 0.25f};
        return null;
    }

    // ------------------------------------------------------------------ lessons (what it learned the hard way)

    /** A lesson: a line, where it applies (dimension, place; Long.MIN_VALUE: anywhere), and how often it helped. */
    static final class Lesson { String text; int dim; long pos; long day; int uses; }
    private final LinkedList<Lesson> lessons = new LinkedList<>();

    public void addLesson(String text, int dim, net.minecraft.util.math.BlockPos at) {
        if (text == null || text.trim().isEmpty()) return;
        for (Lesson l : lessons) if (l.text.equalsIgnoreCase(text.trim())) { l.day = b.entity == null ? 0 : b.entity.world.getTotalWorldTime(); return; }
        Lesson l = new Lesson();
        l.text = text.trim(); l.dim = dim; l.pos = at == null ? Long.MIN_VALUE : at.toLong();
        l.day = b.entity == null ? 0 : b.entity.world.getTotalWorldTime();
        lessons.addFirst(l);
        while (lessons.size() > com.mrmcclean.tekkitbots.BotConfig.maxLessons) lessons.removeLast();
    }

    /** Rewrite a lesson in the model's words (when there is one), then keep it. */
    public void learn(String plain, int dim, net.minecraft.util.math.BlockPos at) {
        addLesson(plain, dim, at);
        if (!LocalModel.ready()) return;
        LocalModel.ask("You write one short lesson a Minecraft bot learned, as advice to itself. One sentence, no quotes.",
                "What happened: " + plain, 40, 0, null, a -> {
                    String l = LocalModel.clean(a);
                    if (l.length() > 8 && l.length() < 160) { lessons.removeIf(x -> x.text.equals(plain)); addLesson(l, dim, at); }
                }, () -> {});
    }

    /** The lessons that apply here (same dimension, within 96 blocks, or anywhere), most recent first, up to three. */
    public String lessonsFor(Bot b) {
        StringBuilder s = new StringBuilder();
        int n = 0;
        net.minecraft.util.math.BlockPos f = b.body.feet();
        for (Lesson l : lessons) {
            if (n >= 3) break;
            boolean here = l.pos == Long.MIN_VALUE || l.dim == b.dim() && net.minecraft.util.math.BlockPos.fromLong(l.pos).distanceSq(f) < 96 * 96;
            if (!here) continue;
            s.append(n == 0 ? "" : " ").append(l.text.endsWith(".") ? l.text : l.text + ".");
            l.uses++; n++;
        }
        return s.toString();
    }

    public void forgetLessons() { lessons.clear(); }
    public int lessonCount() { return lessons.size(); }

    // ------------------------------------------------------------------ how each player talks

    /** Per player (shared by all bots): their words -> what they turned out to mean. Saved in the world. */
    public static final Map<UUID, LinkedHashMap<String, String>> PHRASES = new HashMap<>();
    /** Players who asked bots not to swear around them. */
    public static final Set<UUID> noSwearing = new HashSet<>();
    static final Map<UUID, String[]> pending = new HashMap<>();   // {words not understood, time}
    static final Map<UUID, String> lastUnderstood = new HashMap<>();

    static String norm(String t) { return t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim(); }

    /** What this player means by these words, if it's been learned. */
    public static String meaning(UUID who, String text) {
        if (!com.mrmcclean.tekkitbots.BotConfig.learnPlayers) return null;
        LinkedHashMap<String, String> m = PHRASES.get(who);
        return m == null ? null : m.get(norm(text));
    }

    public static void learnPhrase(UUID who, String words, String meant) {
        String w = norm(words), mt = norm(meant);
        if (w.isEmpty() || mt.isEmpty() || w.equals(mt) || w.length() > 120) return;
        LinkedHashMap<String, String> m = PHRASES.computeIfAbsent(who, k -> new LinkedHashMap<>());
        m.remove(w);
        m.put(w, mt);
        while (m.size() > 200) m.remove(m.keySet().iterator().next());
        com.mrmcclean.tekkitbots.TekkitBots.LOG.info("Learned how a player talks: \"{}\" means \"{}\"", w, mt);
    }

    /** After a message: understood or not, learn from a rephrase that followed something not understood. */
    public static void afterHeard(UUID who, String text, boolean understood) {
        if (!com.mrmcclean.tekkitbots.BotConfig.learnPlayers) return;
        long now = System.currentTimeMillis();
        if (understood) {
            String[] p = pending.remove(who);
            if (p != null && now - Long.parseLong(p[1]) < 90000) learnPhrase(who, p[0], text);
            lastUnderstood.put(who, text);
        } else pending.put(who, new String[]{text, Long.toString(now)});
    }

    /** "no, I meant ...": the last thing it understood from this player meant this instead. */
    public static String correction(UUID who, String lower) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(no[ ,]+)?(i meant|i mean|what i meant was|not that[ ,]+i meant)\\s+(.+)$").matcher(lower.trim());
        if (!m.find()) return null;
        String last = lastUnderstood.get(who);
        String meant = m.group(3).trim();
        if (last != null) learnPhrase(who, last, meant);
        return meant;
    }

    public static void forgetPlayer(UUID who) { PHRASES.remove(who); pending.remove(who); lastUnderstood.remove(who); }

    public static NBTTagCompound writePhrases() {
        NBTTagCompound t = new NBTTagCompound();
        for (Map.Entry<UUID, LinkedHashMap<String, String>> e : PHRASES.entrySet()) {
            NBTTagCompound m = new NBTTagCompound();
            for (Map.Entry<String, String> x : e.getValue().entrySet()) m.setString(x.getKey(), x.getValue());
            t.setTag(e.getKey().toString(), m);
        }
        return t;
    }

    public static void readPhrases(NBTTagCompound t) {
        PHRASES.clear();
        for (String k : t.getKeySet()) try {
            NBTTagCompound m = t.getCompoundTag(k);
            LinkedHashMap<String, String> map = new LinkedHashMap<>();
            for (String w : m.getKeySet()) map.put(w, m.getString(w));
            PHRASES.put(UUID.fromString(k), map);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ saving

    public NBTTagCompound write() {
        NBTTagCompound t = new NBTTagCompound();
        NBTTagCompound n = new NBTTagCompound();
        for (Map.Entry<UUID, LinkedList<String>> e : notes.entrySet()) {
            NBTTagList l = new NBTTagList();
            for (String s : e.getValue()) l.appendTag(new NBTTagString(s));
            n.setTag(e.getKey().toString(), l);
        }
        t.setTag("notes", n);
        NBTTagList d = new NBTTagList();
        Iterator<long[]> di = diaryDays.iterator();
        for (String s : diaryText) { NBTTagCompound e = new NBTTagCompound(); e.setLong("day", di.next()[0]); e.setString("t", s); d.appendTag(e); }
        t.setTag("diary", d);
        NBTTagList ls = new NBTTagList();
        for (Lesson l : lessons) { NBTTagCompound e = new NBTTagCompound(); e.setString("t", l.text); e.setInteger("dim", l.dim); e.setLong("pos", l.pos); e.setLong("day", l.day); e.setInteger("uses", l.uses); ls.appendTag(e); }
        t.setTag("lessons", ls);
        return t;
    }

    public void read(NBTTagCompound t) {
        NBTTagCompound n = t.getCompoundTag("notes");
        for (String k : n.getKeySet()) {
            LinkedList<String> l = new LinkedList<>();
            NBTTagList nl = n.getTagList(k, 8);
            for (int i = 0; i < nl.tagCount(); i++) l.add(nl.getStringTagAt(i));
            try { notes.put(UUID.fromString(k), l); } catch (Exception ignored) {}
        }
        NBTTagList d = t.getTagList("diary", 10);
        for (int i = 0; i < d.tagCount(); i++) { NBTTagCompound e = d.getCompoundTagAt(i); diaryDays.addLast(new long[]{e.getLong("day")}); diaryText.addLast(e.getString("t")); }
        NBTTagList ls = t.getTagList("lessons", 10);
        for (int i = 0; i < ls.tagCount(); i++) { NBTTagCompound e = ls.getCompoundTagAt(i); Lesson l = new Lesson(); l.text = e.getString("t"); l.dim = e.getInteger("dim"); l.pos = e.getLong("pos"); l.day = e.getLong("day"); l.uses = e.getInteger("uses"); lessons.addLast(l); }
    }
}
