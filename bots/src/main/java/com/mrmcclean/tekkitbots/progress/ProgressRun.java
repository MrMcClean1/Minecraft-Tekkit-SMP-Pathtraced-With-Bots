package com.mrmcclean.tekkitbots.progress;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.travel.Dimensions;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.*;

/**
 * Unattended progression run (optional, BotConfig.progressRun): one bot plays the quest book on its own, from punching
 * trees toward the Galacticraft rocket, and every step goes to .minecraft/tekkitbots-speedrun.log with its time.
 * Quests the bots know no way to do (a machine they can't run yet, a place they can't reach) are skipped at the start
 * and listed with the reason. /bot progress replays the log as a summary, also after a restart.
 *
 * Log lines: seconds since the start, a tab, a kind (START, SKIP, QUEST, DONE, PROBLEM, DIED, END), a tab, the text.
 */
public final class ProgressRun {
    private ProgressRun() {}

    static String botName;
    static long startMs, lastSecond, idleSince;
    static String lastQuest = "", lastProblem = "";
    static int lastDeaths;
    static final Set<String> doneSeen = new HashSet<>();
    static boolean registered;
    public static final List<String> skipped = new ArrayList<>();

    public static boolean running() { return botName != null; }
    public static String botName() { return botName; }

    public static File logFile() { return new File(BotManager.INSTANCE.server().getDataDirectory(), "tekkitbots-speedrun.log"); }

    public static void command(MinecraftServer server, ICommandSender s, String how, String[] a, boolean admin) throws CommandException {
        switch (how) {
            case "start": {
                if (!admin) throw new CommandException("Only an admin can start a run.");
                if (a.length < 3) throw new CommandException("/bot progress start <bot>");
                Bot b = BotManager.INSTANCE.byName(a[2]);
                if (b == null || b.entity == null) throw new CommandException("No bot called " + a[2]);
                start(b);
                s.sendMessage(new TextComponentString(b.name + " starts the run (" + skipped.size() + " quests skipped as impossible for now). /bot progress to see how it's going."));
                return;
            }
            case "stop":
                if (!admin) throw new CommandException("Only an admin can stop the run.");
                stop("stopped by " + s.getName());
                s.sendMessage(new TextComponentString("Run stopped."));
                return;
            default:
                for (String l : summary()) s.sendMessage(new TextComponentString(l));
        }
    }

