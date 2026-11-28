package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.act.Boss;

import com.mrmcclean.tekkitbots.*;
import com.mrmcclean.tekkitbots.act.Basic;
import com.mrmcclean.tekkitbots.act.Home;
import com.mrmcclean.tekkitbots.act.Task;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.trade.Trading;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.event.ServerChatEvent;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talking: bots say things in chat like players do, hear players near them (or anyone who says their name), and
 * understand plain requests ("follow me", "bring me 16 iron", "join my team", "trade 4 iron for a diamond").
 * Anything else goes to the local model, if there is one, or gets a short scripted answer.
 */
public final class Chat {
    private Chat() {}

    // ------------------------------------------------------------------ saying

    public static void say(Bot b, String msg) { say(b, msg, true); }

    /**
     * A bot speaks. With proximity chat for bots (the default) only players and bots within botChatRadius hear it.
     * Other bots in range hear it as they'd hear a player (hearable: false for answers to another bot, so two bots
     * don't talk to each other forever).
     */
    public static void say(Bot b, String msg, boolean hearable) { say(b, msg, hearable, null); }

    /** As above; replyTo (the player it's answering) hears it however far away they are. */
    public static void say(Bot b, String msg, boolean hearable, EntityPlayer replyTo) {
        if (b.entity == null || msg == null || msg.isEmpty()) return;
        msg = LocalModel.tame(msg, b);
        if (msg == null) return;
        // botChat: replies (the default: within 20 s of a player speaking to it, or about an order it's carrying out), all, off
        boolean reply = replyTo != null || b.entity.world.getTotalWorldTime() < b.replyUntil || b.task instanceof Bot.OrderTask;
        if (BotConfig.botChat.equals("off") || BotConfig.botChat.equals("replies") && !reply) {
            TekkitBots.LOG.info("(quiet) <{}> {}", b.name, msg);
            b.lastLine = msg;
            return;
        }
        ITextComponent line = new TextComponentTranslation("chat.type.text", b.entity.getDisplayName(), msg);
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return;
        int r = BotConfig.botProximity ? BotConfig.botChatRadius : -1;
        for (EntityPlayerMP p : s.getPlayerList().getPlayers()) {
            if (BotManager.INSTANCE.isBot(p)) continue;
            if (r > 0 && p != replyTo && (p.dimension != b.entity.dimension || p.getDistance(b.entity) > r)) continue;
            p.sendMessage(line);
        }
        TekkitBots.LOG.info("<{}> {}", b.name, msg);
        b.stats.merge("said", 1, Integer::sum);
        b.lastLine = msg;
        if (!hearable || !BotConfig.botsTalkToBots) return;
        for (Bot o : new ArrayList<>(BotManager.INSTANCE.all())) {
            if (o == b || o.entity == null || o.entity.dimension != b.entity.dimension) continue;
            if (r > 0 && o.entity.getDistance(b.entity) > r) continue;
            botHeard(o, b, msg);
        }
    }

    /** Set while a bot answers another bot: what it says then doesn't go back to bots. */
    static boolean answeringBot;

    /**
     * One bot hears another. It acts on requests, orders and questions that name it (or "everyone"), answers
     * them, and ignores small talk, so bots cooperate without chattering at each other.
     */
    static void botHeard(Bot listener, Bot speaker, String msg) {
        String low = msg.toLowerCase(Locale.ROOT);
        boolean named = mentions(low, listener.name.toLowerCase(Locale.ROOT));
        boolean everyone = low.matches(".*\\b(everyone|everybody|anyone|anybody|guys|team)\\b.*");
        if (!named && !everyone) return;
        // only teammates (or those it likes) take orders; anyone may ask a question
        boolean question = msg.trim().endsWith("?");
        String text = msg.replaceAll("(?i)\\b" + Pattern.quote(listener.name) + "\\b[,:]?", " ").trim();
        if (everyone && !named) {
            // "anyone have 3 iron spare?": answer only with the goods, if it has them and the asker is a teammate
            Matcher m = Pattern.compile("(\\d+)\\s+(.+?)\\s+(?:spare|if)").matcher(low);
            if (m.find() && Factions.get().sameSide(listener.uuid, speaker.uuid)) {
                Want w = ItemNames.find(m.group(2));
                int n = number(m.group(1));
                if (w != null && com.mrmcclean.tekkitbots.trade.Trading.spare(listener, w) >= n && listener.orders.isEmpty()) {
                    Bot.Order o = new Bot.Order(Bot.Order.Kind.GIVE, speaker.uuid); o.want = w; o.count = n;
                    order(listener, o);
                    answeringBot = true;
                    try { listener.voice.say(pick(listener, "I've got some, " + speaker.name + ". Coming.", "Here, " + speaker.name + ", I'll bring them.")); }
                    finally { answeringBot = false; }
                }
            }
            return;
        }
        boolean friend = Factions.get().sameSide(listener.uuid, speaker.uuid) || listener.opinion.getOrDefault(speaker.uuid, 0) >= 10;
        if (!friend && !question) return;
        answeringBot = true;
        try { hear(listener, speaker.entity, text, false); } // never "didn't get that" to a bot
        finally { answeringBot = false; }
    }

    /** To everyone, or with proximity chat only to players close enough. */
    public static void deliver(EntityPlayerMP from, ITextComponent line) {
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return;
        for (EntityPlayerMP p : s.getPlayerList().getPlayers()) {
            if (BotManager.INSTANCE.isBot(p)) continue;
            if (BotConfig.proximityChat && (p.dimension != from.dimension || p.getDistance(from) > BotConfig.proximityRadius)) continue;
            p.sendMessage(line);
        }
    }

    // ------------------------------------------------------------------ hearing

    /** A real player said something. */
    public static void onChat(ServerChatEvent e) {
        EntityPlayerMP from = e.getPlayer();
        if (from == null || BotManager.INSTANCE.isBot(from)) return;
        if (BotConfig.proximityChat) {
            e.setCanceled(true);
            deliver(from, e.getComponent());
            from.sendMessage(e.getComponent());
        }
        route(from, e.getMessage());
    }

