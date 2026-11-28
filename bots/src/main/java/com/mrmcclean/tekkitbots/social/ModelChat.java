package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.Locale;

/**
 * Chat through the local model: the bot's name, personality and situation go in, one short line of chat comes
 * out, plus an ACTION line naming one of the things the scripted side can do (follow, bring 16 iron...). The
 * action runs through the same parser as typed requests, so the model can't make a bot do anything a player
 * couldn't ask for directly.
 */
public final class ModelChat {
    private ModelChat() {}

    /**
     * The same for every bot, so the model server can keep it worked out between requests (on a Raspberry Pi that's
     * most of the time a reply takes); who the bot is goes with each question instead.
     */
    static final String SHARED_SYSTEM = "You play a character in a Minecraft 1.12.2 Tekkit modpack world (IndustrialCraft 2 Classic, BuildCraft, "
            + "Galacticraft, Thaumcraft, ProjectE, Twilight Forest, Aether and more). You talk in the game's chat like a friendly human player: "
            + "one short casual sentence, at most 20 words, no emojis, no quotation marks, never say you are an AI. "
            + "Talk to the player, never to yourself or about yourself in the third person, and don't make up coordinates. "
            + "If the player's message points back at the recent chat (it, that, the stuff), answer about what was said there, using what you are doing and carrying. "
            + "Then on a new line write ACTION: and exactly one of: none, follow, stay, come, home, explore, build, sleep, team, unstuck, "
            + "town start, town stop, town status, town job <builder|farmer|miner|guard|trader>, "
            + "bring <count> <item>, get <count> <item>, give <count> <item>. Choose none for small talk and questions; only pick an action when the player clearly asks you to do it.";

    static void reply(Bot b, EntityPlayerMP from, String text, boolean addressed) {
        boolean botAsking = com.mrmcclean.tekkitbots.BotManager.INSTANCE.isBot(from);
        boolean server = LocalModel.onServer();
        if (server && botAsking && !com.mrmcclean.tekkitbots.BotConfig.serverLlmBotToBot) {
            // the server's model is for players; bots answer each other from the script
            if (addressed) b.voice.reply(from, "unknown");
            return;
        }
        String system = SHARED_SYSTEM;
        String inv = Chat.inventoryLine(b);
        String q = QuestBook.currentFor(b.entity);
        com.mrmcclean.tekkitbots.town.Town town = com.mrmcclean.tekkitbots.town.Town.of(b);
        String townCtx = "";
        if (town != null) {
            com.mrmcclean.tekkitbots.town.Town.Job tj = town.jobOf(b);
            townCtx = "Town job: " + (tj == null ? "none" : tj.word()) + " (" + town.summary(b.entity.world) + "). ";
        }
        String ctx = "You are " + b.name + ". Personality: " + b.personality.describe() + ". "
                + "Right now you are " + (b.task == null ? "idle" : b.task.describe()) + ". " + (q == null ? "" : "Your current quest: " + q + ". ") + townCtx
                + "Health " + (int) b.entity.getHealth() + "/20. It is " + (b.entity.world.isDaytime() ? "day" : "night") + ". " + inv
                + (com.mrmcclean.tekkitbots.BotConfig.modelMemory ? "\n" + b.talk.context(from) : "")
                + "\n" + from.getName() + " says: " + text;
        int priority = botAsking ? 1 : addressed ? 3 : 2;
        if (server && addressed && !botAsking && com.mrmcclean.tekkitbots.BotConfig.serverLlmThinkingNotice && LocalModel.waiting() > 0) b.voice.thinking(from);
        LocalModel.ask(system, ctx, 80, priority, from.getUniqueID(), answer -> {
          boolean was = Chat.answeringBot;
          Chat.answeringBot = botAsking; // a bot's answer to a bot isn't heard by bots again
          try {
            String[] sa = parse(answer, b.name);
            String say = sa[0], action = sa[1];
            if (!say.isEmpty()) sayTo(b, from, say);
            if (!action.isEmpty() && !action.equals("none") && plausible(action, text)) {
                String cmd = action;
                if (action.equals("follow")) cmd = "follow me";
                else if (action.equals("come")) cmd = "come here";
                else if (action.equals("stay")) cmd = "stay here";
                else if (action.equals("home")) cmd = "go home";
                else if (action.equals("build")) cmd = "build a shelter";
                else if (action.equals("sleep")) cmd = "go to sleep";
                else if (action.equals("team")) cmd = "join my team";
                else if (action.equals("unstuck")) cmd = "get unstuck";
                else if (action.equals("town start")) cmd = "start a town";
                else if (action.equals("town stop")) cmd = "stop the town";
                else if (action.equals("town status")) cmd = "town status";
                else if (action.startsWith("town job ")) cmd = "town " + action.substring(9);
                else if (action.startsWith("bring ")) cmd = "bring me " + action.substring(6);
                else if (action.startsWith("give ")) cmd = "give me " + action.substring(5);
                else if (action.startsWith("role ")) cmd = "you're our " + action.substring(5);
                Chat.fromModel = true;
                final String run = cmd;
                try { quiet(b, () -> Chat.hear(b, from, run, true)); } finally { Chat.fromModel = false; }
            }
          } finally { Chat.answeringBot = was; }
        }, () -> { if (addressed && !botAsking) b.voice.reply(from, "unknown"); });
    }

