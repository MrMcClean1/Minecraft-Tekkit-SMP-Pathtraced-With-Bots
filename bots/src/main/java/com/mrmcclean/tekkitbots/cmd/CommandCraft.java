package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.plan.AutoCraft;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.social.ItemNames;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;

import java.util.*;

/**
 * /craft [count] <item>: crafts the item from your inventory, making the parts it needs first, as many levels deep as
 * it takes. 3 x 3 recipes need a crafting table within 4 blocks. /craft ? <item> only says what it would do.
 */
public class CommandCraft extends CommandBase {
    @Override public String getName() { return "craft"; }
    @Override public String getUsage(ICommandSender s) { return "/craft [count] <item>  (or /craft ? <item> to see the steps)"; }
    @Override public List<String> getAliases() { return Collections.singletonList("autocraft"); }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) { return true; }

    @Override
    public void execute(MinecraftServer server, ICommandSender s, String[] a) throws CommandException {
        if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player can craft.");
        if (!com.mrmcclean.tekkitbots.BotConfig.playerAutoCraft) throw new CommandException("Auto crafting is off on this server.");
        if (!Knowledge.ready) throw new CommandException("Still reading the recipes, try again in a moment.");
        EntityPlayerMP p = (EntityPlayerMP) s;
        int i = 0, count = 1; boolean dry = false;
        if (a.length > i && a[i].equals("?")) { dry = true; i++; }
        if (a.length > i) try { count = Math.max(1, Math.min(576, Integer.parseInt(a[i]))); i++; } catch (NumberFormatException ignored) {}
        if (a.length <= i) throw new CommandException(getUsage(s));
        String name = buildString(a, i);
        Want w = name.contains(":") ? ItemNames.parse(name) : ItemNames.find(name);
        if (w == null) throw new CommandException("I don't know what \"" + name + "\" is.");
        String[] why = new String[1];
        boolean table = AutoCraft.tableNear(p);
        List<AutoCraft.Step> steps = AutoCraft.plan(p.inventory.mainInventory, w, count, table, why);
        if (steps == null) throw new CommandException("Can't craft " + count + " " + w.name() + ": " + why[0] + ".");
        if (steps.isEmpty()) { p.sendMessage(new TextComponentString("You already have " + count + " " + w.name() + ".")); return; }
        StringBuilder plan = new StringBuilder();
        for (AutoCraft.Step st : steps) plan.append(plan.length() > 0 ? ", then " : "").append(st.times).append("x ").append(st.recipe.getRecipeOutput().getDisplayName());
        if (dry) { p.sendMessage(new TextComponentString("Would craft: " + plan + ".")); return; }
        int done = AutoCraft.run(p, steps);
        p.sendMessage(new TextComponentString(done < 0 ? "Something changed part way through; crafted what I could." : "Crafted " + plan + "."));
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender s, String[] a, net.minecraft.util.math.BlockPos pos) {
        return a.length >= 1 ? getListOfStringsMatchingLastWord(a, net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.getKeys()) : Collections.emptyList();
    }
}
