package com.mrmcclean.tekkitbots.trade;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.social.Chat;
import com.mrmcclean.tekkitbots.social.ItemNames;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.*;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trading with bots in chat. Prices come from ProjectE's EMC values when ProjectE is installed (Tekkit has it),
 * otherwise from how much work the bots reckon an item is. A bot adds a margin by how greedy it is and how it
 * feels about you (teammates get things at cost). Swaps happen at once from both inventories, so nobody can be
 * short-changed.
 *
 *   "trade 4 iron for 1 diamond"   you give 4 iron ingots, it gives you a diamond (if it thinks that's fair)
 *   "sell me 16 coal"              it names a price; "deal" accepts
 *   "what do you sell"             a few things it can spare, with prices
 */
public final class Trading {
    private Trading() {}

    private static final class Offer { UUID player; Want give, get; int giveN, getN, rounds; long until; }
    private static final Pattern HAGGLE = Pattern.compile("\\b(?:how about|what about|i'll give you|ill give you|i'll do|ill do|make it|i can do)\\s+(\\d+)|\\b(\\d+)\\s+then\\b|\\b(\\d+)\\s+and no more\\b");

    /** Is this player in the middle of a deal with this bot (so "how about 5" goes here)? */
    public static boolean haggling(Bot b, UUID player) { Offer o = pending.get(b.uuid); return o != null && o.player.equals(player) && b.entity != null && b.entity.world.getTotalWorldTime() < o.until; }

    /** What it can spare, as one line (the trader's pitch). */
    public static String offerLine(Bot b, EntityPlayer p) { return catalogue(b, p); }
    private static final Map<UUID, Offer> pending = new HashMap<>(); // bot -> offer to one player

    private static final Pattern TRADE = Pattern.compile("trade\\s+(\\d+|a|an|one)?\\s*(.+?)\\s+for\\s+(\\d+|a|an|one)?\\s*(.+)");
    private static final Pattern BUY = Pattern.compile("(?:sell me|buy|i'll buy|ill buy|can i buy)\\s+(\\d+|a|an|one|some)?\\s*(.+)");

    /** True if the message was about trading (and was answered). */
    public static boolean hear(Bot b, EntityPlayerMP p, String t) {
        String s = t.trim();
        if (!b.perm("trade")) { b.voice.say("I'm not allowed to trade."); return true; }
        if (s.matches(".*\\b(deal|accept|yes|sure|ok|okay)\\b.*")) {
            Offer o = pending.get(b.uuid);
            if (o != null && o.player.equals(p.getUniqueID()) && b.entity.world.getTotalWorldTime() < o.until) { execute(b, p, o); return true; }
            return false;
        }
        // haggling over a counter-offer: "how about 5", "5 then", "I'll give you 6"
        Matcher hm = HAGGLE.matcher(s);
        Offer po = pending.get(b.uuid);
        if (hm.find() && po != null && po.player.equals(p.getUniqueID()) && b.entity.world.getTotalWorldTime() < po.until) {
            int offer = n(hm.group(1) != null ? hm.group(1) : hm.group(2) != null ? hm.group(2) : hm.group(3));
            double mine = value(po.get.example) * po.getN * margin(b, p), each = Math.max(1e-6, value(po.give.example));
            // how far it will come down: greedier bots less, friends more, and less each round
            double floor = mine * (1.0 - 0.25 * (1 - b.personality.greed)) * (b.opinion.getOrDefault(p.getUniqueID(), 0) > 30 ? 0.9 : 1.0);
            po.rounds++;
            if (offer * each + 1e-6 >= floor) { po.giveN = offer; execute(b, p, po); return true; }
            if (po.rounds > 3) { pending.remove(b.uuid); b.voice.say(Chat.pick(b, "No, that's my last word. Maybe another time.", "We're too far apart. Forget it.")); return true; }
            int meet = Math.max(offer + 1, (int) Math.ceil((po.giveN + Math.ceil(floor / each)) / 2.0));
            po.giveN = meet; po.until = b.entity.world.getTotalWorldTime() + 20 * 60;
            b.voice.say(Chat.pick(b, "Meet me halfway: " + meet + " " + po.give.name() + ".", meet + " " + po.give.name() + " and it's yours.", "I can do " + meet + ", no lower.") + " Say \"deal\".");
            return true;
        }
        Matcher m = TRADE.matcher(s);
        if (m.find()) {
            int giveN = n(m.group(1)), getN = n(m.group(3));
            Want give = ItemNames.find(m.group(2)), get = ItemNames.find(m.group(4).replaceAll("\\b(please|pls)\\b", "").trim());
            if (give == null || get == null) { b.voice.say("I don't know " + (give == null ? m.group(2) : m.group(4)) + "."); return true; }
            propose(b, p, give, giveN, get, getN, true);
            return true;
        }
        m = BUY.matcher(s);
        if (m.find()) {
            Want get = ItemNames.find(m.group(2).replaceAll("\\b(please|pls|from you)\\b", "").trim());
            if (get == null) { b.voice.say("I don't know what that is."); return true; }
            int getN = n(m.group(1));
            int spare = spare(b, get);
            if (spare <= 0) { b.voice.say("I don't have any " + get.name() + " to spare."); return true; }
            getN = Math.min(getN, spare);
            Want cur = currency(p);
            double price = value(get.example) * getN * margin(b, p);
            int curN = (int) Math.ceil(price / Math.max(1, value(cur.example)));
            Offer o = new Offer();
            o.player = p.getUniqueID(); o.give = cur; o.giveN = Math.max(1, curN); o.get = get; o.getN = getN; o.until = b.entity.world.getTotalWorldTime() + 20 * 60;
            pending.put(b.uuid, o);
            b.voice.say(getN + " " + get.name() + " for " + o.giveN + " " + cur.name() + ". Say \"deal\" if that works.");
            return true;
        }
        if (s.matches(".*\\b(what do you sell|what do you have to trade|trade|sell|wares)\\b.*")) { b.voice.say(catalogue(b, p)); return true; }
        return false;
    }

    private static void propose(Bot b, EntityPlayerMP p, Want give, int giveN, Want get, int getN, boolean fromPlayer) {
        if (spare(b, get) < getN) { b.voice.say("I can't spare " + getN + " " + get.name() + "."); return; }
        if (count(p, give) < giveN) { b.voice.say("You don't have " + giveN + " " + give.name() + " on you."); return; }
        double theirs = value(give.example) * giveN, mine = value(get.example) * getN * margin(b, p);
        Offer o = new Offer();
        o.player = p.getUniqueID(); o.give = give; o.giveN = giveN; o.get = get; o.getN = getN;
        if (theirs + 1e-6 >= mine) { execute(b, p, o); return; }
        // counter-offer: how many of theirs it would want
        int want = (int) Math.ceil(mine / Math.max(1, value(give.example)));
        o.giveN = want; o.until = b.entity.world.getTotalWorldTime() + 20 * 60;
        pending.put(b.uuid, o);
        b.voice.say("Not quite. " + want + " " + give.name() + " for " + getN + " " + get.name() + "? Say \"deal\".");
    }

    private static void execute(Bot b, EntityPlayerMP p, Offer o) {
        pending.remove(b.uuid);
        if (p.getDistance(b.entity) > 8) { b.voice.say("Come closer and we'll swap."); return; }
        if (count(p, o.give) < o.giveN) { b.voice.say("You don't have " + o.giveN + " " + o.give.name() + "."); return; }
        if (b.body.count(o.get) < o.getN) { b.voice.say("Oh, I don't have that many any more."); return; }
        // both sides at once
        List<ItemStack> fromPlayer = takeFrom(p, o.give, o.giveN);
        int given = b.give(p, o.get, o.getN);
        for (ItemStack s : fromPlayer) if (!b.body.add(s) && !s.isEmpty()) b.body.drop(s);
        p.inventoryContainer.detectAndSendChanges();
        b.opinion.merge(p.getUniqueID(), 4, Integer::sum);
        b.voice.say(Chat.pick(b, "Pleasure doing business.", "Deal. Thanks!", "Done, enjoy the " + o.get.name() + "."));
        b.stats.merge("trades", 1, Integer::sum);
        b.talk.note(p.getUniqueID(), "traded them " + given + " " + o.get.name() + " for " + o.giveN + " " + o.give.name());
        b.talk.diary("traded with " + p.getName());
        com.mrmcclean.tekkitbots.Experience.nudge(b.personality, "trading", 0.01f);
    }

    /** What a bot can let go of: what it has beyond what it keeps (tools, armour, some food, what its quest needs). */
    public static int spare(Bot b, Want w) {
        int have = b.body.count(w);
        ItemStack ex = w.example;
        if (ex.getItem() instanceof ItemTool || ex.getItem() instanceof ItemSword || ex.getItem() instanceof ItemArmor) return have > 1 ? have - 1 : 0;
        int keep = b.body.isFood(ex) ? 8 : 0;
        Want need = com.mrmcclean.tekkitbots.quest.QuestBook.neededBy(b);
        if (need != null && need.test(ex)) keep += 64;
        return Math.max(0, have - keep);
    }

    private static String catalogue(Bot b, EntityPlayer p) {
        Map<String, ItemStack> kinds = new LinkedHashMap<>();
        for (ItemStack s : b.entity.inventory.mainInventory) if (!s.isEmpty()) kinds.putIfAbsent(s.getItem().getRegistryName() + ":" + s.getMetadata(), s);
        Want cur = Want.of(new ItemStack(Items.IRON_INGOT));
        List<String> lines = new ArrayList<>();
        for (ItemStack s : kinds.values()) {
            Want w = Want.of(s);
            int sp = spare(b, w);
            if (sp <= 0 || value(s) <= 0) continue;
            double each = value(s) * margin(b, p) / value(cur.example);
            lines.add(sp + " " + s.getDisplayName() + " (" + (each >= 1 ? String.format(Locale.ROOT, "%.1f", each) + " iron each" : Math.max(1, (int) Math.round(1 / each)) + " for an iron") + ")");
            if (lines.size() >= 4) break;
        }
        if (lines.isEmpty()) return "I don't have much to trade right now.";
        return "I can spare " + String.join(", ", lines) + ". Say \"sell me 4 <item>\" or \"trade 3 iron for 8 coal\".";
    }

    // ------------------------------------------------------------------ value

    private static Object emcProxy;
    private static java.lang.reflect.Method emcGet;
    private static boolean emcTried;

    /** EMC from ProjectE if it's there, else the bots' own cost estimate. */
    public static double value(ItemStack s) {
        if (s.isEmpty()) return 0;
        if (!emcTried) {
            emcTried = true;
            try {
                Class<?> api = Class.forName("moze_intel.projecte.api.ProjectEAPI");
                emcProxy = api.getMethod("getEMCProxy").invoke(null);
                emcGet = emcProxy.getClass().getMethod("getValue", ItemStack.class);
            } catch (Throwable e) { emcProxy = null; }
        }
        if (emcProxy != null) {
            try {
                Object v = emcGet.invoke(emcProxy, s);
                double d = ((Number) v).doubleValue();
                if (d > 0) return d;
            } catch (Throwable ignored) {}
        }
        double c = Knowledge.cost(s);
        return c == Double.POSITIVE_INFINITY ? 0 : c * 4; // roughly EMC-sized numbers (cobblestone 1, iron about 256)
    }

    private static double margin(Bot b, EntityPlayer p) {
        Factions f = Factions.get();
        if (f.sameSide(b.uuid, p.getUniqueID())) return 1.0;
        int op = b.opinion.getOrDefault(p.getUniqueID(), 0);
        return Math.max(1.0, 1.1 + b.personality.greed * 0.4 - op / 200.0);
    }

    /** What to ask payment in: the thing this player has most value of among the usual currencies. */
    private static Want currency(EntityPlayer p) {
        Item[] c = {Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.IRON_INGOT, Items.REDSTONE, Items.COAL};
        Want best = Want.of(new ItemStack(Items.IRON_INGOT));
        double bv = -1;
        for (Item i : c) {
            Want w = Want.of(new ItemStack(i));
            double v = count(p, w) * value(w.example);
            if (v > bv) { bv = v; best = w; }
        }
        return best;
    }

    static int count(EntityPlayer p, Want w) {
        int n = 0;
        for (ItemStack s : p.inventory.mainInventory) if (!s.isEmpty() && w.test(s)) n += s.getCount();
        return n;
    }

    static List<ItemStack> takeFrom(EntityPlayer p, Want w, int n) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < p.inventory.mainInventory.size() && n > 0; i++) {
            ItemStack s = p.inventory.mainInventory.get(i);
            if (s.isEmpty() || !w.test(s)) continue;
            int k = Math.min(n, s.getCount());
            out.add(s.splitStack(k));
            n -= k;
        }
        return out;
    }

    private static int n(String g) {
        if (g == null || g.equals("a") || g.equals("an") || g.equals("one")) return 1;
        if (g.equals("some")) return 4;
        try { return Math.max(1, Math.min(576, Integer.parseInt(g))); } catch (NumberFormatException e) { return 1; }
    }
}