    /** The model's answer as {the line to say, the action ("none" if there isn't one)}. */
    public static String[] parse(String answer, String botName) {
        if (answer == null) return new String[]{"", "none"};
        String say = answer, action = "none";
        int i = answer.toUpperCase(Locale.ROOT).indexOf("ACTION:");
        if (i >= 0) { say = answer.substring(0, i).trim(); action = answer.substring(i + 7).trim().toLowerCase(Locale.ROOT); }
        say = say.split("\n")[0].trim();
        if (say.startsWith(botName + ":")) say = say.substring(botName.length() + 1).trim();
        // "Got it Cody, ..." from Cody: drop its own name
        say = say.replaceAll("(?i)^((?:ok|okay|got it|sure|alright|yes|yeah)[ ,!]*)" + java.util.regex.Pattern.quote(botName) + "[,!.]?\\s*", "$1").trim();
        if (say.length() > 200) say = say.substring(0, 200);
        action = action.split("\n")[0].replaceAll("[^a-z0-9 ]", "").trim();
        if (action.isEmpty()) action = "none";
        return new String[]{say, action};
    }

    static final String PHRASE_SYSTEM = "You play a character in a Minecraft 1.12.2 Tekkit modpack world, chatting like a friendly human player. "
            + "Answer the player using only the facts you are given; never add recipes, items or numbers that aren't in them. "
            + "One or two short casual sentences, no emojis, no quotation marks, never say you are an AI. No ACTION line.";

    /**
     * An answer built from facts the game worked out (a recipe, the bot's day, the player's next quest): the model
     * words it, or the bot says the plain version if the model is off or busy.
     */
    public static void phrase(Bot b, EntityPlayerMP from, String question, String facts, String plain, String... mustMention) {
        if (!LocalModel.ready() || !LocalModel.wordsFacts() || com.mrmcclean.tekkitbots.BotManager.INSTANCE.isBot(from) && LocalModel.onServer()) { sayTo(b, from, plain); return; }
        String ctx = "You are " + b.name + ". Personality: " + b.personality.describe() + ".\nFacts: " + facts + "\n" + from.getName() + " asks: " + question;
        LocalModel.ask(PHRASE_SYSTEM, ctx, 70, 3, from.getUniqueID(), answer -> {
            String say = parse(answer, b.name)[0];
            // a small model sometimes wanders off the facts: then the plain answer
            say = sentences(say, 2);
            if (say.isEmpty() || !mentions(say, mustMention)) say = plain;
            sayTo(b, from, say);
        }, () -> sayTo(b, from, plain));
    }

    static final String NARRATE_SYSTEM = "You play a character in a Minecraft 1.12.2 Tekkit modpack world. Something just happened to you; "
            + "say one short casual line about it in game chat, like a human player would. At most 15 words, no emojis, no quotation marks, "
            + "never say you are an AI. No ACTION line.";
    private static final java.util.Map<java.util.UUID, Long> lastNarrated = new java.util.HashMap<>();

    /**
     * Something happened (a find, a quest done, a boss, a death): the model says it in the bot's voice, at most once
     * every few minutes per bot and only when a real player is close enough to hear. False: say the scripted line.
     */
    public static boolean narrate(Bot b, String what, String plain, String... mustMention) {
        boolean server = LocalModel.onServer();
        if (!LocalModel.ready() || !com.mrmcclean.tekkitbots.BotConfig.modelEvents || server && !com.mrmcclean.tekkitbots.BotConfig.serverLlmEvents) return false;
        long now = com.mrmcclean.tekkitbots.BotManager.INSTANCE.ticks;
        Long last = lastNarrated.get(b.uuid);
        if (last != null && now - last < com.mrmcclean.tekkitbots.BotConfig.modelEventMinutes * 1200L) return false;
        boolean heard = false;
        for (EntityPlayerMP p : com.mrmcclean.tekkitbots.BotManager.INSTANCE.humans())
            if (p.dimension == b.entity.dimension && p.getDistance(b.entity) <= com.mrmcclean.tekkitbots.BotConfig.botChatRadius) heard = true;
        if (!heard) return false;
        lastNarrated.put(b.uuid, now);
        String ctx = "You are " + b.name + ". Personality: " + b.personality.describe() + ". What happened: " + what + ".";
        LocalModel.ask(NARRATE_SYSTEM, ctx, 40, 0, null, answer -> {
            String say = sentences(parse(answer, b.name)[0], 1);
            b.voice.say(say.isEmpty() || !mentions(say, mustMention) ? plain : say);
        }, () -> b.voice.say(plain));
        return true;
    }