    /** Who hears a player's line, and each of them hears it. */
    public static void route(EntityPlayerMP from, String msg) {
        // who's being talked to: named bots, or everyone nearby
        List<Bot> near = new ArrayList<>(), named = new ArrayList<>();
        String low = msg.toLowerCase(Locale.ROOT);
        for (Bot b : BotManager.INSTANCE.all()) {
            if (b.entity == null) continue;
            String bn = b.name.toLowerCase(Locale.ROOT);
            // "get wood for Cody" talks to someone else about Cody
            boolean onlyAsRecipient = Pattern.compile("\\b(for|to|with|from)\\s+" + Pattern.quote(bn) + "\\b").matcher(low).find()
                    && !Pattern.compile("(^|[,.!?]\\s*)" + Pattern.quote(bn) + "\\b").matcher(low).find();
            if (mentions(low, bn) && !onlyAsRecipient) named.add(b);
            else if (b.entity.dimension == from.dimension && b.entity.getDistance(from) <= BotConfig.hearingRadius) near.add(b);
        }
        // "2 farm wood", "the other 2 go mining": that many of the bots in earshot
        Matcher g = GROUP.matcher(low.trim());
        if (named.isEmpty() && g.matches() && near.size() > 0) {
            boolean other = g.group(1) != null;
            int n = number(g.group(2));
            near.sort(Comparator.comparingDouble(b -> b.entity.getDistance(from)));
            long now = BotManager.INSTANCE.ticks;
            List<Bot> pick = new ArrayList<>();
            for (Bot b : near) if (pick.size() < n && (!other || now - b.lastGroupOrder > 20 * 60)) pick.add(b);
            for (Bot b : near) if (pick.size() < n && !pick.contains(b)) pick.add(b);
            for (Bot b : pick) { b.lastGroupOrder = now; hear(b, from, g.group(3), true); }
            return;
        }
        boolean everyone = low.matches(".*\\b(everyone|everybody|all of you|bots|guys|team|y'all|yall|you all|you guys)\\b.*");
        List<Bot> to = !named.isEmpty() ? named : everyone ? near : near.size() == 1 ? near : nearest(near, from);
        boolean direct = !named.isEmpty() || near.size() == 1;
        for (Bot b : to) {
            String text = msg;
            for (Bot x : named) text = text.replaceAll("(?i)(?<!for |to |with |from )\\b" + Pattern.quote(x.name) + "\\b[,:]?", " ");
            hear(b, from, text.trim(), direct || everyone);
        }
    }

    private static final Pattern GROUP = Pattern.compile("(?:the\\s+)?(other\\s+)?(\\d+|one|two|three|four|five)\\s+(?:of you\\s+|of yall\\s+|people\\s+|guys\\s+|bots\\s+)?(?:should\\s+|can\\s+|go\\s+and\\s+)?((?:go|farm|chop|cut|get|gather|collect|mine|dig|build|explore|guard|follow|hunt|fetch|bring|grab|find|make|craft|smelt|stay|come)\\b.*)");

    private static List<Bot> nearest(List<Bot> l, EntityPlayer p) {
        Bot best = null;
        double bd = Double.MAX_VALUE;
        for (Bot b : l) { double d = b.entity.getDistance(p); if (d < bd) { bd = d; best = b; } }
        // with several around and nobody named, only the nearest answers (and only if it's clearly a request)
        return best == null ? Collections.emptyList() : Collections.singletonList(best);
    }

    private static boolean mentions(String text, String name) { return Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(text).find(); }

    /** True while running an action the model chose (so an action it words oddly doesn't go back to the model). */
    static boolean fromModel;

    private static final Pattern NUM_ITEM = Pattern.compile("(\\d+|a lot of|lots of|a bunch of|plenty of|loads of|a stack of|a few|a|an|some|more|one|two|three|four|five|six|eight|ten|sixteen)\\s+(.+)");
    /** Words around an item name that aren't part of it ("get some wood guys", "a lot of wood for Cody"). */
    private static final Pattern FILLER = Pattern.compile("\\b(guys|everyone|everybody|all of you|you all|y'all|yall|folks|team|bots|please|pls|plz|thanks|now|right now|asap|real quick|quickly|for me|to me|for us|me|too|as well)\\b");

    /** One bot hears one message. */
    public static void hear(Bot b, EntityPlayerMP from, String text, boolean addressed) {
        EntityPlayer was = b.voice.to;
        if (addressed && b.entity != null) b.replyUntil = b.entity.world.getTotalWorldTime() + 20 * 20; // what it says next is a reply
        try { hearInner(b, from, text, addressed); } finally { b.voice.to = was; }
    }

    /** Set when a message falls through to "didn't get that" (for learning how players talk). */
    private static boolean fellThrough;

    private static void hearInner(Bot b, EntityPlayerMP from, String text, boolean addressed) {
        // how this player talks: "no, I meant ...", words learned from earlier rephrasings, "forget how I talk"
        String lowerRaw = text.toLowerCase(Locale.ROOT);
        if (!fromModel && lowerRaw.matches(".*\\b(forget how i talk|forget my words|forget what i taught you)\\b.*")) {
            Talk.forgetPlayer(from.getUniqueID()); b.voice.to = from; b.voice.say("Okay, I've forgotten your shorthand."); return;
        }
        if (!fromModel) {
            String corrected = Talk.correction(from.getUniqueID(), lowerRaw);
            if (corrected != null) text = corrected;
            else { String meant = Talk.meaning(from.getUniqueID(), text); if (meant != null) text = meant; }
        }
        fellThrough = false;
        // several things at once: "get some iron, then make a bucket and bring it to me" -> each in turn
        java.util.List<String> parts = steps(text);
        if (parts.size() > 1 && !fromModel) {
            for (String part : parts) hearParsed(b, from, part, addressed);
            if (!fromModel && addressed) Talk.afterHeard(from.getUniqueID(), text, !fellThrough);
            return;
        }
        hearParsed(b, from, text, addressed);
        if (!fromModel && addressed) Talk.afterHeard(from.getUniqueID(), text, !fellThrough);
    }

