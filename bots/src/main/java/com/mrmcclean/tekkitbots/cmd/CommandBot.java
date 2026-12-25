package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.*;
import com.mrmcclean.tekkitbots.faction.Rollback;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.social.Chat;
import com.mrmcclean.tekkitbots.social.LocalModel;
import com.mrmcclean.tekkitbots.social.Talk;
import com.mrmcclean.tekkitbots.test.BotTest;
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

/**
 * /bot: list, status, spawn, remove, order, tp, perm, rollback, model, test. Anyone can list bots, see their status
 * and give orders; spawning, removing, teleporting, permissions and rollbacks are for operators (in single player,
 * the world's owner).
 */
public class CommandBot extends CommandBase {
    @Override public String getName() { return "bot"; }
    @Override public String getUsage(ICommandSender s) { return "/bot help"; }
    @Override public List<String> getAliases() { return Collections.singletonList("bots"); }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public boolean checkPermission(MinecraftServer server, ICommandSender sender) { return true; }

    static boolean admin(MinecraftServer server, ICommandSender s) {
        if (!(s instanceof EntityPlayerMP)) return true;
        EntityPlayerMP p = (EntityPlayerMP) s;
        if (server.isSinglePlayer() && p.getName().equals(server.getServerOwner())) return true;
        return s.canUseCommand(2, "bot");
    }

    private static final Map<UUID, double[]> SPECTATE_RETURN = new HashMap<>();
    private static final Map<UUID, net.minecraft.world.GameType> SPECTATE_MODE = new HashMap<>();

    static boolean canSpectate(MinecraftServer server, ICommandSender s) {
        if (!(s instanceof EntityPlayerMP)) return false;
        if (server.isSinglePlayer()) return true;
        return admin(server, s) || BotConfig.allowNonOpSpectate;
    }

    public static void restoreOnLogout(net.minecraft.entity.player.EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return;
        EntityPlayerMP p = (EntityPlayerMP) player;
        double[] ret = SPECTATE_RETURN.remove(p.getUniqueID());
        net.minecraft.world.GameType gm = SPECTATE_MODE.remove(p.getUniqueID());
        if (ret != null) {
            p.setPositionAndRotation(ret[0], ret[1], ret[2], (float) ret[3], (float) ret[4]);
            p.setGameType(gm != null ? gm : net.minecraft.world.GameType.SURVIVAL);
        }
    }

    static void msg(ICommandSender s, String t) { s.sendMessage(new TextComponentString(t)); }