    /** Says it, and remembers it was said to this player (once). */
    static void sayTo(Bot b, EntityPlayerMP to, String line) {
        if (b.voice.to != to) b.talk.said(to, line);
        b.voice.say(line);
    }

    /** At most n sentences (small models run on). */
    static String sentences(String s, int n) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[.!?](\\s|$)").matcher(s);
        int end = -1, k = 0;
        while (m.find()) { end = m.end(); if (++k >= n) break; }
        return k >= n && end > 0 ? s.substring(0, end).trim() : s.trim();
    }

    /** Does the line name each of these (any one word of a multi-word name will do)? */
    static boolean mentions(String said, String... terms) {
        String l = said.toLowerCase(Locale.ROOT);
        for (String t : terms) {
            if (t == null || t.isEmpty()) continue;
            boolean any = false;
            for (String w : t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").split(" +")) if (w.length() >= 3 && !w.equals("the") && l.contains(w)) any = true;
            if (!any) return false;
        }
        return true;
    }

    /**
     * Only an action the player's own words point at: small models (the 2B one on a Pi especially) like to tack
     * "follow" or "explore" onto small talk. Requests the script understands never get here.
     */
    public static boolean plausible(String action, String text) {
        // typed fast: digits for letters ("foll0w") and one letter off in longer words ("folow", "exlpore") still count
        String t = " " + text.toLowerCase(Locale.ROOT).replace('0', 'o').replace('1', 'i').replace('3', 'e') + " ";
        String a = action.split(" ")[0];
        switch (a) {
            case "follow": return any(t, "follow", "come with", "with me", "join me", "go with", "let's go", "lets go", "tag along", "help me", "coming");
            case "come": return any(t, "come", "over here", "help me", "where are you", "need you");
            case "stay": return any(t, "stay", "wait", "hold on", "don't move", "dont move");
            case "home": return any(t, "home", "base");
            case "explore": return any(t, "explore", "scout", "look around", "adventure", "wander");
            case "build": return any(t, "build", "house", "shelter", "hut", "base");
            case "sleep": return any(t, "sleep", "bed", "tired", "night");
            case "team": return any(t, "team", "faction", "join", "together", "partner", "group");
            case "unstuck": return any(t, "stuck", "unstuck", "trapped", "wedged", "move");
            case "town": return any(t, "town", "village", "settlement", "market", "builder", "farmer", "miner", "guard", "trader");
            case "role": return any(t, "job", "role", "you're our", "youre our", "be our", "you can be", "in charge of");
            case "bring": case "get": case "give":
                return action.split(" ").length >= 3 && any(t, "need", "out of", "want", "give", "bring", "get ", "have any", "lend", "spare", "short on", "ran out", "could use", "low on", "farm", "chop", "gather", "collect", "mine ", "grab", "fetch",
                        "gimme", "give me", "hand me", "toss me", "pass me", "can i have", "could i have", "lemme have", "spot me");
            default: return false;
        }
    }

    private static boolean any(String t, String... w) {
        for (String x : w) if (t.contains(x)) return true;
        String[] words = t.trim().split("[^a-z']+");
        for (String x : w) if (x.length() >= 5 && x.indexOf(' ') < 0) for (String y : words) if (oneOff(x, y)) return true;
        return false;
    }

    /** a and b differ by at most one letter added, dropped, changed or two swapped (5 letters or more: "come" isn't "home"). */
    static boolean oneOff(String a, String b) {
        if (b.length() < 5 || Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0, j = 0, edits = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
            if (++edits > 1) return false;
            if (a.length() > b.length()) i++;
            else if (b.length() > a.length()) j++;
            else if (i + 1 < a.length() && a.charAt(i) == b.charAt(j + 1) && a.charAt(i + 1) == b.charAt(j)) { i += 2; j += 2; }
            else { i++; j++; }
        }
        return edits + (a.length() - i) + (b.length() - j) <= 1;
    }

    /** Runs the action without the scripted reply on top of the model's own line. */
    private static void quiet(Bot b, Runnable r) {
        int before = b.voice.queued();
        r.run();
        b.voice.dropAfter(before);
    }
}