    /** Starts the run with this bot: a fresh log, impossible quests skipped and listed, quests on. */
    public static void start(Bot b) {
        if (!registered) { MinecraftForge.EVENT_BUS.register(new ProgressRun.Ticker()); registered = true; }
        botName = b.name;
        startMs = System.currentTimeMillis();
        lastSecond = 0; idleSince = 0; lastQuest = ""; lastProblem = ""; lastDeaths = b.stats.getOrDefault("deaths", 0);
        doneSeen.clear(); skipped.clear();
        try { Files.write(logFile().toPath(), new byte[0]); } catch (Exception e) { TekkitBots.LOG.warn("Couldn't start the speedrun log", e); }
        for (QuestBook.Quest q : QuestBook.byId.values()) if (QuestBook.done(b.uuid, q.id)) doneSeen.add(q.id);
        log("START", b.name + " on " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date()) + ", " + doneSeen.size() + " quests already done");
        for (Map.Entry<String, String> e : impossible().entrySet()) {
            QuestBook.skip(b, e.getKey(), 60 * 24 * 365);
            skipped.add(e.getKey());
            log("SKIP", e.getKey() + ": " + e.getValue());
        }
        b.orders.clear();
        b.plan = null;
        if (b.task != null) { b.task.stop(b); b.task = null; }
        b.setQuestsOff(0);
        b.questsPaused = false;
    }

    public static void stop(String why) {
        if (botName == null) return;
        log("END", why + "; " + (doneSeen.size()) + " quests done");
        botName = null;
    }

    /** Quests with a task the bots know no way to do yet, and why (the same test as the bot test's coverage check). */
    public static Map<String, String> impossible() {
        Map<String, String> out = new LinkedHashMap<>();
        for (QuestBook.Quest q : QuestBook.byId.values()) {
            if (!q.usable) continue;
            for (QuestBook.QTask t : q.tasks) {
                if (t.want != null && !t.want.example.isEmpty() && Knowledge.cost(t.want.example) == Double.POSITIVE_INFINITY && !anyKnown(t.want)) {
                    out.put(q.id, t.describe() + ": " + Knowledge.whyNot(t.want.example));
                    break;
                }
                if (t.type.equals("visit") && t.dim != 0 && !Dimensions.canTravelTo(t.dim)) { out.put(q.id, t.describe() + ": can't travel there"); break; }
            }
        }
        // quests that need a skipped one can't come up either: list them once, with what blocks them
        boolean more = true;
        while (more) {
            more = false;
            for (QuestBook.Quest q : QuestBook.byId.values()) {
                if (!q.usable || out.containsKey(q.id)) continue;
                for (String r : q.requires) if (out.containsKey(r)) { out.put(q.id, "needs " + r + " first"); more = true; break; }
            }
        }
        return out;
    }

    static boolean anyKnown(Want w) {
        for (net.minecraft.item.Item it : net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS) {
            ItemStack s = new ItemStack(it);
            if (w.test(s) && Knowledge.cost(s) < Double.POSITIVE_INFINITY) return true;
        }
        return false;
    }

    public static final class Ticker {
        @SubscribeEvent public void tick(TickEvent.ServerTickEvent e) {
            if (e.phase != TickEvent.Phase.END || botName == null) return;
            try { ProgressRun.tick(); } catch (Throwable t) { TekkitBots.LOG.warn("Speedrun log", t); }
        }
    }

    static void tick() {
        long sec = (System.currentTimeMillis() - startMs) / 1000;
        if (sec == lastSecond) return;
        lastSecond = sec;
        Bot b = BotManager.INSTANCE.byName(botName);
        if (b == null || b.entity == null) return;
        // the run follows the quest book: the model's own picks (priority 52, above quests) wait until it's over
        b.plan = null;
        if (b.task != null && b.task.priority == 52) { b.task.stop(b); b.task = null; }
        int total = 0;
        for (QuestBook.Quest q : QuestBook.byId.values()) {
            if (!q.usable) continue;
            total++;
            if (!doneSeen.contains(q.id) && QuestBook.done(b.uuid, q.id)) { doneSeen.add(q.id); log("DONE", q.id + " \"" + q.title + "\" (" + doneSeen.size() + " of " + total + ")"); }
        }
        String fq = b.focusQuest == null ? "" : b.focusQuest;
        if (!fq.isEmpty() && !fq.equals(lastQuest)) { QuestBook.Quest q = QuestBook.byId.get(fq); log("QUEST", fq + " \"" + (q == null ? fq : q.title) + "\""); }
        lastQuest = fq;
        if (!b.lastProblem.isEmpty() && !b.lastProblem.equals(lastProblem)) log("PROBLEM", b.lastProblem);
        lastProblem = b.lastProblem;
        int deaths = b.stats.getOrDefault("deaths", 0);
        if (deaths > lastDeaths) log("DIED", "at " + b.body.feet());
        lastDeaths = deaths;
        // nothing left it can do: the run is over
        if (b.focusQuest == null && b.task == null) { if (idleSince == 0) idleSince = sec; else if (sec - idleSince > 120) stop("no quest left it can do"); }
        else idleSince = 0;
    }

    static void log(String kind, String text) {
        long sec = startMs == 0 ? 0 : (System.currentTimeMillis() - startMs) / 1000;
        String line = sec + "\t" + kind + "\t" + text + System.lineSeparator();
        TekkitBots.LOG.info("SPEEDRUN {} {} {}", clock(sec), kind, text);
        try { Files.write(logFile().toPath(), line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
        catch (Exception e) { TekkitBots.LOG.warn("Couldn't write the speedrun log", e); }
    }

    static String clock(long sec) { return String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60); }

    /** The log read back: start, splits for each quest done, skipped quests, problems, deaths and the end. */
    public static List<String> summary() {
        List<String> out = new ArrayList<>();
        List<String> lines;
        try { lines = Files.readAllLines(logFile().toPath(), StandardCharsets.UTF_8); } catch (Exception e) { out.add("No speedrun log yet (/bot progress start <bot>)."); return out; }
        int done = 0, skip = 0, problems = 0, deaths = 0; long last = 0, prevSplit = 0, slowest = 0; String slowName = "", start = "", end = "";
        List<String> splits = new ArrayList<>(), skips = new ArrayList<>();
        for (String l : lines) {
            String[] p = l.split("\t", 3);
            if (p.length < 3) continue;
            long t; try { t = Long.parseLong(p[0]); } catch (NumberFormatException e) { continue; }
            last = Math.max(last, t);
            switch (p[1]) {
                case "START": start = p[2]; break;
                case "SKIP": skip++; if (skips.size() < 12) skips.add(p[2]); break;
                case "DONE": done++; splits.add(clock(t) + " (+" + clock(t - prevSplit) + ") " + p[2]); if (t - prevSplit > slowest) { slowest = t - prevSplit; slowName = p[2]; } prevSplit = t; break;
                case "PROBLEM": problems++; break;
                case "DIED": deaths++; break;
                case "END": end = p[2]; break;
            }
        }
        out.add("Speedrun: " + start + (running() ? " (running)" : end.isEmpty() ? "" : " - ended: " + end));
        out.add(done + " quests in " + clock(last) + ", " + deaths + " deaths, " + problems + " problems, " + skip + " skipped as impossible" + (slowName.isEmpty() ? "" : "; slowest: " + slowName + " (" + clock(slowest) + ")"));
        for (int i = Math.max(0, splits.size() - 8); i < splits.size(); i++) out.add("  " + splits.get(i));
        if (!skips.isEmpty()) { out.add("Skipped (no way yet):"); for (String s : skips) out.add("  " + s); if (skip > skips.size()) out.add("  ... and " + (skip - skips.size()) + " more (full list in tekkitbots-speedrun.log)"); }
        return out;
    }

    /** For the bot test: how many lines of each kind the log has. */
    public static Map<String, Integer> kinds() {
        Map<String, Integer> m = new HashMap<>();
        try { for (String l : Files.readAllLines(logFile().toPath(), StandardCharsets.UTF_8)) { String[] p = l.split("\t", 3); if (p.length == 3) m.merge(p[1], 1, Integer::sum); } } catch (Exception ignored) {}
        return m;
    }
}
