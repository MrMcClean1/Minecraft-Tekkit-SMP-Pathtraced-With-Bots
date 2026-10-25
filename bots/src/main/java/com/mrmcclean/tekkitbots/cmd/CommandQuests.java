package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.quest.QuestNet;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** /quests [chapter]: the quest book for you (bots use the same one). */
public class CommandQuests extends CommandBase {
    @Override public String getName() { return "quests"; }
    @Override public List<String> getAliases() { return Collections.singletonList("quest"); }
    @Override public String getUsage(ICommandSender s) { return "/quests [chapter] | info <id> | track <id> | untrack | help <id>"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) { return true; }

    @Override
    public void execute(MinecraftServer server, ICommandSender s, String[] a) throws CommandException {
        EntityPlayer p = getCommandSenderAsPlayer(s);
        if (a.length >= 1) {
            String sub = a[0].toLowerCase(java.util.Locale.ROOT);
            String rest = a.length > 1 ? buildString(a, 1) : "";
            switch (sub) {
                case "info":
                    for (String line : QuestBook.info(p, rest)) s.sendMessage(new TextComponentString(line));
                    return;
                case "track": {
                    QuestBook.Quest q = QuestBook.find(rest);
                    if (q == null) { s.sendMessage(new TextComponentString("No quest called " + rest + ".")); return; }
                    QuestNet.track(p, q.id);
                    s.sendMessage(new TextComponentString(TextFormatting.GOLD + "Tracking: " + TextFormatting.RESET + q.title + " (progress shows in chat as you go; with the mod, on screen)"));
                    return;
                }
                case "untrack":
                    QuestNet.track(p, null);
                    s.sendMessage(new TextComponentString("Not tracking a quest now."));
                    return;
                case "help": {
                    QuestBook.Quest q = QuestBook.find(rest);
                    if (q == null) { s.sendMessage(new TextComponentString("No quest called " + rest + ".")); return; }
                    QuestNet.askForHelp(p, q.id);
                    return;
                }
                default:
            }
        }
        for (String line : QuestBook.book(p, a.length > 0 ? buildString(a, 0) : null)) s.sendMessage(new TextComponentString(line));
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] a, BlockPos pos) {
        List<String> ids = new ArrayList<>();
        for (QuestBook.Chapter c : QuestBook.chapters) ids.add(c.id);
        if (a.length == 1) { ids.add("info"); ids.add("track"); ids.add("untrack"); ids.add("help"); return getListOfStringsMatchingLastWord(a, ids); }
        if (a.length == 2 && (a[0].equals("info") || a[0].equals("track") || a[0].equals("help"))) return getListOfStringsMatchingLastWord(a, QuestBook.byId.keySet());
        return Collections.emptyList();
    }
}
