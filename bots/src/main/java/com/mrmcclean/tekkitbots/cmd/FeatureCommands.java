package com.mrmcclean.tekkitbots.cmd;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.town.Town;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;

import java.util.*;

/**
 * /bot town, /bot progress, /bot doctor, /bot voice: the optional features. "on" and "off" switch each one and save it
 * to config/tekkitbots.cfg (operators); with it off the rest says how to switch it on.
 */
final class FeatureCommands {
    private FeatureCommands() {}

    static final Map<String, String> KEY = new HashMap<>();
    static { KEY.put("town", "towns"); KEY.put("progress", "progressRun"); KEY.put("doctor", "machineDoctor"); KEY.put("voice", "voiceChat"); }

    static boolean on(String sub) {
        switch (sub) {
            case "town": return BotConfig.towns;
            case "progress": return BotConfig.progressRun;
            case "doctor": return BotConfig.machineDoctor;
            default: return BotConfig.voiceChat;
        }
    }

    static void run(MinecraftServer server, ICommandSender s, String sub, String[] a, boolean admin) throws CommandException {
        String how = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (how.equals("on") || how.equals("off")) {
            if (!admin) throw new CommandException("Only an admin can switch that.");
            BotConfig.setFeature(KEY.get(sub), how.equals("on"));
            CommandBot.msg(s, "Bot " + sub + " " + how + " (saved to config/tekkitbots.cfg).");
            return;
        }
        if (!on(sub)) { CommandBot.msg(s, "Bot " + sub + " is off. " + (admin ? "/bot " + sub + " on to switch it on." : "An admin can switch it on.")); return; }
        switch (sub) {
            case "town": town(server, s, how, a, admin); return;
            case "progress": com.mrmcclean.tekkitbots.progress.ProgressRun.command(server, s, how, a, admin); return;
            case "doctor": CommandBot.msg(s, "Machine help is on: look at a machine and ask a bot \"why isn't this working?\""); return;
            default: CommandBot.msg(s, com.mrmcclean.tekkitbots.voice.Voice.describe(server.getDataDirectory())); return;
        }
    }

    static void town(MinecraftServer server, ICommandSender s, String how, String[] a, boolean admin) throws CommandException {
        Town t = Town.get();
        switch (how) {
            case "": case "status": {
                CommandBot.msg(s, t.summary(server.getWorld(t.dim)));
                for (int i = Math.max(0, t.log.size() - 6); i < t.log.size(); i++) CommandBot.msg(s, "  " + t.log.get(i));
                return;
            }
            case "start": {
                if (!admin) throw new CommandException("Only an admin can found a town.");
                if (!(s instanceof EntityPlayerMP)) throw new CommandException("Stand where the town's centre should be.");
                EntityPlayerMP p = (EntityPlayerMP) s;
                List<Bot> who = new ArrayList<>();
                for (int i = 2; i < a.length; i++) { Bot b = BotManager.INSTANCE.byName(a[i]); if (b == null) throw new CommandException("No bot called " + a[i]); who.add(b); }
                if (who.isEmpty()) for (Bot b : BotManager.INSTANCE.all()) if (b.entity != null && b.dim() == p.dimension) who.add(b);
                if (who.isEmpty()) throw new CommandException("No bots here to found a town with.");
                t.found(p.world, p.world.getTopSolidOrLiquidBlock(new BlockPos(p)), who);
                CommandBot.msg(s, t.summary(p.world));
                return;
            }
            case "stop": {
                if (!admin) throw new CommandException("Only an admin can do that.");
                t.active = false; t.stopped = true; t.markDirty();
                CommandBot.msg(s, "The bots stop working on the town (its buildings stay).");
                return;
            }
            case "job": {
                if (a.length < 4) throw new CommandException("/bot town job <bot> <builder|farmer|miner|guard|trader>");
                if (!admin) throw new CommandException("Only an admin can do that.");
                Bot b = BotManager.INSTANCE.byName(a[2]);
                Town.Job j = Town.Job.of(a[3]);
                if (b == null || j == null) throw new CommandException("/bot town job <bot> <builder|farmer|miner|guard|trader>");
                t.jobs.put(b.name.toLowerCase(Locale.ROOT), j); t.markDirty();
                if (b.task != null && b.task.priority == 55) { b.task.stop(b); b.task = null; }
                CommandBot.msg(s, b.name + " is the town's " + j.word() + " now.");
                return;
            }
            default: throw new CommandException("/bot town [on|off|start [bots...]|stop|job <bot> <job>]");
        }
    }
}
