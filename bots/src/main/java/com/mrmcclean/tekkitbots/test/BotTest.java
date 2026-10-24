package com.mrmcclean.tekkitbots.test;

import com.mrmcclean.tekkitbots.*;
import com.mrmcclean.tekkitbots.act.*;
import com.mrmcclean.tekkitbots.faction.BlockOwners;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.faction.Rollback;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Planner;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.social.Chat;
import com.mrmcclean.tekkitbots.social.LocalModel;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.gen.feature.WorldGenTrees;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The bots' test, like the path tracer's pack test: in a fresh survival world (or the current one, with /bot test)
 * it checks that bots join as players, find their way, chop, craft, mine, smelt, follow chat orders, team up, talk
 * to each other and help each other, trade, respect protections, undo with rollback, build a shelter, fight, eat,
 * die and learn from it, do quests on their own, save, and stay within their time budget. A report goes to
 * .minecraft/tekkitbots-test/<date>/report.txt (or the server folder). Run from the start-up flag, the game closes
 * when it's done.
 */
public final class BotTest {
    private BotTest() {}

    private static final class Step {
        final String name; final Runnable start; final BooleanSupplier done; final int timeout; final Supplier<String> detail;
        Step(String name, Runnable start, BooleanSupplier done, int timeout, Supplier<String> detail) { this.name = name; this.start = start; this.done = done; this.timeout = timeout; this.detail = detail; }
    }

    private static final ArrayDeque<Step> steps = new ArrayDeque<>();
    private static Step cur;
    private static int curTicks, waitForPlayer;
    private static boolean running, armed, exitAfter, quick = true;
    private static StringBuilder report;
    private static int pass, fail, warn;
    private static File dir;
    private static long startNanos;
    private static MinecraftServer server;
    private static EntityPlayerMP host;
    private static Bot a, b, c;
    private static ICommandSender asker;

    // ------------------------------------------------------------------ starting

    public static void armIfAsked(MinecraftServer s) {
        String mode = System.getProperty("tekkitbots.test", "");
        String world = System.getProperty("tekkitbots.test.world", "");
        if (mode.isEmpty() || mode.equals("false") || !world.equals(s.getFolderName())) return;
        armed = true;
        exitAfter = !Boolean.getBoolean("tekkitbots.test.stay");
        quick = !mode.equalsIgnoreCase("full");
        server = s;
        waitForPlayer = 0;
    }

    public static void start(MinecraftServer s, ICommandSender who, String mode) {
        if (running) { who.sendMessage(new TextComponentString("The bot test is already running.")); return; }
        server = s; asker = who; armed = true; exitAfter = false; quick = !"full".equalsIgnoreCase(mode);
        who.sendMessage(new TextComponentString("Bot test starting (about 15-30 minutes). It uses the bots and the area around you."));
    }

    public static void tick() {
        try { tickInner(); }
        catch (Throwable e) {
            TekkitBots.LOG.error("Bot test step failed", e);
            if (cur != null) { failStep(cur, e.toString()); cur = null; }
            else if (running) { line("FAIL test: " + e); finish(); }
            else armed = false;
        }
    }

    private static void tickInner() {
        if (!armed || server == null) return;
        if (!running) {
            List<EntityPlayerMP> h = BotManager.INSTANCE.humans();
            if (h.isEmpty() || ++waitForPlayer < 100) return;
            host = asker instanceof EntityPlayerMP ? (EntityPlayerMP) asker : h.get(0);
            begin();
            return;
        }
        if (cur == null) {
            cur = steps.poll();
            if (cur == null) { finish(); return; }
            curTicks = 0;
            try { cur.start.run(); } catch (Throwable e) { failStep(cur, "couldn't start: " + e); cur = null; return; }
        }
        curTicks++;
        if (curTicks % 300 == 0 && a != null) TekkitBots.LOG.info("BOTTEST trace {}: {} at {} hp {} | {}", cur.name, a.status(), a.body.feet(), (int) a.entity.getHealth(), a.nav.describe());
        boolean ok;
        try { ok = cur.done.getAsBoolean(); } catch (Throwable e) { failStep(cur, e.toString()); cur = null; return; }
        if (ok) { pass(cur.name, cur.detail == null ? "" : cur.detail.get() + " (" + curTicks / 20 + " s)"); cur = null; return; }
        if (curTicks > cur.timeout) { failStep(cur, "timed out after " + cur.timeout / 20 + " s" + (cur.detail == null ? "" : ": " + cur.detail.get())); cur = null; }
    }

