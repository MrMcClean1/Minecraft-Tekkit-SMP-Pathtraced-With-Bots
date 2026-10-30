package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.faction.Factions;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;

import java.util.*;

/** /f: factions for players (bots join with "join my team" in chat). */
public class CommandFaction extends CommandBase {
    @Override public String getName() { return "f"; }
    @Override public List<String> getAliases() { return Arrays.asList("faction", "team"); }
    @Override public String getUsage(ICommandSender s) { return "/f help"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) { return true; }

    private static void msg(ICommandSender s, String t) { s.sendMessage(new TextComponentString(t)); }

    @Override
    public void execute(MinecraftServer server, ICommandSender s, String[] a) throws CommandException {
        EntityPlayerMP p = getCommandSenderAsPlayer(s);
        Factions fs = Factions.get();
        UUID me = p.getUniqueID();
        Factions.Faction mine = fs.of(me);
        String sub = a.length == 0 ? "info" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help":
                msg(s, TextFormatting.GOLD + "/f create <name>, join <name>, invite <player>, leave, kick <player>, claim, unclaim, claimbase [radius] (mark an older base as yours), info [name], list, ally <f>, enemy <f>, neutral <f>, open, board");
                msg(s, "Bots join your faction when you ask them in chat (\"join my team\"). Claims: only your faction (and allies) build or open things there; " + BotConfig.claimsPerMember + " chunks per member.");
                return;
            case "create": {
                if (a.length < 2) throw new WrongUsageException("/f create <name>");
                if (mine != null) throw new CommandException("Leave " + mine.name + " first.");
                if (!a[1].matches("[A-Za-z0-9_]{2,16}")) throw new CommandException("2 to 16 letters, numbers or _.");
                Factions.Faction f = fs.create(a[1], me);
                if (f == null) throw new CommandException("That name is taken.");
                msg(s, "Made " + f.name + ". /f claim to claim this chunk, /f invite <player> to add people.");
                return;
            }
            case "join": {
                if (a.length < 2) throw new WrongUsageException("/f join <name>");
                Factions.Faction f = fs.named(a[1]);
                if (f == null) throw new CommandException("No faction called " + a[1]);
                if (!f.open && !f.invited.contains(me)) throw new CommandException(f.name + " hasn't invited you.");
                fs.join(f, me);
                msg(s, "You joined " + f.name + ".");
                return;
            }
            case "invite": {
                need(mine);
                EntityPlayerMP o = getPlayer(server, s, a.length > 1 ? a[1] : "");
                mine.invited.add(o.getUniqueID());
                fs.markDirty();
                o.sendMessage(new TextComponentString(p.getName() + " invited you to " + mine.name + ": /f join " + mine.name));
                msg(s, "Invited " + o.getName() + ".");
                return;
            }
            case "leave":
                need(mine);
                fs.leave(me);
                msg(s, "You left " + mine.name + ".");
                return;
            case "kick": {
                need(mine);
                leader(mine, me);
                if (a.length < 2) throw new WrongUsageException("/f kick <player>");
                UUID who = null;
                for (UUID u : mine.members) if (a[1].equalsIgnoreCase(Factions.nameOf(u))) who = u;
                if (who == null) throw new CommandException(a[1] + " isn't in " + mine.name);
                fs.leave(who);
                com.mrmcclean.tekkitbots.Bot b = BotManager.INSTANCE.get(who);
                if (b != null) b.leader = null;
                msg(s, "Removed " + a[1] + ".");
                return;
            }
            case "claimbase": {
                // blocks built before the mod was there have no owner: mark everything not natural around you as yours
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player.");
                EntityPlayerMP pl = (EntityPlayerMP) s;
                int r = a.length > 1 ? Math.max(4, Math.min(48, parseInt(a[1]))) : 24;
                int n = 0;
                com.mrmcclean.tekkitbots.faction.BlockOwners bo = com.mrmcclean.tekkitbots.faction.BlockOwners.get();
                for (net.minecraft.util.math.BlockPos q : net.minecraft.util.math.BlockPos.getAllInBox(pl.getPosition().add(-r, -r, -r), pl.getPosition().add(r, r, r))) {
                    net.minecraft.block.state.IBlockState st = pl.world.getBlockState(q);
                    if (st.getMaterial() == net.minecraft.block.material.Material.AIR || st.getMaterial().isLiquid() || com.mrmcclean.tekkitbots.plan.Knowledge.isNatural(st)) continue;
                    if (bo.owner(pl.dimension, q) != null) continue;
                    bo.set(pl.dimension, q.toImmutable(), pl.getUniqueID()); n++;
                }
                msg(s, n + " built blocks within " + r + " blocks are now marked as yours: bots outside your team won't break or take from them.");
                return;
            }
            case "claim": case "unclaim": {
                need(mine);
                int cx = p.getPosition().getX() >> 4, cz = p.getPosition().getZ() >> 4;
                boolean ok = sub.equals("claim") ? fs.claim(mine, p.dimension, cx, cz, BotConfig.claimsPerMember) : fs.unclaim(mine, p.dimension, cx, cz);
                if (!ok) throw new CommandException(sub.equals("claim") ? "Can't claim here (someone else's, or you're at your limit of " + BotConfig.claimsPerMember * mine.members.size() + ")." : "Not your claim.");
                msg(s, (sub.equals("claim") ? "Claimed" : "Unclaimed") + " chunk " + cx + ", " + cz + " (" + mine.claims.size() + " claimed).");
                return;
            }
            case "ally": case "enemy": case "neutral": {
                need(mine);
                leader(mine, me);
                Factions.Faction o = a.length > 1 ? fs.named(a[1]) : null;
                if (o == null || o == mine) throw new CommandException("Which faction?");
                String k = o.name.toLowerCase(Locale.ROOT);
                mine.allies.remove(k); mine.enemies.remove(k);
                if (sub.equals("ally")) mine.allies.add(k);
                if (sub.equals("enemy")) mine.enemies.add(k);
                fs.markDirty();
                msg(s, mine.name + " is now " + (sub.equals("ally") ? "allied with" : sub.equals("enemy") ? "an enemy of" : "neutral to") + " " + o.name + (sub.equals("ally") && !o.allies.contains(mine.name.toLowerCase(Locale.ROOT)) ? " (they have to ally you back)" : "") + ".");
                return;
            }
            case "open":
                need(mine);
                leader(mine, me);
                mine.open = !mine.open;
                fs.markDirty();
                msg(s, mine.name + " is " + (mine.open ? "open: anyone can join." : "invite only."));
                return;
            case "board":
                need(mine);
                if (mine.board.isEmpty()) { msg(s, "No requests. Bots post here when they need something."); return; }
                for (String r : mine.board) {
                    String[] x = r.split("\\|");
                    try { msg(s, Factions.nameOf(UUID.fromString(x[2])) + " needs " + x[1] + " " + com.mrmcclean.tekkitbots.social.ItemNames.parse(x[0]).name()); } catch (Exception ignored) {}
                }
                return;
            case "list":
                if (fs.byName.isEmpty()) { msg(s, "No factions yet. /f create <name>"); return; }
                for (Factions.Faction f : fs.byName.values()) msg(s, f.name + ": " + f.members.size() + " members, " + f.claims.size() + " chunks" + (f.open ? ", open" : ""));
                return;
            case "info": {
                Factions.Faction f = a.length > 1 ? fs.named(a[1]) : mine;
                if (f == null) { msg(s, "You're not in a faction. /f create <name>, or ask a bot to \"join my team\"."); return; }
                List<String> names = new ArrayList<>();
                for (UUID u : f.members) names.add((BotManager.INSTANCE.isBot(u) ? "[bot] " : "") + Factions.nameOf(u));
                msg(s, TextFormatting.GOLD + f.name + TextFormatting.RESET + " (leader " + Factions.nameOf(f.leader) + "): " + String.join(", ", names));
                msg(s, f.claims.size() + " chunks claimed. Allies: " + (f.allies.isEmpty() ? "none" : String.join(", ", f.allies)) + ". Enemies: " + (f.enemies.isEmpty() ? "none" : String.join(", ", f.enemies)) + ".");
                return;
            }
            default: throw new WrongUsageException("/f help");
        }
    }

    private static void need(Factions.Faction f) throws CommandException { if (f == null) throw new CommandException("You're not in a faction."); }
    private static void leader(Factions.Faction f, UUID me) throws CommandException { if (!me.equals(f.leader)) throw new CommandException("Only the leader can do that."); }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] a, BlockPos pos) {
        if (a.length == 1) return getListOfStringsMatchingLastWord(a, "help", "create", "join", "invite", "leave", "kick", "claim", "claimbase", "unclaim", "info", "list", "ally", "enemy", "neutral", "open", "board");
        return Collections.emptyList();
    }
}