    @Override
    public void execute(MinecraftServer server, ICommandSender s, String[] a) throws CommandException {
        BotManager m = BotManager.INSTANCE;
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help":
                msg(s, TextFormatting.GOLD + "/bot list" + TextFormatting.RESET + ", /bot status <name>, /bot order <name> <what to say>, /bot quests [name] [on|off [role]|pause <minutes>], /bot cancel <name>, /bot unstuck <name>, /bot machines");
                msg(s, "Or just talk in chat: \"Ash, follow me\", \"bring me 16 iron\", \"join my team\", \"trade 4 iron for a diamond\", \"what are you doing?\"");
                msg(s, "Admin: /bot on|off (all bots), /bot spawn [name], /bot remove <name>, /bot forget <name>, /bot tp <name>, /bot export [name], /bot import [name], /bot pvp off|bots|all, /bot perm <name> <break|place|containers|trade|pvp> <true|false>, /bot rollback <name> <minutes>, /bot model, /bot model use <model> [url] [ollama|openai], /bot test");
                return;
            case "list": {
                if (m.all().isEmpty()) { msg(s, "No bots. " + (admin(server, s) ? "/bot spawn to add one." : "")); return; }
                for (Bot b : m.all()) {
                    String where = b.entity == null ? "away" : (int) b.entity.posX + " " + (int) b.entity.posY + " " + (int) b.entity.posZ + (b.entity.dimension != 0 ? " (dim " + b.entity.dimension + ")" : "");
                    msg(s, TextFormatting.AQUA + b.name + TextFormatting.RESET + " [" + b.personality.describe() + "] at " + where + ": " + b.status());
                }
                return;
            }
            case "status": {
                Bot b = bot(a, 1);
                msg(s, TextFormatting.AQUA + b.name + TextFormatting.RESET + ": " + Chat.statusLine(b));
                if (b.entity != null) msg(s, "Health " + (int) b.entity.getHealth() + "/20, " + QuestBook.summary(b.entity) + " " + Chat.inventoryLine(b));
                if (!b.orders.isEmpty()) { StringBuilder o = new StringBuilder("Orders: "); for (Bot.Order x : b.orders) o.append(x.describe()).append("; "); msg(s, o.toString()); }
                msg(s, "Stats: " + b.stats + (b.lastProblem.isEmpty() ? "" : "; last problem: " + b.lastProblem));
                return;
            }
            case "order": case "tell": {
                Bot b = bot(a, 1);
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player can give orders.");
                Chat.hear(b, (EntityPlayerMP) s, buildString(a, 2), true);
                return;
            }
            case "machines":
                msg(s, com.mrmcclean.tekkitbots.MachineLoader.INSTANCE.describe(server));
                return;
            case "handbook": {
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player can receive the handbook.");
                net.minecraft.item.ItemStack book = com.mrmcclean.tekkitbots.BotRoster.makeHandbook();
                if (book.isEmpty()) {
                    msg(s, "Patchouli is currently disabled. Enable it in Through the Ages Hub -> Optional Mods to use the Chapter 5 Handbook.");
                    return;
                }
                EntityPlayerMP pl = (EntityPlayerMP) s;
                if (!pl.inventory.addItemStackToInventory(book)) pl.dropItem(book, false);
                msg(s, "Given Through the Ages: Chapter 5 Handbook.");
                return;
            }
            case "next": {
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player has a next step.");
                if (!BotConfig.progressionGuide) { msg(s, "The progression guide is off (/bot guide on)."); return; }
                String next = QuestBook.nextLine((EntityPlayerMP) s);
                msg(s, next == null ? "You've done every quest in the book." : "Next: " + next);
                return;
            }
            case "chat": { // what bots say: all | replies | off
                if (a.length > 1) {
                    String l = a[1].toLowerCase(Locale.ROOT);
                    if (!l.equals("all") && !l.equals("replies") && !l.equals("off")) throw new CommandException("/bot chat all|replies|off");
                    BotConfig.setChat(l);
                }
                msg(s, "Bots' chat: " + BotConfig.botChat + (BotConfig.botChat.equals("all") ? " (answers and updates)" : BotConfig.botChat.equals("replies") ? " (only when spoken to)" : " (silent)") + ". /bot chat all|replies|off");
                return;
            }
            case "invulnerable": { // /bot invulnerable on|off (off by default): the player takes no harm
                if (a.length > 1 && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off"))) BotConfig.setFeature("invulnerable", a[1].equalsIgnoreCase("on"));
                msg(s, "Player invulnerable: " + (BotConfig.invulnerable ? "on (in single player you; on a server the players in invulnerablePlayers)" : "off") + ".");
                return;
            }
            case "nametags": {
                if (a.length > 1 && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off"))) BotConfig.setFeature("nametags", a[1].equalsIgnoreCase("on"));
                msg(s, "Names over the bots: " + (BotConfig.nametags ? "on" : "off") + ".");
                return;
            }
            case "spectate": case "watch": case "return": {
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Only a player can spectate.");
                if (!canSpectate(server, s)) throw new CommandException("Requires operator permission or allowNonOpSpectate=true.");
                EntityPlayerMP p = (EntityPlayerMP) s;
                String target = sub.equals("return") ? "return" : (a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "world");
                if (target.equals("return") || target.equals("stop") || target.equals("off")) {
                    double[] ret = SPECTATE_RETURN.remove(p.getUniqueID());
                    net.minecraft.world.GameType gm = SPECTATE_MODE.remove(p.getUniqueID());
                    if (ret == null) { msg(s, "[Spectate] Not currently spectating."); return; }
                    p.connection.setPlayerLocation(ret[0], ret[1], ret[2], (float) ret[3], (float) ret[4]);
                    p.setGameType(gm != null ? gm : net.minecraft.world.GameType.SURVIVAL);
                    msg(s, "[Spectate] Restored your saved position and gamemode.");
                    return;
                }
                if (!SPECTATE_RETURN.containsKey(p.getUniqueID())) {
                    SPECTATE_RETURN.put(p.getUniqueID(), new double[]{p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch});
                    SPECTATE_MODE.put(p.getUniqueID(), p.interactionManager.getGameType());
                }
                p.setGameType(net.minecraft.world.GameType.SPECTATOR);
                if (target.equals("world") || target.equals("free")) {
                    msg(s, "[Spectate World] Free-cam observer ON. Fly freely, /bot spectate <name> to jump to a bot, or /bot return to go back.");
                    return;
                }
                Bot b = target.equals("next") ? (m.all().isEmpty() ? null : m.all().iterator().next()) : m.byName(a[1]);
                if (b == null || b.entity == null) { msg(s, "[Spectate] Bot not found; staying in Free World Spectator mode (/bot return to exit)."); return; }
                if (p.dimension != b.entity.dimension) { msg(s, "[Spectate] " + b.name + " is in dimension " + b.entity.dimension + "; move to that dimension first or fly freely (/bot return to exit)."); return; }
                double rad = Math.toRadians(b.entity.rotationYaw);
                double rightX = -Math.cos(rad), rightZ = -Math.sin(rad);
                p.connection.setPlayerLocation(b.entity.posX + Math.sin(rad) * 3.0 + rightX * 0.9, b.entity.posY + 2.0, b.entity.posZ - Math.cos(rad) * 3.0 + rightZ * 0.9, b.entity.rotationYaw, 18f);
                msg(s, "[Spectate] Watching " + b.name + " (" + b.status() + "). Use /bot return to restore your Survival spot.");
                return;
            }
            case "pvp": {
                if (a.length > 1) {
                    if (!admin(server, s)) throw new CommandException("Only an admin can switch PvP mode.");
                    String v = a[1].toLowerCase(Locale.ROOT);
                    if (v.equals("bots") || v.equals("bvb") || v.equals("bot")) BotConfig.setPvpMode("bots");
                    else if (v.equals("all") || v.equals("ffa") || v.equals("on") || v.equals("players")) BotConfig.setPvpMode("all");
                    else if (v.equals("off") || v.equals("none") || v.equals("false")) BotConfig.setPvpMode("off");
                    else throw new CommandException("/bot pvp off|bots|all");
                }
                String desc = "bots".equals(BotConfig.pvpMode) ? "bots (Bot vs Bot)"
                        : "all".equals(BotConfig.pvpMode) ? "all (Bot vs Bot vs Player FFA)"
                        : "off (peaceful)";
                msg(s, "Bot PvP: " + desc + " (/bot pvp off|bots|all).");
                return;
            }
            case "timber": {
                if (a.length > 1 && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off"))) {
                    if (!admin(server, s)) throw new CommandException("Only an admin can switch that.");
                    BotConfig.setFeature("timber", a[1].equalsIgnoreCase("on"));
                }
                msg(s, "Bot timber (verified trees): " + (BotConfig.timber ? "on" : "off") + " (/bot timber on|off).");
                return;
            }
            case "guide": {
                if (a.length > 1 && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off"))) {
                    if (!admin(server, s)) throw new CommandException("Only an admin can switch that.");
                    BotConfig.setFeature("progressionGuide", a[1].equalsIgnoreCase("on"));
                }
                msg(s, "Progression guide (the quest book): " + (BotConfig.progressionGuide ? "on. Ask a bot \"what next?\" or /bot next." : "off (/bot guide on)."));
                return;
            }
            case "town": case "progress": case "doctor": case "voice":
                // the optional features (each off by default): FeatureCommands
                FeatureCommands.run(server, s, sub, a, admin(server, s));
                return;
            case "cancel": case "skip": {
                Bot b = bot(a, 1);
                String q = b.focusQuest;
                if (b.task != null) { b.task.stop(b); b.task = null; }
                b.nav.stop(); b.orders.clear();
                if (q != null) QuestBook.skip(b, q, 15);
                msg(s, b.name + " dropped what it was doing" + (q != null ? " (and leaves quest " + q + " for 15 minutes)" : "") + ".");
                return;
            }
            case "unstuck": {
                Bot b = bot(a, 1);
                if (b.task != null) b.task.stop(b);
                b.setTask(new com.mrmcclean.tekkitbots.act.Unstuck(), 96);
                msg(s, b.name + " is getting itself unstuck.");
                return;
            }
            case "quests": {
                if (a.length < 2) { for (Bot b : m.all()) msg(s, b.name + ": " + b.questState()); return; }
                Bot b = bot(a, 1);
                String how = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "";
                if (!admin(server, s) && !(s instanceof EntityPlayerMP && ((EntityPlayerMP) s).getUniqueID().equals(b.leader))) throw new CommandException("Only an admin or " + b.name + "'s teammate can do that.");
                switch (how) {
                    case "on": b.setQuestsOff(0); break;
                    case "off": b.setQuestsOff(-1); break;
                    case "pause": b.setQuestsOff(a.length > 3 ? Math.max(1, parseInt(a[3])) : 20); break;
                    case "": break;
                    default: throw new CommandException("/bot quests <name> [on|off|pause <minutes>]");
                }
                if (a.length > 4 || (how.equals("off") && a.length > 3)) {
                    com.mrmcclean.tekkitbots.Personality.Role r = Talk.roleIn("be " + a[a.length - 1].toLowerCase(Locale.ROOT));
                    if (r != null) { b.personality.role = r; b.roleGiven = true; }
                }
                if (!how.isEmpty() && !how.equals("on") && b.task != null && b.task.priority == 50) { b.task.stop(b); b.task = null; b.nav.stop(); }
                msg(s, b.name + " is " + b.questState() + ".");
                return;
            }
            case "pureai": {
                if (a.length > 1 && (a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("off") || a[1].equalsIgnoreCase("true") || a[1].equalsIgnoreCase("false"))) {
                    if (!admin(server, s)) throw new CommandException("Only an admin can toggle Pure-AI mode.");
                    boolean on = a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("true");
                    BotConfig.pureAiMode = on;
                    if (BotConfig.cfg != null) {
                        BotConfig.cfg.get("localmodel", "pureAiMode", true).set(on);
                        BotConfig.cfg.save();
                    }
                }
                msg(s, "[PureAI] 2-tier raw motor mode is " + (BotConfig.pureAiMode ? "ON (" + BotConfig.pureAiModel + ")" : "OFF (scripted)") + ".");
                return;
            }
            case "model":
                if (a.length == 2 && (a[1].equalsIgnoreCase("off") || a[1].equalsIgnoreCase("on"))) {
                    // /bot model off: no model, its graphics memory back to the path tracer; /bot model on: back again
                    if (!admin(server, s)) throw new CommandException("Only an admin can switch the model.");
                    boolean on = a[1].equalsIgnoreCase("on");
                    LocalModel.setOn(on);
                    msg(s, on ? "Bots' AI model on: checking " + LocalModel.model() + " (/bot model to see)." : "Bots' AI model off: scripted chat and plans, and its graphics memory is free for the path tracer.");
                    return;
                }
                if (a.length >= 3 && a[1].equalsIgnoreCase("use")) {
                    // swap the model without a restart: /bot model use <model> [url] [ollama|openai]; saved to the config
                    if (!admin(server, s)) throw new CommandException("Only an admin can change the model.");
                    LocalModel.use(a[2], a.length > 3 ? a[3] : null, a.length > 4 ? a[4] : null);
                    msg(s, "Switched to " + LocalModel.model() + " via " + LocalModel.api() + " at " + LocalModel.url() + ". Checking it now (/bot model to see).");
                    return;
                }
                msg(s, "Local model: " + (LocalModel.wanted() ? LocalModel.status : "off (localmodel mode, or servermodel on a dedicated server, in config/tekkitbots.cfg)") + ". Model " + LocalModel.model() + " via " + LocalModel.api() + " at " + LocalModel.url() + (LocalModel.wanted() ? ", " + LocalModel.waiting() + " waiting" : ""));
                if (admin(server, s) && a.length > 1 && a[1].equalsIgnoreCase("retry")) { LocalModel.start(); msg(s, "Checking again..."); }
                return;
        }
        if (!admin(server, s)) throw new CommandException("Only operators can do that.");
        switch (sub) {
            case "on": case "off": { // the whole bot system (towns, the guide, names go with it); saved
                m.setEnabled(sub.equals("on"));
                msg(s, sub.equals("on") ? "Bots on: " + m.all().size() + " in the world." : "Bots off: they've left (kept in the save; /bot on brings them back).");
                return;
            }
            case "spawn": case "add": {
                BlockPos at = s instanceof EntityPlayerMP ? new BlockPos(s.getPositionVector()) : null;
                Bot b = m.spawn(a.length > 1 ? a[1] : null, at);
                if (b == null) throw new CommandException("Couldn't add a bot (" + m.all().size() + " of " + BotConfig.maxBots + ", or that name's taken).");
                msg(s, "Added " + b.name + " (" + b.personality.describe() + ").");
                return;
            }
            case "remove": case "forget": {
                Bot b = bot(a, 1);
                m.remove(b, sub.equals("forget"));
                msg(s, sub.equals("forget") ? b.name + " is gone for good." : b.name + " left (back next time the world loads; /bot forget to delete).");
                return;
            }
            case "tp": {
                Bot b = bot(a, 1);
                if (!(s instanceof EntityPlayerMP) || b.entity == null) throw new CommandException("Can't.");
                EntityPlayerMP p = (EntityPlayerMP) s;
                if (b.entity.dimension != p.dimension) throw new CommandException(b.name + " is in another dimension.");
                b.entity.connection.setPlayerLocation(p.posX, p.posY, p.posZ, p.rotationYaw, 0);
                b.nav.stop();
                msg(s, b.name + " is here.");
                return;
            }
            case "export": {
                msg(s, BotRoster.exportBots(a.length > 1 ? a[1] : null, s.getName()));
                return;
            }
            case "import": {
                EntityPlayerMP p = s instanceof EntityPlayerMP ? (EntityPlayerMP) s : null;
                msg(s, BotRoster.importBots(p, a.length > 1 ? a[1] : null));
                return;
            }
            case "perm": {
                Bot b = bot(a, 1);
                if (a.length < 4) throw new WrongUsageException("/bot perm <name> <break|place|containers|trade|pvp> <true|false>");
                b.perms.put(a[2].toLowerCase(Locale.ROOT), Boolean.parseBoolean(a[3]));
                msg(s, b.name + ": " + a[2] + " = " + a[3]);
                return;
            }
            case "rollback": {
                Bot b = bot(a, 1);
                int minutes = a.length > 2 ? parseInt(a[2], 1, 100000) : 10;
                int n = Rollback.get().undo(b.uuid, minutes * 1200L);
                msg(s, "Put back " + n + " blocks " + b.name + " changed in the last " + minutes + " minutes.");
                return;
            }
            case "test":
                BotTest.start(server, s, a.length > 1 ? a[1] : "quick");
                return;
            default:
                throw new WrongUsageException("/bot help");
        }
    }

    private static Bot bot(String[] a, int i) throws CommandException {
        if (a.length <= i) throw new WrongUsageException("Which bot? /bot list");
        Bot b = BotManager.INSTANCE.byName(a[i]);
        if (b == null) throw new CommandException("No bot called " + a[i]);
        return b;
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] a, BlockPos pos) {
        if (a.length == 1) return getListOfStringsMatchingLastWord(a, "list", "status", "order", "help", "pvp", "model", "spawn", "remove", "forget", "tp", "export", "import", "perm", "rollback", "test");
        if (a.length == 2 && a[0].equals("pvp")) return getListOfStringsMatchingLastWord(a, "off", "bots", "all");
        if (a.length == 2 && !a[0].equals("spawn") && !a[0].equals("test") && !a[0].equals("model")) {
            List<String> n = new ArrayList<>();
            for (Bot b : BotManager.INSTANCE.all()) n.add(b.name);
            return getListOfStringsMatchingLastWord(a, n);
        }
        if (a.length == 3 && a[0].equals("perm")) return getListOfStringsMatchingLastWord(a, "break", "place", "containers", "trade", "pvp");
        if (a.length == 2 && a[0].equals("model")) return getListOfStringsMatchingLastWord(a, "off", "on", "use", "retry");
        return Collections.emptyList();
    }
}
