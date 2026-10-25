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
            + "Then on a new line write ACTION: and exactly one of: none, follow, stay, come, home, explore, build, sleep, team, "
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
        String ctx = "You are " + b.name + ". Personality: " + b.personality.describe() + ". "
                + "Right now you are " + (b.task == null ? "idle" : b.task.describe()) + ". " + (q == null ? "" : "Your current quest: " + q + ". ")
                + "Health " + (int) b.entity.getHealth() + "/20. It is " + (b.entity.world.isDaytime() ? "day" : "night") + ". " + inv
                + "\n" + from.getName() + " says: " + text;
        int priority = botAsking ? 1 : addressed ? 3 : 2;
        if (server && addressed && !botAsking && com.mrmcclean.tekkitbots.BotConfig.serverLlmThinkingNotice && LocalModel.waiting() > 0) b.voice.thinking(from);
        LocalModel.ask(system, ctx, 80, priority, from.getUniqueID(), answer -> {
          boolean was = Chat.answeringBot;
          Chat.answeringBot = botAsking; // a bot's answer to a bot isn't heard by bots again
          try {
            String[] sa = parse(answer, b.name);
            String say = sa[0], action = sa[1];
            if (!say.isEmpty()) b.voice.say(say);
            if (!action.isEmpty() && !action.equals("none") && plausible(action, text)) {
                String cmd = action;
                if (action.equals("follow")) cmd = "follow me";
                else if (action.equals("come")) cmd = "come here";
                else if (action.equals("stay")) cmd = "stay here";
                else if (action.equals("home")) cmd = "go home";
                else if (action.equals("build")) cmd = "build a shelter";
                else if (action.equals("sleep")) cmd = "go to sleep";
                else if (action.equals("team")) cmd = "join my team";
                else if (action.startsWith("bring ")) cmd = "bring me " + action.substring(6);
                else if (action.startsWith("give ")) cmd = "give me " + action.substring(5);
                Chat.fromModel = true;
                final String run = cmd;
                try { quiet(b, () -> Chat.hear(b, from, run, true)); } finally { Chat.fromModel = false; }
            }
          } finally { Chat.answeringBot = was; }
        }, () -> { if (addressed && !botAsking) b.voice.reply(from, "unknown"); });
    }

    /** The model's answer as {the line to say, the action ("none" if there isn't one)}. */
    public static String[] parse(String answer, String botName) {
        String say = answer, action = "none";
        int i = answer.toUpperCase(Locale.ROOT).indexOf("ACTION:");
        if (i >= 0) { say = answer.substring(0, i).trim(); action = answer.substring(i + 7).trim().toLowerCase(Locale.ROOT); }
        say = say.split("\n")[0].trim();
        if (say.startsWith(botName + ":")) say = say.substring(botName.length() + 1).trim();
        if (say.length() > 200) say = say.substring(0, 200);
        action = action.split("\n")[0].replaceAll("[^a-z0-9 ]", "").trim();
        if (action.isEmpty()) action = "none";
        return new String[]{say, action};
    }

    /**
     * Only an action the player's own words point at: small models (the 2B one on a Pi especially) like to tack
     * "follow" or "explore" onto small talk. Requests the script understands never get here.
     */
    public static boolean plausible(String action, String text) {
        String t = " " + text.toLowerCase(Locale.ROOT) + " ";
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
            case "bring": case "get": case "give":
                return action.split(" ").length >= 3 && any(t, "need", "out of", "want", "give", "bring", "get ", "have any", "lend", "spare", "short on", "ran out", "could use", "low on");
            default: return false;
        }
    }

    private static boolean any(String t, String... w) { for (String x : w) if (t.contains(x)) return true; return false; }

    /** Runs the action without the scripted reply on top of the model's own line. */
    private static void quiet(Bot b, Runnable r) {
        int before = b.voice.queued();
        r.run();
        b.voice.dropAfter(before);
    }
}
