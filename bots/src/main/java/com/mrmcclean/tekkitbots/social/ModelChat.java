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

    static void reply(Bot b, EntityPlayerMP from, String text, boolean addressed) {
        String system = "You are " + b.name + ", a player in a Minecraft 1.12.2 Tekkit modpack world (IndustrialCraft 2 Classic, BuildCraft, "
                + "Galacticraft, Thaumcraft, ProjectE and more). Personality: " + b.personality.describe() + ". You talk in the game's chat like a "
                + "friendly human player: one short casual sentence, at most 20 words, no emojis, no quotation marks, never say you are an AI. "
                + "Then on a new line write ACTION: and exactly one of: none, follow, stay, come, home, explore, build, sleep, team, "
                + "bring <count> <item>, get <count> <item>, give <count> <item>. Choose none unless the player is clearly asking you to do that.";
        String inv = Chat.inventoryLine(b);
        String q = QuestBook.currentFor(b.entity);
        String ctx = "Right now you are " + (b.task == null ? "idle" : b.task.describe()) + ". " + (q == null ? "" : "Your current quest: " + q + ". ")
                + "Health " + (int) b.entity.getHealth() + "/20. It is " + (b.entity.world.isDaytime() ? "day" : "night") + ". " + inv
                + "\n" + from.getName() + " says: " + text;
        boolean botAsking = com.mrmcclean.tekkitbots.BotManager.INSTANCE.isBot(from);
        LocalModel.ask(system, ctx, 80, answer -> {
          boolean was = Chat.answeringBot;
          Chat.answeringBot = botAsking; // a bot's answer to a bot isn't heard by bots again
          try {
            String[] sa = parse(answer, b.name);
            String say = sa[0], action = sa[1];
            if (!say.isEmpty()) b.voice.say(say);
            if (!action.isEmpty() && !action.equals("none")) {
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

    /** Runs the action without the scripted reply on top of the model's own line. */
    private static void quiet(Bot b, Runnable r) {
        int before = b.voice.queued();
        r.run();
        b.voice.dropAfter(before);
    }
}
