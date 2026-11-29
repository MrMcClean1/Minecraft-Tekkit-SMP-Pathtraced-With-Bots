package com.mrmcclean.tekkitbots.plan;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.act.*;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.social.LocalModel;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;

import java.util.*;
import java.util.function.Supplier;

/**
 * The language model picks what a bot does next. Every so often (and after something happens: a task failed, it
 * died, an order finished) the bot sends the model a short picture of its situation and a numbered list of things
 * it really could do now; the model answers in JSON with its pick, a reason, how to move and maybe a line to say.
 * The scripted side checks the pick and runs it: survival, players' orders and getting its things back always come
 * first, and with the model off, slow or wrong the fixed priorities carry on as before.
 */
public final class ModelPlanner {
    private ModelPlanner() {}

    static final String SYSTEM = "You decide what a Minecraft bot does next. You get its situation and a numbered list of options. "
            // staying alive spelled out: without it Gemma 4 12B kept exploring at 5 health at night (tools/bot-model-eval.ps1)
            + "Staying alive comes first: with low health, at night far from home, near hostile mobs or with no food, pick the option that fixes that "
            + "(heal, go home, take shelter, get food). Well underground counts as sheltered at night: no need to go home through the dark. "
            + "Then help a teammate. If the bot is stuck or blocked, pick getting unstuck or a route that avoids the obstacle. "
            + "Then work on its town duty (if in an active town; guards patrol at night while other town members shelter indoors) or advance its quest or job. "
            + "If a job or town task just failed, choose useful work that avoids the same obstacle. "
            + "Answer with JSON only: {\"pick\": <option number>, \"why\": <a few words>, \"move\": \"careful\"|\"normal\"|\"fast\", \"say\": <one short line in the bot's voice, or empty>}.";

    /** What the model picked, kept until it's done or a few minutes pass. */
    public static final class Plan {
        public final String label; public final Supplier<Task> make; public final long until; public final String why, move;
        Plan(String label, Supplier<Task> make, long until, String why, String move) { this.label = label; this.make = make; this.until = until; this.why = why; this.move = move; }
    }

    static final class Option { final String label; final Supplier<Task> make; Option(String l, Supplier<Task> m) { label = l; make = m; } }

    public static boolean enabled() {
        if (!BotConfig.modelPlanning || !LocalModel.ready()) return false;
        return !LocalModel.onServer() || BotConfig.serverModelPlanning;
    }

    /** Called from Bot.think when nothing more urgent is going on. Asks at most every planSeconds. */
    public static void maybeAsk(Bot b, long now, boolean event) {
        if (!enabled() || b.entity == null || b.planAsked) return;
        long gap = 20L * (LocalModel.onServer() ? Math.max(BotConfig.planSeconds, 60) : BotConfig.planSeconds);
        if (now - b.lastPlanAsk < (event && !LocalModel.onServer() ? 20 * 5 : gap)) return;
        b.lastPlanAsk = now;
        List<Option> opts = options(b);
        if (opts.size() < 2) return;
        StringBuilder u = new StringBuilder();
        u.append(situation(b)).append("\nOptions:\n");
        for (int i = 0; i < opts.size(); i++) u.append(i + 1).append(". ").append(opts.get(i).label).append('\n');
        EntityPlayer requester = b.entity;
        int dimension = b.dim();
        b.planAsked = true;
        LocalModel.ask(SYSTEM, u.toString(), 90, 0, null, a -> {
            b.planAsked = false;
            if (b.entity == requester && requester.isEntityAlive() && b.dim() == dimension && b.orders.isEmpty())
                take(b, opts, a);
        }, () -> b.planAsked = false);
    }