    private static final java.util.regex.Pattern STEP_SPLIT = java.util.regex.Pattern.compile("\\s*(?:,\\s*and then|,\\s*then|\\band then\\b|\\bthen\\b|;|\\bafter that\\b)\\s*", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern AND_VERB = java.util.regex.Pattern.compile("\\s*(?:,\\s*|\\s+)and\\s+(?=(?:bring|get|go|come|follow|stay|make|craft|smelt|build|mine|chop|farm|give|explore|protect|guard|set|put|store|sleep)\\b)", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern IT = java.util.regex.Pattern.compile("\\b(it|them|that|those)\\b");

    /** A request in steps, split where it says "then", ";" or "and" before a new verb; "it" in a step means the last thing named. */
    static java.util.List<String> steps(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String lastThing = null;
        for (String a : STEP_SPLIT.split(text.trim()))
            for (String p : AND_VERB.split(a)) {
                p = p.trim();
                if (p.isEmpty()) continue;
                Want w = ItemNames.find(p.replaceAll("^(bring me|bring|get me|get|make me|make|craft|go get|give me|smelt|mine|chop)\\s+", "").replaceAll("^(some|a|an|the|\\d+)\\s+", ""));
                if (w != null) lastThing = w.name();
                else if (lastThing != null && IT.matcher(p.toLowerCase(Locale.ROOT)).find()) p = IT.matcher(p).replaceFirst(lastThing);
                out.add(p);
            }
        return out;
    }

    private static void hearParsed(Bot b, EntityPlayerMP from, String text, boolean addressed) {
        String t = " " + text.toLowerCase(Locale.ROOT).replaceAll("[?!.,]", " ").replaceAll("\\s+", " ") + " ";
        UUID who = from.getUniqueID();
        Voice v = b.voice;
        int op = b.opinion.getOrDefault(who, 0);
        if (!fromModel) b.talk.heard(from, text);
        v.to = from;

        // "why isn't my machine working?" (diag.MachineDoctor, off unless BotConfig.machineDoctor)
        if (com.mrmcclean.tekkitbots.BotConfig.machineDoctor && com.mrmcclean.tekkitbots.diag.MachineDoctor.asked(t.trim())) {
            String ans = com.mrmcclean.tekkitbots.diag.MachineDoctor.answer(b, from);
            b.lastLine = ans;
            v.say(ans);
            return;
        }

        // quests: off for a while, off for good, back on
        Integer qo = Talk.questsIn(t);
        if (qo != null) {
            b.setQuestsOff(qo);
            if (qo == 0) v.say(pick(b, "Back to the quests.", "Okay, questing again.", "Right, back on the quest book."));
            else if (qo < 0) {
                com.mrmcclean.tekkitbots.Personality.Role r2 = Talk.roleIn(t);
                if (r2 != null) { b.personality.role = r2; b.roleGiven = true; }
                String job = b.roleGiven ? "the " + b.personality.role.name().toLowerCase(Locale.ROOT) + " full-time" : "whatever you need";
                b.talk.diary(from.getName() + " took me off quests");
                v.say(pick(b, "Okay, no more quests. I'll do " + job + ".", "Quests are off. " + (b.roleGiven ? "Full-time " + b.personality.role.name().toLowerCase(Locale.ROOT) + " it is." : "Just tell me what to do.")));
            } else v.say(pick(b, "Okay, a " + qo + " minute break from quests.", "Sure, no quests for " + qo + " minutes."));
            if (qo != 0 && b.task != null && b.task.priority == 50) { b.task.stop(b); b.task = null; b.nav.stop(); }
            return;
        }
        if (has(t, "are you questing", "are you on quests", "quest status", "what are your quests")) { v.say("I'm " + b.questState() + "."); return; }
        if (has(t, "no swearing", "don't swear", "dont swear", "stop swearing", "no cursing", "watch your language")) { Talk.noSwearing.add(who); v.say(pick(b, "Sorry, I'll keep it clean.", "Okay, no swearing around you.")); return; }
        if (has(t, "you can swear", "swearing is fine", "i don't mind swearing", "i dont mind swearing")) { Talk.noSwearing.remove(who); v.say(pick(b, "Ha, alright.", "Noted.")); return; }
        // standing chores: "haul ore home", "keep mining", "keep chopping wood"; "stop the chores"
        if (has(t, "stop the chore", "stop your chore", "no more chores", "stop hauling", "stop that chore", "forget the chores", "forget my routines")) { b.chores.clear(); v.say(pick(b, "Okay, no more chores.", "Chores stopped.")); return; }
        if (b.offeredStock != null && who.equals(b.offeredStockTo) && has(t, "keep me stocked", "keep some ready", "stock me up", "yes keep", "keep it stocked")) {
            b.chores.put("stock|" + b.offeredStock + "|" + who, 16);
            b.talk.diary("keeping " + b.offeredStock + " ready for " + from.getName());
            b.offeredStock = null;
            v.say(pick(b, "Will do. I'll keep a stack ready.", "Sure, I'll keep some on hand for you.")); return;
        }
        if (has(t, "haul ore", "haul the ore", "bring ore home", "bring the ore home", "bring ores home", "put the ore in the chest", "keep the chest stocked", "haul ores", "haul it home")) {
            b.chores.put("haul", 1); v.say(b.memory.place("chest", b.dim()) == null ? "Sure, once I know where my chest is." : pick(b, "Will do: ore goes in the chest.", "I'll keep hauling it home.")); return;
        }
        if (has(t, "keep mining", "mine all day", "keep digging")) { b.chores.put("mine", 1); v.say(pick(b, "I'll keep at it.", "Mining it is, until you say stop.")); return; }
        if (has(t, "keep chopping", "keep cutting wood", "keep getting wood")) { b.chores.put("wood", 1); v.say(pick(b, "I'll keep the wood coming.", "Lumber duty, got it.")); return; }
        // diplomacy: a bot's team and yours
        if (has(t, "accept the alliance", "accept alliance", "we accept", "alliance accepted", "let's be allies", "lets be allies", "ally with us")) {
            com.mrmcclean.tekkitbots.faction.Factions fs = Factions.get();
            com.mrmcclean.tekkitbots.faction.Factions.Faction mine = fs.of(b.uuid), theirs = fs.of(who);
            if (mine == null || theirs == null || mine == theirs) { v.say("We'd both need a team for that."); return; }
            if (op < 0) { v.say("After everything? No."); return; }
            mine.allies.add(theirs.name.toLowerCase(Locale.ROOT)); fs.markDirty();
            v.say(theirs.allies.contains(mine.name.toLowerCase(Locale.ROOT)) ? "Allies, then. " + mine.name + " and " + theirs.name + "." : "We'll ally " + theirs.name + ". Your leader needs to /f ally " + mine.name + " too.");
            b.talk.diary(mine.name + " allied with " + theirs.name);
            return;
        }
        if (has(t, "leave it", "forget your stuff", "forget your things", "leave your stuff", "don't go back", "dont go back")) {
            if (b.lastDeath != null || b.task instanceof com.mrmcclean.tekkitbots.act.Recover) {
                b.lastDeath = null;
                if (b.task instanceof com.mrmcclean.tekkitbots.act.Recover) { b.task.stop(b); b.task = null; }
                v.say(pick(b, "Okay, I'll leave it.", "Fine, it's gone.")); return;
            }
        }
        if (has(t, "go get your stuff", "get your stuff", "get your things", "go get your things", "get your gear back")) {
            v.say(b.lastDeath != null ? pick(b, "On it.", "Going now.") : "I've got everything already."); return;
        }
        if (has(t, "get unstuck", "you're stuck", "youre stuck", "unstuck", "are you stuck", "you are stuck")) {
            if (b.task != null) b.task.stop(b);
            b.setTask(new com.mrmcclean.tekkitbots.act.Unstuck(), 96);
            v.say(pick(b, "Trying to get out.", "Hang on, working my way out.")); return;
        }
        // optional bot towns: start, stop, status, and switching town jobs in plain chat
        if (has(t, "town status", "how is the town", "how's the town", "hows the town", "what's the town doing", "whats the town doing", "check the town")) {
            if (!BotConfig.towns) { v.say("Bot towns are off. Use /bot town on first."); return; }
            v.say(com.mrmcclean.tekkitbots.town.Town.get().summary(b.entity.world)); return;
        }
        if (has(t, "start a town", "found a town", "build a town", "make a town", "start the town", "start a village", "found a village", "build a village")) {
            if (!BotConfig.towns) { v.say("Bot towns are off. Run /bot town on first."); return; }
            List<Bot> members = new ArrayList<>();
            for (Bot o : BotManager.INSTANCE.all()) if (o.entity != null && o.dim() == from.dimension) members.add(o);
            if (members.isEmpty()) { v.say("There aren't any bots here to found a town with."); return; }
            com.mrmcclean.tekkitbots.town.Town tw = com.mrmcclean.tekkitbots.town.Town.get();
            tw.found(from.world, from.world.getTopSolidOrLiquidBlock(new BlockPos(from)), members);
            v.say(tw.summary(from.world)); return;
        }
        if (has(t, "stop the town", "stop town", "end the town", "disband the town", "leave the town", "stop the village")) {
            com.mrmcclean.tekkitbots.town.Town tw = com.mrmcclean.tekkitbots.town.Town.get();
            if (!tw.active) { v.say("We don't have an active town right now."); return; }
            tw.active = false; tw.stopped = true; tw.markDirty();
            for (Bot o : BotManager.INSTANCE.all()) if (o.task != null && o.task.priority == 55) { o.task.stop(o); o.task = null; }
            v.say("Okay, we'll stop working on the town (its buildings stay)."); return;
        }
        if (t.contains("town ") || com.mrmcclean.tekkitbots.town.Town.of(b) != null && has(t, "be the town", "be our town", "switch to ", "town job")) {
            for (com.mrmcclean.tekkitbots.town.Town.Job tj : com.mrmcclean.tekkitbots.town.Town.Job.values()) {
                String w = tj.word();
                if (has(t, "town " + w, "town's " + w, "towns " + w, "switch to " + w, "be the " + w)) {
                    if (!BotConfig.towns) { v.say("Bot towns are off. Run /bot town on first."); return; }
                    com.mrmcclean.tekkitbots.town.Town tw = com.mrmcclean.tekkitbots.town.Town.get();
                    if (!tw.active) { v.say("There's no town yet. Say \"start a town\" or /bot town start."); return; }
                    tw.jobs.put(b.name.toLowerCase(Locale.ROOT), tj); tw.markDirty();
                    if (b.task != null && b.task.priority == 55) { b.task.stop(b); b.task = null; }
                    v.say("Got it, I'm the town's " + w + " now."); return;
                }
            }
        }
        if (has(t, "skip that", "skip this", "skip it", "cancel that", "cancel this", "cancel your task", "drop that", "drop it and", "do something else", "forget that quest", "skip that quest", "skip this quest")) {
            String q = b.focusQuest;
            if (b.task != null) { b.task.stop(b); b.task = null; }
            b.nav.stop();
            if (q != null) com.mrmcclean.tekkitbots.quest.QuestBook.skip(b, q, 15);
            v.say(pick(b, "Okay, dropping that.", "Fine, something else then.", "Skipping it for now.")); return;
        }
        if (has(t, "stop", "cancel", "never mind", "nevermind", "do your own thing", "you're free", "youre free", "dismissed", "stop following")) {
            b.orders.clear(); b.stayAt = null;
            if (b.task != null) { b.task.stop(b); b.task = null; }
            if (has(t, "stop following", "do your own thing", "free", "dismissed")) b.leader = null;
            v.reply(from, "ok"); return;
        }
        if (has(t, "follow me", "come with me", "follow")) { order(b, new Bot.Order(Bot.Order.Kind.FOLLOW, who)); b.leader = who; v.reply(from, "follow"); return; }
        if (has(t, "stay here", "wait here", " stay ", " wait ", "hold position")) { b.stayAt = b.body.feet(); order(b, new Bot.Order(Bot.Order.Kind.STAY, who)); v.reply(from, "stay"); return; }
        if (has(t, "come here", "come to me", "over here", "get over here", " come ")) { order(b, new Bot.Order(Bot.Order.Kind.COME, who)); v.reply(from, "come"); return; }
        if (has(t, "go home", "head home")) { order(b, new Bot.Order(Bot.Order.Kind.HOME, who)); v.reply(from, b.home() == null ? "nohome" : "ok"); return; }
        if (has(t, "protect me", "guard me", "defend me", "cover me", "watch my back", "keep me safe", "be my bodyguard", "protect us")) {
            order(b, new Bot.Order(Bot.Order.Kind.FOLLOW, who)); b.leader = who; v.say(pick(b, "I've got your back.", "Sticking close. Nothing gets past me.", "On guard.")); return;
        }
        // jobs said as things to go and do: "go mining", "farm wood", "chop some trees"
        if (has(t, "go mining", "start mining", "go mine", "go dig", "go digging", "mine some ore", "dig for ore")) {
            Bot.Order o = new Bot.Order(Bot.Order.Kind.OBTAIN, who); o.want = Want.of(net.minecraft.init.Items.COAL); o.count = b.body.count(o.want) + 16; o.deliver = false;
            order(b, o); v.say(pick(b, "Heading down to mine.", "Off to the mines.", "I'll go dig some ore.")); return;
        }
        if (has(t, "farm wood", "chop wood", "cut wood", "chop trees", "chop some trees", "cut trees", "cut down trees", "lumberjack", "get wood", "gather wood", "collect wood", "harvest wood", "chop some wood", "cut some wood", "punch trees", "punch some trees")) {
            Bot.Order o = new Bot.Order(Bot.Order.Kind.OBTAIN, recipient(b, t, from)); o.want = Want.ore("logWood"); o.count = amount(t, 16); o.deliver = true;
            order(b, o); v.reply(from, "obtain", o.count + " wood"); return;
        }
        if (has(t, "help me", " help ", "save me", "i'm being attacked", "im being attacked")) { order(b, new Bot.Order(Bot.Order.Kind.HELP, who)); v.reply(from, "help"); return; }
        if (has(t, "build a base", "set up a base", "make a base", "set up a workshop", "build a workshop", "set up your machines")) { order(b, new Bot.Order(Bot.Order.Kind.BASE, who)); v.reply(from, "ok"); return; }
        if (has(t, "build", "construct", "put up") && (t.contains("castle") || t.contains("tower") || t.contains(" wall") || t.contains(" fort") || t.contains("house"))) {
            String w = t.contains("castle") || t.contains(" fort") ? "castle" : t.contains("tower") ? "tower" : t.contains(" wall") ? "wall" : "house";
            Bot.Order o = new Bot.Order(Bot.Order.Kind.PLAN, who);
            o.plan = com.mrmcclean.tekkitbots.plan.Blueprint.of(w, amount(t, 9));
            int f = net.minecraft.util.math.MathHelper.floor(from.rotationYaw * 4.0F / 360.0F + 0.5D) & 3;
            int[] c = com.mrmcclean.tekkitbots.plan.Blueprint.place(new int[]{-(o.plan.width / 2), 0, 2, 0}, net.minecraft.util.math.MathHelper.floor(from.posX), net.minecraft.util.math.MathHelper.floor(from.posY + 0.01), net.minecraft.util.math.MathHelper.floor(from.posZ), f);
            o.at = new BlockPos(c[0], c[1], c[2]); o.facing = f;
            order(b, o); v.say("Building a " + o.plan.name + " in front of you. I'll get the stone and wood it needs."); return;
        }
        if (has(t, "stop farming", "leave the farm")) { order(b, new Bot.Order(Bot.Order.Kind.FOLLOW, who)); v.say("I'll leave the farm be."); return; }
        if (has(t, "farm here", "start a farm", "make a farm", "plant wheat", "plant crops", "grow wheat", "grow food", "tend the farm", "harvest the wheat", "be a farmer", "go farm", "do some farming")) {
            Bot.Order o = new Bot.Order(Bot.Order.Kind.FARM, who); o.at = new BlockPos(from);
            order(b, o); v.say("I'll farm the 9 by 9 around here: till it, plant wheat and harvest it when it's ripe."); return;
        }
        if (has(t, "build a house", "build a home", "build a shelter", "build a hut", "make a house", "build yourself")) { order(b, new Bot.Order(Bot.Order.Kind.BUILD, who)); v.reply(from, "ok"); return; }
        if (has(t, " explore", "go exploring", "scout")) { order(b, new Bot.Order(Bot.Order.Kind.EXPLORE, who)); v.reply(from, "ok"); return; }
        if (has(t, "go to bed", "go to sleep", " sleep ")) { order(b, new Bot.Order(Bot.Order.Kind.SLEEP, who)); v.reply(from, "ok"); return; }
        if (has(t, "set home here", "this is home", "live here", "make this your home", "your home is here")) {
            if (com.mrmcclean.tekkitbots.faction.Protection.claimAllows(b.uuid, from.dimension, new BlockPos(from))) { b.setHome(new BlockPos(from)); v.reply(from, "home"); }
            else v.reply(from, "claimed");
            return;
        }
        if (has(t, "join my team", "join my faction", "team up", "join me", "be on my team", "want to team", "join us")) { teamUp(b, from, op); return; }
        if (has(t, "leave my team", "leave the team", "leave my faction", "you're fired", "youre fired")) {
            Factions.get().leave(b.uuid); b.leader = null; v.reply(from, "leave"); return;
        }
        if (Trading.haggling(b, who) || has(t, "trade", " sell ", " buy ", "what do you sell", "deal", "accept")) { if (Trading.hear(b, from, t)) return; }
        // a job, or a change of manner
        com.mrmcclean.tekkitbots.Personality.Role role = Talk.roleIn(t);
        if (role != null) {
            b.personality.role = role;
            b.roleGiven = true;
            String job = role.name().toLowerCase(Locale.ROOT);
            b.talk.note(who, "made me the team's " + job);
            b.talk.diary(from.getName() + " made me the team's " + job);
            v.say(pick(b, "Okay, I'm the " + job + ".", "Team " + job + ", got it.", "Sure, I'll be the " + job + "."));
            return;
        }
        Object[] manner = Talk.mannerIn(t);
        if (manner != null) {
            com.mrmcclean.tekkitbots.Experience.nudge(b.personality, (String) manner[0], (Float) manner[1]);
            v.say(pick(b, "Okay, I'll try.", "Noted.", "Fair enough."));
            return;
        }
        // questions the game itself can answer
        if (has(t, "what did you do today", "how was your day", "what have you been up to", "what have you been doing", "what did you get done", "what did you do yesterday", "how was yesterday")) {
            boolean yesterday = has(t, "yesterday");
            String facts = b.talk.summary(yesterday);
            if (facts.isEmpty()) { v.say(yesterday ? "Not much, that I remember." : "Not much yet today."); return; }
            // the model's wording must keep the first thing done (else the plain list): it wandered off into chat about nothing
            ModelChat.phrase(b, from, text, (yesterday ? "Yesterday you: " : "Today you: ") + facts, (yesterday ? "Yesterday I " : "Today I ") + facts + ".", facts.split("[,;]")[0]);
            return;
        }
        String about = Talk.howToQuestion(t.trim());
        if (about != null) {
            Want w = ItemNames.find(about.replaceAll("\\b(please|pls|plz)\\b", "").trim());
            String how = w == null ? null : Talk.howTo(w);
            if (w == null) { v.say("I don't know what \"" + about + "\" is."); return; }
            if (how == null) { v.say("I don't know a way to get " + w.name() + "."); return; }
            ModelChat.phrase(b, from, text, "How to get " + w.name() + " in this pack: " + how + ".", "For " + w.name() + ", " + how + ".", w.name());
            return;
        }
        if (has(t, "what should i do next", "what's my next quest", "whats my next quest", "what do i do next", "what should i work on", "my next quest", "what next", "what now", "next step", "whats next", "what's next")) {
            if (!com.mrmcclean.tekkitbots.BotConfig.progressionGuide) { v.say("The progression guide is off (/bot guide on)."); return; }
            String next = QuestBook.nextLine(from);
            if (next == null) { v.say("You've done every quest I know about!"); return; }
            ModelChat.phrase(b, from, text, "The player's next quest: " + next, "Your next quest: " + next + ".", next.substring(1, Math.max(1, next.indexOf('"', 1))));
            return;
        }
        if (has(t, "working on", "what are you up to", "what are you all doing", "what are yall doing")) { v.say(statusLine(b)); return; }
        if (has(t, "what are you doing", "whats up", "what's up", "status", "what you doing", "you doing")) { v.say(statusLine(b)); return; }
        if (has(t, "what do you have", "inventory", "what have you got", "whatcha got")) { v.say(inventoryLine(b)); return; }
        if (has(t, " quest", "progress", "what are you working on")) { v.say(QuestBook.summary(b.entity)); return; }
        if (has(t, "where are you", "where r u", "your location", "coords")) { BlockPos p = b.body.feet(); v.say("I'm at " + p.getX() + " " + p.getY() + " " + p.getZ() + "."); return; }

        // "give me 3 iron", "bring me 16 logs", "get 20 cobble", "mine 10 coal", "craft a bucket"
        Matcher m = Pattern.compile("\\b(give me|can i have|could i have|i need|i want|bring me|fetch me|get me|grab me|find me|make me|craft me|go get|get|grab|find|mine|collect|gather|chop|craft|make|smelt|bring|fetch)\\s+(.*)").matcher(t.trim());
        if (m.find()) {
            String verb = m.group(1), rest = m.group(2).trim();
            int n = 1;
            Matcher nm = NUM_ITEM.matcher(rest);
            if (nm.matches()) { n = number(nm.group(1)); rest = nm.group(2); }
            UUID forWho = recipient(b, rest, from);
            rest = rest.replaceAll("\\bfor\\s+\\w+\\s*$", " ");
            rest = FILLER.matcher(rest).replaceAll(" ").replaceAll("\\s+", " ").trim();
            Matcher nm2 = NUM_ITEM.matcher(rest);
            if (n == 1 && nm2.matches()) { n = number(nm2.group(1)); rest = nm2.group(2).trim(); }
            Want w = ItemNames.find(rest);
            if (w == null) { v.reply(from, "unknownItem", rest); return; }
            boolean give = verb.equals("give me") || verb.startsWith("can i") || verb.startsWith("could i") || verb.startsWith("i need") || verb.startsWith("i want");
            // a player asking means they want it (bots asking each other keep it, unless they say "me")
            boolean deliver = give || verb.contains("me") || verb.startsWith("bring") || verb.startsWith("fetch") || !forWho.equals(who)
                    || !BotManager.INSTANCE.isBot(from) && !t.contains("for yourself") && !t.contains("keep it");
            if (op < -40) { v.reply(from, "refuse"); return; }
            if (give && b.body.count(w) > 0) {
                Bot.Order o = new Bot.Order(Bot.Order.Kind.GIVE, who); o.want = w; o.count = Math.min(n, b.body.count(w));
                order(b, o);
                v.reply(from, "give", o.count + " " + w.name());
                return;
            }
            if (!w.example.isEmpty() && !BotManager.INSTANCE.isBot(from)) {
                String spec = w.example.getItem().getRegistryName() + ":" + w.example.getMetadata();
                b.experience.wasAsked(who, spec);
                // learned chores: the third time a player asks for the same thing, offer to keep some ready
                if (com.mrmcclean.tekkitbots.BotConfig.learnChores && spec.equals(b.experience.favourite(who)) && !b.chores.containsKey("stock|" + spec + "|" + who) && !spec.equals(b.offeredStock)) {
                    b.offeredStock = spec; b.offeredStockTo = who;
                    say(b, "You keep asking me for " + w.name() + ". Want me to keep some ready for you? Say \"keep me stocked\".", true, from);
                }
            }
            Bot.Order o = new Bot.Order(Bot.Order.Kind.OBTAIN, forWho); o.want = w; o.count = n; o.deliver = deliver;
            order(b, o);
            v.reply(from, "obtain", n + " " + w.name());
            return;
        }
        if (has(t, " hi ", " hello ", " hey ", " yo ", "good morning", "howdy", "sup ")) { b.opinion.merge(who, 1, Integer::sum); v.reply(from, "hi"); return; }
        if (has(t, "thanks", "thank you", " ty ", " thx ", "good job", "well done", "nice work", "good bot")) {
            b.opinion.merge(who, 3, Integer::sum);
            b.talk.note(who, "thanked me");
            com.mrmcclean.tekkitbots.Experience.nudge(b.personality, "helping", 0.01f);
            v.reply(from, "thanks"); return;
        }
        if (has(t, "bad bot", "stop that", "quit it", "you're useless", "youre useless")) {
            b.opinion.merge(who, -2, Integer::sum);
            com.mrmcclean.tekkitbots.Experience.nudge(b.personality, "chatty", -0.03f);
            v.say(pick(b, "Sorry.", "Okay, okay.", "Noted."));
            return;
        }

        // anything else: the local model if there is one, else a short scripted answer when spoken to directly
        fellThrough = true;
        if (LocalModel.ready() && !fromModel) { ModelChat.reply(b, from, text, addressed); return; }
        if (fromModel) return;
        if (addressed) v.reply(from, "unknown");
    }

    /** A casual line to someone nearby: the model's words when there is one, else a scripted one. */
    public static void smallTalk(Bot b, EntityPlayer to) {
        boolean night = !b.entity.world.isDaytime();
        String doing = b.task == null ? "taking it easy" : b.task.describe();
        String plain = pick(b, night ? "Long night, huh?" : "Nice day for it.", "I've been " + doing + ".", "How's it going, " + to.getName() + "?",
                b.entity.world.isRaining() ? "This rain, honestly." : "Seen anything good lately?", "Don't fall in any lava.");
        if (!ModelChat.narrate(b, "you're making small talk with " + to.getName() + " (you've been " + doing + (night ? ", it's night" : "") + "). Say one short casual line to them.", plain)) say(b, plain);
    }

    private static void teamUp(Bot b, EntityPlayerMP from, int op) {
        Factions fs = Factions.get();
        if (op < -20) { b.voice.reply(from, "refuse"); return; }
        Factions.Faction f = fs.of(from.getUniqueID());
        if (f == null) {
            String name = from.getName() + "s";
            if (fs.named(name) != null) name = from.getName() + "Team";
            f = fs.create(name, from.getUniqueID());
            if (f == null) { b.voice.say("I couldn't make a team."); return; }
            from.sendMessage(new TextComponentString("§7Made the faction " + f.name + " (/f info). " + b.name + " joined it."));
        }
        fs.join(f, b.uuid);
        b.leader = from.getUniqueID();
        b.opinion.merge(from.getUniqueID(), 10, Integer::sum);
        b.talk.note(from.getUniqueID(), "we're on the same team (" + f.name + ")");
        b.talk.diary("joined " + from.getName() + "'s team");
        b.voice.reply(from, "team", f.name);
    }

    public static void order(Bot b, Bot.Order o) {
        // a new kind of standing order replaces the old one (follow then stay), errands queue up
        if (o.kind == Bot.Order.Kind.FOLLOW || o.kind == Bot.Order.Kind.STAY || o.kind == Bot.Order.Kind.COME || o.kind == Bot.Order.Kind.HELP) {
            b.orders.removeIf(x -> x.kind == Bot.Order.Kind.FOLLOW || x.kind == Bot.Order.Kind.STAY || x.kind == Bot.Order.Kind.HELP);
            b.orders.addFirst(o);
        } else b.orders.addLast(o);
        if (o.kind != Bot.Order.Kind.STAY) b.stayAt = null;
        if (b.task != null && b.task.priority < 90) { b.task.stop(b); b.task = null; }
    }

    /** "for Cody": who it's for (a player or bot by name), else whoever asked. */
    static UUID recipient(Bot b, String t, EntityPlayerMP from) {
        Matcher m = Pattern.compile("\\bfor\\s+(\\w+)").matcher(t);
        while (m.find()) {
            String n = m.group(1);
            if (n.equals("me") || n.equals("us") || n.equals("yourself")) continue;
            Bot o = BotManager.INSTANCE.byName(n);
            if (o != null && o.entity != null) return o.uuid;
            EntityPlayerMP p = BotManager.INSTANCE.server().getPlayerList().getPlayerByUsername(n);
            if (p != null) return p.getUniqueID();
        }
        return from.getUniqueID();
    }

    private static int amount(String t, int dflt) {
        Matcher m = Pattern.compile("\\b(\\d+)\\b").matcher(t);
        if (m.find()) return number(m.group(1));
        if (t.matches(".*\\b(a lot|lots|a bunch|plenty|loads)\\b.*")) return 32;
        return dflt;
    }

    static boolean has(String text, String... any) {
        for (String a : any) if (text.contains(a)) return true;
        return false;
    }

    static int number(String w) {
        switch (w) {
            case "a": case "an": case "one": return 1;
            case "two": return 2; case "three": return 3; case "four": return 4; case "five": return 5; case "six": return 6;
            case "eight": return 8; case "ten": return 10; case "sixteen": return 16; case "a stack of": return 64;
            case "a few": return 4;
            case "some": case "more": return 16;
            case "a lot of": case "lots of": case "a bunch of": case "plenty of": case "loads of": return 32;
            default: try { return Math.max(1, Math.min(576, Integer.parseInt(w))); } catch (NumberFormatException e) { return 1; }
        }
    }

    public static String statusLine(Bot b) {
        StringBuilder s = new StringBuilder();
        s.append(b.task == null ? "Not much right now." : "I'm " + b.task.describe() + ".");
        String q = QuestBook.currentFor(b.entity);
        if (q != null) s.append(" Working on the quest \"").append(q).append("\".");
        if (!b.lastProblem.isEmpty() && b.rand.nextBoolean()) s.append(" Last snag: ").append(b.lastProblem).append('.');
        return s.toString();
    }

    public static String inventoryLine(Bot b) {
        Map<String, Integer> c = new LinkedHashMap<>();
        for (ItemStack s : b.entity.inventory.mainInventory) if (!s.isEmpty()) c.merge(s.getDisplayName(), s.getCount(), Integer::sum);
        if (c.isEmpty()) return "Nothing, my pockets are empty.";
        List<Map.Entry<String, Integer>> l = new ArrayList<>(c.entrySet());
        l.sort((x, y) -> y.getValue() - x.getValue());
        StringBuilder s = new StringBuilder("I've got ");
        for (int i = 0; i < Math.min(8, l.size()); i++) { if (i > 0) s.append(", "); s.append(l.get(i).getValue()).append(' ').append(l.get(i).getKey()); }
        if (l.size() > 8) s.append(" and a few other things");
        return s.append('.').toString();
    }

    // ------------------------------------------------------------------ teams

    /** A teammate's request this bot can fill from what it has spare: take it to them. */
    public static Task teamHelp(Bot b) {
        Factions fs = Factions.get();
        Factions.Faction f = fs.of(b.uuid);
        if (f == null || f.board.isEmpty()) return null;
        for (Iterator<String> it = f.board.iterator(); it.hasNext(); ) {
            String[] p = it.next().split("\\|");
            if (p.length < 3) { it.remove(); continue; }
            UUID who;
            try { who = UUID.fromString(p[2]); } catch (Exception e) { it.remove(); continue; }
            if (who.equals(b.uuid)) continue;
            Want w = ItemNames.parse(p[0]);
            if (w == null) { it.remove(); continue; }
            int n = Integer.parseInt(p[1]);
            if (b.body.count(w) < n + 2) continue;
            EntityPlayer to = b.entity.world.getPlayerEntityByUUID(who);
            if (to == null || to.getDistance(b.entity) > 160) continue;
            it.remove();
            fs.markDirty();
            b.say(pick(b, "On my way with " + n + " " + w.name() + ", " + to.getName() + ".", "I've got " + w.name() + ", " + to.getName() + ". Coming.", to.getName() + ", bringing you " + n + " " + w.name() + "."));
            return new Home.Deliver(who, w, n, w.name());
        }
        return null;
    }

    /** Posts a request for teammates (players see it with /f board; bots fill it if they can). */
    public static void ask(Bot b, Want w, int n) {
        Factions fs = Factions.get();
        Factions.Faction f = fs.of(b.uuid);
        if (f == null || w.example.isEmpty()) return;
        String spec = w.example.getItem().getRegistryName() + ":" + w.example.getMetadata();
        for (String s : f.board) if (s.startsWith(spec + "|") && s.endsWith(b.uuid.toString())) return;
        f.board.add(spec + "|" + n + "|" + b.uuid);
        while (f.board.size() > 20) f.board.remove(0);
        fs.markDirty();
        // a teammate bot in earshot that has it: ask it by name; otherwise ask around
        for (Bot o : BotManager.INSTANCE.all()) {
            if (o == b || o.entity == null || !fs.sameSide(o.uuid, b.uuid) || o.entity.dimension != b.entity.dimension) continue;
            if (o.entity.getDistance(b.entity) > BotConfig.botChatRadius) continue;
            if (com.mrmcclean.tekkitbots.trade.Trading.spare(o, w) >= n) { b.say(o.name + ", can you give me " + n + " " + w.name() + "?"); return; }
        }
        b.say(pick(b, "Anyone have " + n + " " + w.name() + " spare?", "If anyone has " + n + " " + w.name() + " spare, I could use it.", "Anyone have " + n + " " + w.name() + " spare? I'm stuck."));
    }

    /** When the inventory is nearly full: junk out, the rest into its chest at home if it has one. */
    public static Task stashOrDrop(Bot b) {
        for (int i = 0; i < b.entity.inventory.mainInventory.size(); i++) {
            ItemStack s = b.entity.inventory.mainInventory.get(i);
            if (!s.isEmpty() && b.isJunk(s)) { b.body.drop(s.copy()); b.entity.inventory.mainInventory.set(i, ItemStack.EMPTY); }
        }
        if (b.body.freeSlots() >= 4) return null;
        BlockPos chest = b.memory.place("chest", b.dim());
        if (chest == null) return null;
        return new com.mrmcclean.tekkitbots.act.Store(chest);
    }

    public static String pick(Bot b, String... options) { return options[b.rand.nextInt(options.length)]; }

    // ------------------------------------------------------------------ the voice

    /** What a bot says and when: replies, things that happen to it, and the odd remark, at a person's pace. */
    public static final class Voice {
        final Bot b;
        /** Who the bot is answering (for its memory of the conversation). */
        EntityPlayer to;
        private final ArrayDeque<Object[]> queue = new ArrayDeque<>(); // {when (tick), text}
        private final Map<String, Long> lastSaid = new HashMap<>();
        public Voice(Bot b) { this.b = b; }

        public void say(String text) { if (to != null) b.talk.said(to, text); later(text, 15 + b.rand.nextInt(25)); }

        public int queued() { return queue.size(); }
        public void dropAfter(int n) { while (queue.size() > n) queue.pollLast(); }

        void later(String text, int delay) { queue.addLast(new Object[]{BotManager.INSTANCE.ticks + delay, text, !answeringBot, to}); }

        public void tick(long now) {
            while (!queue.isEmpty() && (long) queue.peekFirst()[0] <= now) { Object[] q = queue.pollFirst(); Chat.say(b, (String) q[1], (Boolean) q[2], (EntityPlayer) q[3]); }
            // now and then, a remark
            if (BotConfig.chattiness > 0 && now % 1200 == (b.uuid.hashCode() & 1023) && b.rand.nextInt(100) < BotConfig.chattiness * b.personality.chatty) idle();
        }

        private boolean cooled(String key, long ticks) {
            long now = BotManager.INSTANCE.ticks;
            Long l = lastSaid.get(key);
            if (l != null && now - l < ticks) return false;
            lastSaid.put(key, now);
            return true;
        }

        public void maybe(String key, float chance) { if (b.rand.nextFloat() < chance * BotConfig.chattiness / 50f) event(key, ""); }

        public void reply(EntityPlayer to, String kind) { reply(to, kind, ""); }

        public void reply(EntityPlayer to, String kind, String what) {
            String n = to.getName();
            String s;
            switch (kind) {
                case "ok": s = pick(b, "Okay.", "Sure.", "Alright, " + n + ".", "Got it."); break;
                case "follow": s = pick(b, "Right behind you.", "Lead the way, " + n + ".", "Following.", "Okay, I'll stick with you."); break;
                case "stay": s = pick(b, "I'll wait here.", "Staying put.", "Okay, I'll hold here."); break;
                case "come": s = pick(b, "Coming!", "On my way.", "Be right there."); break;
                case "help": s = pick(b, "Hang on, I'm coming!", "Coming to help!", "I've got your back."); break;
                case "home": s = pick(b, "Nice spot. I'll live here.", "Home it is."); break;
                case "nohome": s = "I don't have a home yet, but I'll head back to where I started."; break;
                case "claimed": s = "That's someone else's land, I can't live there."; break;
                case "team": s = pick(b, "Count me in. Team " + what + "!", "Sure, I'm with you, " + n + ".", "Happy to team up."); break;
                case "leave": s = pick(b, "Okay, I'll go my own way.", "Fair enough. See you around."); break;
                case "refuse": s = pick(b, "After what you did? No.", "I'd rather not.", "Not for you."); break;
                case "give": s = pick(b, "Sure, here's " + what + ".", "Take " + what + ".", "Here you go."); break;
                case "obtain": s = pick(b, "I'll get " + what + ".", "Okay, " + what + " coming up.", "On it: " + what + "."); break;
                case "unknownItem": s = "I don't know what \"" + what + "\" is."; break;
                case "hi": s = pick(b, "Hi " + n + "!", "Hey " + n + ".", "Hello!", "Oh hey, " + n + "."); break;
                case "thanks": s = pick(b, "No problem.", "Anytime.", "You're welcome."); break;
                default:
                    if (!cooled("unknown", 600)) return;
                    s = pick(b, "Sorry, didn't get that. Try \"follow me\", \"bring me 16 iron\" or \"join my team\".", "Not sure what you mean. I understand things like \"come here\" or \"get 20 cobblestone\".");
            }
            if (b.personality.chatty > 0.75f && kind.equals("obtain") && b.rand.nextBoolean()) s += " Shouldn't take long.";
            say(s);
        }

        public void orderDone(Bot.Order o) {
            if (o.kind == Bot.Order.Kind.OBTAIN && !o.deliver) say(pick(b, "Got the " + o.want.name() + ".", "Done, I have " + o.count + " " + o.want.name() + "."));
            else if (o.kind == Bot.Order.Kind.COME) say(pick(b, "Here.", "I'm here.", "What's up?"));
            else if (o.kind == Bot.Order.Kind.BASE) say(pick(b, "The base is set up.", "Base is ready: bed, chest, table, furnace and my machines."));
            else if (o.kind == Bot.Order.Kind.BUILD) say(pick(b, "The hut's done.", "Built a little shelter."));
        }

        public void orderFailed(Bot.Order o, String why) {
            say(pick(b, "Sorry, I couldn't " + o.describe() + ": " + why + ".", "I had to give up on " + o.describe() + " (" + why + ")."));
            if (o.kind == Bot.Order.Kind.OBTAIN && o.want != null) Chat.ask(b, o.want, o.count);
        }

        /** A filler while the server's model is busy with someone else. */
        public void thinking(EntityPlayer to) {
            if (cooled("thinking", 1200)) say(pick(b, "Hmm, one sec.", "Let me think...", "Hang on, " + to.getName() + "."));
        }

        public void event(String key, String what) {
            if (b.personality.chatty < 0.15f && !key.equals("respawn")) return;
            String line = null, desc = null;
            String w = what.toLowerCase();
            switch (key) {
                case "fight": if (cooled("fight", 400)) line = pick(b, "A " + w + "! Get it!", "Watch out, " + w + ".", "I'll handle this " + w + "."); break;
                case "recover": if (cooled("recover", 600)) line = pick(b, "I'm going back for my things.", "Right, my stuff. Back to where I died.", "Off to get my gear back."); break;
                case "flee": if (cooled("flee", 400)) line = pick(b, "Nope, I'm out of here!", "Too hurt, falling back!", "Run!"); break;
                case "shelter": if (cooled("shelter", 6000)) { line = pick(b, "Getting dark. Building a shelter.", "Night's coming, I'm putting up a hut."); desc = "night is coming and you're building a hut to sleep in"; } break;
                case "respawn": line = pick(b, "Ouch. I'll go get my stuff.", "Well, that went badly.", "Back again."); desc = "you just died and came back at spawn" + (what.isEmpty() ? "" : " (" + what + ")"); break;
                case "hurtByPlayer": if (cooled("hurt", 200)) line = pick(b, "Hey! Stop that, " + what + ".", "Ow! What was that for?", what + ", quit it."); break;
                case "quest": if (cooled("quest", 200)) { line = pick(b, "Done: " + what + ".", "Finished \"" + what + "\".", "Another one done: " + what + "."); desc = "you just finished the quest \"" + what + "\""; } break;
                case "found": if (cooled("found" + what, 2400)) { line = pick(b, "Found " + what + "!", "Oh nice, " + what + "."); desc = "you just found " + what; b.talk.diary("found " + what); } break;
                case "boss": if (cooled("boss", 1200)) { line = pick(b, "It's the " + what + "! Everyone on it!", "Boss fight! " + what + "!", "Here comes the " + what + ". Stay together."); desc = "a boss, the " + what + ", just turned up and you're going to fight it with your team"; } break;
                case "bossAvoid": if (cooled("bossAvoid", 1200)) line = pick(b, "That's the " + what + ". I'm not taking that on " + (Boss.never() ? "at all" : Boss.solo() ? "without better gear" : "without a group") + ".", "Nope, " + what + ". Backing off."); break;
                case "smelting": if (cooled("smelting", 2400)) line = pick(b, "Waiting on the furnace.", "Smelting stuff. Exciting."); break;
                case "arrived": if (cooled("arrived" + what, 1200)) { line = pick(b, "Made it to " + what + ".", "So this is " + what + ".", "Here we are: " + what + "."); desc = "you just arrived in " + what + " through a portal"; } break;
                case "lowHealth": if (cooled("lowHealth", 1200)) { line = pick(b, "I'm in bad shape.", "Need to patch myself up.", "That hurt a lot."); desc = "you're badly hurt, only a few hearts left"; } break;
                default: break;
            }
            if (line == null) return;
            // the model can put it in the bot's own words (when it's on, someone's listening, and not too often)
            if (desc != null && ModelChat.narrate(b, desc, line, key.equals("found") || key.equals("quest") || key.equals("boss") || key.equals("arrived") ? what : "")) return;
            say(line);
        }

        private void idle() {
            if (!cooled("idle", 2400)) return;
            String q = QuestBook.currentFor(b.entity);
            List<String> lines = new ArrayList<>(Arrays.asList("Anyone need anything?", "Nice day for mining.", "I should build something bigger.", "Has anyone seen any diamonds?"));
            if (q != null) lines.add("Working on \"" + q + "\".");
            if (b.task != null) lines.add("Just " + b.task.describe() + ".");
            if (b.entity.world.isRaining()) lines.add("This rain...");
            if (!b.entity.world.isDaytime()) lines.add("Stay safe out there tonight.");
            say(lines.get(b.rand.nextInt(lines.size())));
        }
    }
}