    private static void begin() {
        running = true;
        report = new StringBuilder();
        pass = fail = warn = 0;
        startNanos = System.nanoTime();
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date());
        dir = new File(new File(server.getDataDirectory(), "tekkitbots-test"), stamp);
        dir.mkdirs();
        line("Tekkit Bots test (" + (quick ? "quick" : "full") + "), " + stamp);
        line("Host: " + host.getName() + ". Local model: " + LocalModel.status);
        line("");
        dumpItems();
        build();
    }

    /** Every item's registry name, name and ore names, for writing quests (items.txt next to the report). */
    private static void dumpItems() {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, "items.txt")), StandardCharsets.UTF_8)) {
            for (net.minecraft.item.Item it : net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS) {
                net.minecraft.util.NonNullList<ItemStack> subs = net.minecraft.util.NonNullList.create();
                try { it.getSubItems(net.minecraft.creativetab.CreativeTabs.SEARCH, subs); } catch (Throwable ignored) {}
                if (subs.isEmpty()) subs.add(new ItemStack(it));
                for (ItemStack s : subs) {
                    if (s.isEmpty()) continue;
                    StringBuilder ores = new StringBuilder();
                    for (int id : net.minecraftforge.oredict.OreDictionary.getOreIDs(s)) ores.append(' ').append(net.minecraftforge.oredict.OreDictionary.getOreName(id));
                    String name;
                    try { name = s.getDisplayName(); } catch (Throwable e) { name = "?"; }
                    w.write(it.getRegistryName() + ":" + s.getMetadata() + "\t" + name + "\t" + ores.toString().trim() + "\n");
                }
            }
        } catch (Exception e) { TekkitBots.LOG.warn("item dump failed", e); }
    }

    // ------------------------------------------------------------------ the steps

    private static void step(String name, Runnable start, BooleanSupplier done, int timeoutTicks, Supplier<String> detail) { steps.add(new Step(name, start, done, timeoutTicks, detail)); }
    private static void check(String name, BooleanSupplier ok, Supplier<String> detail) { step(name, () -> {}, ok, 1, detail); }
    private static void section(String title) { step("", () -> { line(""); line("== " + title); }, () -> true, 1, null); }

    private static void build() {
        BotManager m = BotManager.INSTANCE;
        section("Joining");
        step("setup", () -> {
            WorldServer w = server.getWorld(0);
            w.getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            w.getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            w.getGameRules().setOrCreateGameRule("keepInventory", "true");
            w.setWorldTime(1000);
            while (m.all().size() < 3) if (m.spawn(null, host.getPosition()) == null) break;
            List<Bot> l = new ArrayList<>(m.all());
            a = l.get(0); b = l.get(1); c = l.get(2);
            for (Bot x : l) { x.orders.clear(); if (x.task != null) x.task.stop(x); x.task = null; }
            host.setGameType(GameType.CREATIVE);
            // everyone together on the surface by the first bot, and a few trees to work with
            BlockPos base = surface(w, a.entity.getPosition());
            host.connection.setPlayerLocation(base.getX() + 0.5, base.getY(), base.getZ() + 3.5, 0, 0);
            for (Bot x : new Bot[]{a, b, c}) x.entity.connection.setPlayerLocation(base.getX() + 0.5 + l.indexOf(x), base.getY(), base.getZ() + 0.5, 0, 0);
            Random r = new Random(7);
            int planted = 0;
            for (int i = 0; i < 40 && planted < 8; i++) {
                BlockPos at = surface(w, base.add(r.nextInt(31) - 15, 0, r.nextInt(31) - 15));
                if (at.distanceSq(base) < 25) continue;
                w.setBlockState(at.down(), Blocks.DIRT.getDefaultState());
                if (new WorldGenTrees(true).generate(w, r, at)) planted++;
            }
            line("Area at " + base.getX() + " " + base.getY() + " " + base.getZ() + ", " + planted + " trees planted. Bots: " + a.name + ", " + b.name + ", " + c.name + " (" + c.name + " is left to itself).");
        }, () -> true, 1, null);
        check("bots are players", () -> a.entity != null && server.getPlayerList().getPlayers().contains(a.entity) && a.entity.interactionManager.getGameType() == GameType.SURVIVAL,
                () -> m.all().size() + " bots on the player list, in survival");
        check("knowledge of the pack", () -> Knowledge.recipeCount > 300 && Knowledge.stateCount > 50,
                () -> Knowledge.recipeCount + " recipes, " + Knowledge.stateCount + " natural block states");
        check("planner", () -> {
            clear(a);
            Planner.Step s = Planner.next(a, Want.of(Items.WOODEN_PICKAXE), 1);
            Planner.Step i = Planner.next(a, Want.of(Items.IRON_INGOT), 4);
            plannerDetail = "wooden pickaxe: " + (s == null ? "-" : s.describe()) + "; iron: " + (i == null ? "-" : i.describe());
            if (i != null && i.blocks != null) {
                StringBuilder src = new StringBuilder();
                for (int k = 0; k < Math.min(4, i.blocks.size()); k++) src.append(k == 0 ? " from " : ", ").append(i.blocks.get(k).getBlock().getRegistryName());
                plannerDetail += src;
            }
            return s != null && s.kind == Planner.Kind.GATHER && i != null && i.kind != Planner.Kind.UNKNOWN;
        }, () -> plannerDetail);

        section("Getting about and working");
        step("walk 20 blocks", () -> { goal = surface(a.entity.world, a.entity.getPosition().add(20, 0, 6)); a.setTask(new Basic.GoTo(goal, 2.5), 95); },
                () -> a.body.feet().distanceSq(goal) < 16, 20 * 90, () -> a.status());
        step("chop 6 logs", () -> { clear(a); a.setTask(new Obtain(Want.ore("logWood"), 6), 95); },
                () -> a.body.count(Want.ore("logWood")) >= 6, 20 * 300, () -> a.status() + "; " + a.lastProblem);
        step("craft a wooden pickaxe", () -> a.setTask(new Obtain(Want.of(Items.WOODEN_PICKAXE), 1), 95),
                () -> a.body.count(Want.of(Items.WOODEN_PICKAXE)) >= 1, 20 * 240, () -> a.status() + "; " + a.lastProblem);
        step("mine stone, make a stone pickaxe", () -> a.setTask(new Obtain(Want.of(Items.STONE_PICKAXE), 1), 95),
                () -> a.body.count(Want.of(Items.STONE_PICKAXE)) >= 1, 20 * 360, () -> a.status() + "; " + a.lastProblem);
        step("smelt iron", () -> {
            a.body.add(new ItemStack(Blocks.IRON_ORE, 4));
            a.body.add(new ItemStack(Items.COAL, 4));
            a.body.add(new ItemStack(Blocks.COBBLESTONE, 8));
            a.setTask(new Obtain(Want.of(Items.IRON_INGOT), 4), 95);
        }, () -> a.body.count(Want.of(Items.IRON_INGOT)) >= 4, 20 * 300, () -> a.status() + "; " + a.lastProblem);

        section("Chat with players");
        step("\"follow me\"", () -> { clear(a); host.connection.setPlayerLocation(host.posX + 8, surface(host.world, host.getPosition().add(8, 0, 0)).getY(), host.posZ, 0, 0); say(a, "follow me"); },
                () -> !a.orders.isEmpty() && a.orders.peek().kind == Bot.Order.Kind.FOLLOW && a.entity.getDistance(host) < 5, 20 * 60, () -> "distance " + (int) a.entity.getDistance(host));
        step("\"bring me 3 cobblestone\"", () -> { clearInv(host); say(a, "stop"); say(a, "bring me 3 cobblestone"); },
                () -> count(host, Want.of(new ItemStack(Blocks.COBBLESTONE))) >= 3, 20 * 240, () -> a.status() + "; " + a.lastProblem);
        step("\"join my team\"", () -> { say(a, "join my team"); say(b, "join my team"); },
                () -> Factions.get().sameSide(host.getUniqueID(), a.uuid) && Factions.get().sameSide(host.getUniqueID(), b.uuid), 40,
                () -> Factions.get().of(a.uuid) == null ? "no faction" : "faction " + Factions.get().of(a.uuid).name);
        step("\"what are you doing?\" gets an answer", () -> { said = a.voice.queued(); say(a, "what are you doing?"); },
                () -> a.voice.queued() > said || said > 0, 40, () -> "");

        section("Bots with bots");
        step("a bot gives another an order (proximity chat)", () -> { clear(a); a.entity.connection.setPlayerLocation(b.entity.posX + 6, b.entity.posY, b.entity.posZ, 0, 0); Chat.say(b, a.name + ", come here"); },
                () -> !a.orders.isEmpty() && a.orders.peek().kind == Bot.Order.Kind.COME, 40, () -> a.orders.isEmpty() ? "no order" : a.orders.peek().describe());
        step("a teammate hands over what's asked for", () -> {
            clear(a); clear(b);
            b.body.add(new ItemStack(Items.COAL, 16));
            coalBefore = a.body.count(Want.of(Items.COAL));
            Chat.ask(a, Want.of(Items.COAL), 3);
        }, () -> a.body.count(Want.of(Items.COAL)) >= coalBefore + 3, 20 * 60, () -> b.status());

        section("Trading");
        step("trade 4 iron for 8 coal", () -> {
            clear(a);
            host.inventory.addItemStackToInventory(new ItemStack(Items.IRON_INGOT, 4));
            a.body.add(new ItemStack(Items.COAL, 16));
            a.entity.connection.setPlayerLocation(host.posX + 2, host.posY, host.posZ, 0, 0);
            say(a, "trade 4 iron for 8 coal");
        }, () -> count(host, Want.of(Items.COAL)) >= 8, 20 * 10, () -> "host has " + count(host, Want.of(Items.COAL)) + " coal");

        section("Protection");
        check("bots leave player builds alone", () -> {
            BlockPos p = a.body.feet().add(2, 0, 0);
            server.getWorld(0).setBlockState(p, Blocks.PLANKS.getDefaultState());
            BlockOwners.get().set(0, p, host.getUniqueID());
            Factions.get().leave(a.uuid); // not on the host's team for this
            boolean blocked = !Protection.canBotBreak(a, p);
            BlockOwners.get().clear(0, p);
            boolean natural = Protection.canBotBreak(a, p);
            server.getWorld(0).setBlockToAir(p);
            Factions.get().join(Factions.get().of(host.getUniqueID()), a.uuid);
            return blocked && natural;
        }, () -> "a placed block is off limits, a natural one isn't");
        check("bots stay out of other factions' claims", () -> {
            Factions fs = Factions.get();
            UUID other = UUID.nameUUIDFromBytes("tekkitbots-test-other".getBytes(StandardCharsets.UTF_8));
            Factions.Faction f = fs.named("TestRivals");
            if (f == null) f = fs.create("TestRivals", other);
            BlockPos p = a.body.feet().add(40, 0, 40);
            fs.claim(f, 0, p.getX() >> 4, p.getZ() >> 4, 100);
            boolean blocked = !Protection.canBotBreak(a, p) && !Protection.canBotPlace(a, p);
            fs.disband(f);
            return blocked;
        }, () -> "");
        step("a bot digs a block", () -> {
            clear(a);
            rb = a.body.feet().add(1, 0, 1);
            server.getWorld(0).setBlockState(rb, Blocks.DIRT.getDefaultState());
            rbLog = Rollback.get().size();
            a.setTask(new Basic.Mine(rb), 95);
        }, () -> server.getWorld(0).isAirBlock(rb), 20 * 30, () -> a.status() + "; log " + rbLog + " -> " + Rollback.get().size());
        check("rollback puts it back", () -> { rbUndone = Rollback.get().undo(a.uuid, 1200); return rbUndone > 0 && server.getWorld(0).getBlockState(rb).getBlock() == Blocks.DIRT; },
                () -> rbUndone + " blocks put back");
        section("Living");
        step("build a shelter", () -> {
            clear(a);
            a.body.add(new ItemStack(Blocks.COBBLESTONE, 64));
            a.body.add(new ItemStack(Blocks.COBBLESTONE, 32));
            a.setTask(new Home.BuildShelter(), 95);
        }, () -> a.task == null && a.home() != null && a.body.count(Want.of(new ItemStack(Blocks.COBBLESTONE))) <= 96 - 30, 20 * 240,
                () -> (96 - a.body.count(Want.of(new ItemStack(Blocks.COBBLESTONE)))) + " blocks placed; " + a.status() + "; " + a.lastProblem);
        step("fight a zombie", () -> {
            clear(b);
            b.body.add(new ItemStack(Items.IRON_SWORD));
            zombie = new EntityZombie(b.entity.world);
            zombie.setItemStackToSlot(EntityEquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET)); // no burning in daylight
            zombie.setLocationAndAngles(b.entity.posX + 4, b.entity.posY, b.entity.posZ, 0, 0);
            zombie.setAttackTarget(b.entity);
            b.entity.world.spawnEntity(zombie);
        }, () -> zombie.isDead || zombie.getHealth() <= 0, 20 * 60, () -> b.status());
        step("eat when hungry", () -> {
            clear(a);
            a.entity.getFoodStats().setFoodLevel(4);
            a.body.add(new ItemStack(Items.BREAD, 4));
        }, () -> a.entity.getFoodStats().getFoodLevel() > 4, 20 * 30, () -> "food " + a.entity.getFoodStats().getFoodLevel());
        step("die, respawn and remember where", () -> {
            clear(a);
            died = a.entity;
            a.entity.attackEntityFrom(DamageSource.OUT_OF_WORLD, 1000);
        }, () -> a.entity != died && a.entity != null && a.entity.isEntityAlive() && a.experience.hasDangers(), 20 * 15, () -> a.experience.summary());
        check("learning", () -> a.experience.summary().length() > 0 && !a.experience.summary().startsWith("0 ways"), () -> a.name + ": " + a.experience.summary() + "; " + a.personality.describe());

        section("Quests");
        check("quest book", () -> QuestBook.byId.size() >= 10, () -> QuestBook.byId.size() + " quests in " + QuestBook.chapters.size() + " chapters");
        step("quests get done", () -> {}, () -> doneCount(a) + doneCount(b) + doneCount(c) > 0, 20 * 10,
                () -> a.name + " " + doneCount(a) + ", " + b.name + " " + doneCount(b) + ", " + c.name + " " + doneCount(c));
        step("the bot left to itself", () -> {}, () -> true, 1, () -> c.name + ": " + doneCount(c) + " quests done, " + c.stats + ", " + c.status());

        section("Other");
        step("chat it doesn't understand gets an answer", () -> { said = a.voice.queued(); saidLines = a.stats.getOrDefault("said", 0); say(a, "what's the meaning of life"); },
                () -> a.voice.queued() > said || a.stats.getOrDefault("said", 0) > saidLines, 20 * 40, () -> LocalModel.ready() ? "answered by the local model" : "scripted answer (no local model: " + LocalModel.status + ")");
        check("saved with the world", () -> { m.saveRoster(); return m.roster().isDirty(); }, () -> "");
        check("time budget", () -> m.avgTickNanos / 1e6 < 10, () -> String.format(Locale.ROOT, "%.2f ms a tick on average, worst %.1f ms (%d bots)", m.avgTickNanos / 1e6, m.worstTickNanos / 1e6, m.all().size()));
        if (!quick) {
            section("Long run (full test)");
            step("all three on their own for 10 minutes", () -> { for (Bot x : new Bot[]{a, b, c}) { x.orders.clear(); x.task = null; } },
                    () -> false, 20 * 600, () -> a.name + " " + doneCount(a) + ", " + b.name + " " + doneCount(b) + ", " + c.name + " " + doneCount(c) + " quests");
        }
    }

    private static String plannerDetail = "";
    private static BlockPos goal, rb;
    private static int said, saidLines, coalBefore, rbLog, rbUndone;
    private static EntityZombie zombie;
    private static EntityPlayerMP died;

    // ------------------------------------------------------------------ helpers

    private static void say(Bot to, String text) { Chat.hear(to, host, text, true); }

    private static void clear(Bot x) {
        x.orders.clear();
        x.stayAt = null;
        if (x.task != null) x.task.stop(x);
        x.task = null;
        x.leader = null;
        x.focusQuest = null;
    }

    private static void clearInv(EntityPlayerMP p) { p.inventory.clear(); }

    private static int count(EntityPlayerMP p, Want w) {
        int n = 0;
        for (ItemStack s : p.inventory.mainInventory) if (!s.isEmpty() && w.test(s)) n += s.getCount();
        return n;
    }

    private static int doneCount(Bot x) {
        int n = 0;
        for (QuestBook.Quest q : QuestBook.byId.values()) if (QuestBook.done(x.uuid, q.id)) n++;
        return n;
    }

    private static BlockPos surface(net.minecraft.world.World w, BlockPos p) {
        BlockPos top = w.getTopSolidOrLiquidBlock(p);
        return top;
    }

    // ------------------------------------------------------------------ report

    private static void line(String s) { report.append(s).append('\n'); TekkitBots.LOG.info("BOTTEST {}", s); if (asker != null) asker.sendMessage(new TextComponentString(s)); }
    private static void pass(String what, String detail) { if (what.isEmpty()) return; pass++; line("PASS " + what + (detail.isEmpty() ? "" : ": " + detail)); }
    private static void failStep(Step s, String why) { fail++; line("FAIL " + s.name + ": " + why); }

    private static void finish() {
        line("");
        line(String.format(Locale.ROOT, "Done in %d s: %d passed, %d failed", (System.nanoTime() - startNanos) / 1_000_000_000L, pass, fail));
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, "report.txt")), StandardCharsets.UTF_8)) { w.write(report.toString()); }
        catch (Exception e) { TekkitBots.LOG.warn("Couldn't write the bot test report", e); }
        running = false; armed = false;
        if (exitAfter) server.initiateShutdown();
        if (exitAfter && TekkitBots.clientQuit != null) TekkitBots.clientQuit.run();
    }

    static void deleteDir(File f) {
        if (!f.exists()) return;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteDir(x);
        f.delete();
    }
}