    static void take(Bot b, List<Option> opts, String answer) {
        try {
            String j = answer.substring(Math.max(0, answer.indexOf('{')), answer.lastIndexOf('}') + 1);
            JsonObject o = new JsonParser().parse(j).getAsJsonObject();
            int pick = o.get("pick").getAsInt() - 1;
            if (pick < 0 || pick >= opts.size()) return;
            b.planAnswers++;
            Option op = opts.get(pick);
            String why = o.has("why") ? o.get("why").getAsString() : "";
            String move = o.has("move") ? o.get("move").getAsString() : "normal";
            b.moveStyle = move.startsWith("care") ? 1 : move.startsWith("fast") ? 2 : 0;
            if (op.make == null) { b.plan = null; return; } // "carry on"
            b.plan = new Plan(op.label, op.make, b.entity.world.getTotalWorldTime() + 20 * 60 * 4, why, move);
            b.planCount++;
            if (Task.DEBUG) com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] model plan: {} ({}), move {}", b.name, op.label, why, move);
            String say = o.has("say") ? o.get("say").getAsString().trim() : "";
            if (!say.isEmpty() && say.length() < 140 && b.rand.nextFloat() < b.personality.chatty) b.say(LocalModel.clean(say));
        } catch (Exception ignored) {}
    }

    /** A few lines about where the bot is and how it's doing. */
    static String situation(Bot b) {
        StringBuilder s = new StringBuilder();
        s.append("Bot: ").append(b.name).append(", ").append(b.personality.describe()).append(".\n");
        s.append("Health ").append((int) b.entity.getHealth()).append("/20, food items ").append(b.body.count(b.body::isFood)).append(". ");
        boolean day = b.entity.world.isDaytime();
        s.append(b.entity.world.provider.isSurfaceWorld() ? (day ? "Day. " : "Night. ") : "");
        s.append("In ").append(com.mrmcclean.tekkitbots.travel.Dimensions.displayName(b.dim())).append(". ");
        BlockPos home = b.home();
        if (home != null) s.append((int) Math.sqrt(home.distanceSq(b.body.feet()))).append(" blocks from home. ");
        BlockPos f = b.body.feet();
        int below = b.surfaceY(f.getX(), f.getZ()) - f.getY();
        if (below > 6 && !b.entity.world.canSeeSky(f.up())) s.append("Underground, ").append(below).append(" blocks below the surface. ");
        if (b.visualUntil >= b.entity.world.getTotalWorldTime()) s.append("Recent bot-eye image: ").append(b.visualObservation).append(". ");
        int mobs = 0;
        for (EntityLivingBase e : b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(16), x -> x instanceof IMob && com.mrmcclean.tekkitbots.CompanionSenses.visible(b, x, 16))) mobs++;
        if (mobs > 0) s.append(mobs).append(" visible hostile mobs within 16 blocks. ");
        if (!"off".equals(BotConfig.pvpMode)) s.append("PvP mode is ").append(BotConfig.pvpMode).append(". ");
        com.mrmcclean.tekkitbots.town.Town town = com.mrmcclean.tekkitbots.town.Town.of(b);
        if (town != null) {
            com.mrmcclean.tekkitbots.town.Town.Job tj = town.jobOf(b);
            int built = 0;
            for (com.mrmcclean.tekkitbots.town.Town.Plot p : town.plots) if (p.built) built++;
            boolean hasMarket = b.entity.world.getBlockState(town.chest()).getBlock() instanceof net.minecraft.block.BlockChest;
            int tdist = (int) Math.sqrt(town.center.distanceSq(f));
            s.append("\nTown member (job: ").append(tj == null ? "none" : tj.word()).append("): ")
                    .append(built).append('/').append(town.plots.size()).append(" buildings up, market chest ")
                    .append(hasMarket ? "present" : "missing").append(", ").append(tdist).append(" blocks from town centre.");
        }
        s.append("\nDoing: ").append(b.task == null ? "nothing" : b.task.describe()).append(".");
        if (!b.lastProblem.isEmpty()) s.append(" Last problem: ").append(b.lastProblem).append(".");
        if (!b.nav.lastFailure.isEmpty() && !b.lastProblem.contains(b.nav.lastFailure)) s.append(" Last nav issue: ").append(b.nav.lastFailure).append(".");
        if (!b.outcomes.isEmpty()) s.append("\nRecently: ").append(String.join("; ", b.outcomes.subList(0, Math.min(4, b.outcomes.size())))).append(".");
        s.append("\nCarrying: ").append(com.mrmcclean.tekkitbots.social.Chat.inventoryLine(b));
        String lessons = b.talk.lessonsFor(b);
        if (!lessons.isEmpty()) s.append("\nLessons it learned: ").append(lessons);
        return s.toString();
    }

    /** Things it could really do now, each made into a task only if picked. */
    static List<Option> options(Bot b) {
        List<Option> o = new ArrayList<>();
        o.add(new Option("carry on with what it's doing" + (b.task == null ? " (nothing)" : " (" + b.task.describe() + ")"), null));
        String prob = (b.lastProblem + " " + b.nav.lastFailure).toLowerCase(Locale.ROOT);
        if (prob.contains("stuck") || prob.contains("no progress") || prob.contains("no way") || prob.contains("off the path") || prob.contains("blocked")) {
            o.add(new Option("get unstuck and move to clear ground", Unstuck::new));
        }
        com.mrmcclean.tekkitbots.town.Town town = com.mrmcclean.tekkitbots.town.Town.of(b);
        if (town != null) {
            com.mrmcclean.tekkitbots.town.Town.Job tj = town.jobOf(b);
            long now = b.entity.world.getTotalWorldTime();
            if (tj != null && b.townReady(now)) {
                o.add(new Option("work on town " + tj.word() + " duty", () -> com.mrmcclean.tekkitbots.town.TownJobs.next(b, b.entity.world.getTotalWorldTime())));
            }
            if (!b.entity.world.isDaytime() && tj != com.mrmcclean.tekkitbots.town.Town.Job.GUARD) {
                com.mrmcclean.tekkitbots.town.Town.Plot sh = town.shelter(b.body.feet());
                if (sh != null) o.add(new Option("take shelter inside a town building for the night", () -> new com.mrmcclean.tekkitbots.town.TownJobs.Shelter(sh)));
            }
        }
        if (!b.questsOff() && !b.questsPaused) {
            String q = QuestBook.peekNext(b);
            if (q != null) o.add(new Option("work on the quest " + q, () -> QuestBook.nextTaskFor(b)));
        }
        if (b.roleGiven) o.add(new Option("do its job as the team's " + b.personality.role.name().toLowerCase(Locale.ROOT), b::roleJobTask));
        if (b.body.count(b.body::isFood) < 3) o.add(new Option("get some food", () -> new Obtain(Want.food(), 6)));
        if (b.home() != null && b.home().distanceSq(b.body.feet()) > 24 * 24) o.add(new Option("go home", () -> new Basic.GoTo(b.home(), 3)));
        if (b.home() == null) o.add(new Option("build a shelter to live in", Home.BuildShelter::new));
        if (town == null && b.home() != null && b.dim() == 0) {
            o.add(new Option("expand personal base (barn, greenhouse, watchtower, or bridge)", () -> {
                int built = b.stats.getOrDefault("routineHouses", 0);
                String[] kinds = {"house", "barn", "greenhouse", "watchtower", "tower", "wall", "bridge", "castle"};
                String kind = kinds[built % kinds.length];
                int[][] ring = {{12, 0}, {-14, 0}, {0, -14}, {14, 14}, {-14, -14}, {14, -14}, {-14, 14}, {22, 0}};
                int[] off = ring[built % ring.length];
                b.stats.put("routineHouses", built + 1);
                BlockPos at = b.entity.world.getTopSolidOrLiquidBlock(b.home().add(off[0], 0, off[1]));
                return new Construct.BuildPlan(Blueprint.of(kind, kind.equals("wall") ? 11 : kind.equals("bridge") ? 7 : 0), at, built & 3);
            }));
            if ("off".equals(BotConfig.pvpMode)) {
                Task trade = Routines.socialTradeTask(b);
                if (trade != null) o.add(new Option("visit a nearby independent bot to trade supplies", () -> trade));
            }
        }
        o.add(new Option("explore for new places and resources", () -> new Explore(96)));
        // on the Moon or Mars without this place's dungeon schematics: the raid (a boss fight) is a choice of its own
        // (not again straight after a raid failed: the logs had one retried two thousand times)
        boolean raidFailed = false;
        for (int i = 0; i < Math.min(6, b.outcomes.size()); i++) raidFailed |= b.outcomes.get(i).startsWith("raiding a dungeon") && b.outcomes.get(i).contains("failed");
        if (!raidFailed && com.mrmcclean.tekkitbots.travel.Rockets.isRocketDim(b.dim()))
            for (net.minecraft.item.ItemStack l : Dungeons.lootItems())
                if (Dungeons.placeFor(l) == b.dim() && b.body.count(x -> x.isItemEqual(l)) == 0) {
                    o.add(new Option("raid this place's dungeon for its rocket schematics (a boss fight: only well armed and fed)", Dungeons.Raid::new));
                    break;
                }
        if (b.entity.getHealth() < 14) o.add(new Option("rest somewhere safe and heal", () -> b.home() != null ? new Basic.GoTo(b.home(), 2) : new Basic.Wait(20 * 30, "resting to heal")));
        if (!b.entity.world.isDaytime() && b.memory.place("bed", b.dim()) != null) o.add(new Option("go to bed", Home.Sleep::new));
        // a teammate in trouble
        for (EntityPlayer p : b.entity.world.playerEntities) {
            if (p == b.entity || p.getHealth() > 8 || p.getDistanceSq(b.entity) > 64 * 64) continue;
            if (!Factions.get().sameSide(p.getUniqueID(), b.uuid) && !p.getUniqueID().equals(b.leader)) continue;
            final UUID id = p.getUniqueID();
            o.add(new Option("go help " + p.getName() + " (health " + (int) p.getHealth() + ")", () -> new Basic.Follow(id, 3, 20 * 60)));
            break;
        }
        return o;
    }
}
