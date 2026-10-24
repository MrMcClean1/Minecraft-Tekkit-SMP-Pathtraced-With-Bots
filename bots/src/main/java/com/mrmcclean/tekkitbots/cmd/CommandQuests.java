package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.quest.QuestBook;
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
    @Override public String getUsage(ICommandSender s) { return "/quests [chapter]"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) { return true; }

    @Override
    public void execute(MinecraftServer server, ICommandSender s, String[] a) throws CommandException {
        EntityPlayer p = getCommandSenderAsPlayer(s);
        for (String line : QuestBook.book(p, a.length > 0 ? buildString(a, 0) : null)) s.sendMessage(new TextComponentString(line));
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] a, BlockPos pos) {
        List<String> ids = new ArrayList<>();
        for (QuestBook.Chapter c : QuestBook.chapters) ids.add(c.id);
        return a.length == 1 ? getListOfStringsMatchingLastWord(a, ids) : Collections.emptyList();
    }
}
