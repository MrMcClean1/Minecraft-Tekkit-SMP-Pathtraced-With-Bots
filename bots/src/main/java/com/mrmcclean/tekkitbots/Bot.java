package com.mrmcclean.tekkitbots;

import com.mrmcclean.tekkitbots.act.*;
import com.mrmcclean.tekkitbots.faction.BlockOwners;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Knowledge;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.quest.QuestBook;
import com.mrmcclean.tekkitbots.social.Chat;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockFurnace;
import net.minecraft.block.BlockWorkbench;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IEntityOwnable;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;
import java.util.function.Predicate;

/**
 * One bot's mind: who it is, what it remembers, what it's been told to do, and the task it's doing. think() picks
 * the task (staying alive first, then fights, orders from players, sleep, helping its team, its quests, and
 * exploring); control() runs that task every tick, which steers the body.
 */
public final class Bot {
    public final String name;
    public final UUID uuid;
    public Personality personality = new Personality();
    public final Memory memory = new Memory();
    public final Experience experience = new Experience();
    public final Body body = new Body(this);
    public final Navigator nav = new Navigator(this);
    public final Keys keys = new Keys();
    public final com.mrmcclean.tekkitbots.act.PureAiMotor.State pureAi = new com.mrmcclean.tekkitbots.act.PureAiMotor.State();
    public final Random rand;
    public EntityPlayerMP entity;
    public int deadTicks;

    public Task task;
    public final Deque<Order> orders = new ArrayDeque<>();
    public final Set<Long> owned = new HashSet<>();
    public final Map<String, Boolean> perms = new HashMap<>();
    public final Map<UUID, Integer> opinion = new HashMap<>(); // -100..100 per player
    private final Map<UUID, Long> hitBy = new HashMap<>();
    public static java.util.function.BiConsumer<Bot, java.io.File> eyeCapture;
    public String visualObservation = "";
    public long visualUntil = -1;
    private long lastCapture;
    public final CompanionSenses senses = new CompanionSenses();
    public UUID leader;           // who it's teamed up with / following
    public String lastProblem = "";
    public final Map<String, Integer> stats = new HashMap<>();
    private long lastThink, lastScan, lastEat, lastIdleChat, lastHomeCheck;
    private int errors;
    private long lastFavour;

    private EntityPlayer w2(UUID id) { return entity.world.getPlayerEntityByUUID(id); }
    public final Chat.Voice voice = new Chat.Voice(this);
    public final com.mrmcclean.tekkitbots.social.Talk talk = new com.mrmcclean.tekkitbots.social.Talk(this);
    /** A player gave it a job ("you're our miner"): it puts time into that job between quests. */
    public boolean roleGiven;
    /** The last thing it said out loud. */
    public volatile String lastLine = "";
    /** Until when what it says counts as a reply (a player spoke to it): botChat=replies lets only those through. */
    public long replyUntil;
    /** Infinite progression (plan.Routines): which routine is next, and when the next round may start. */
    public int routineStep; public long routineRest;
    /** When it last took a share of a group order ("2 of you farm wood"). */
    public long lastGroupOrder = -100000;
    private Task townTask;
    private long retryTownAt;
    private int townFails;
    public boolean townReady(long now) { return now >= retryTownAt; }
    private long lastRoleJob = -100000, lastLowHealth;
    public BlockPos stayAt;
    public String focusQuest;
    private BlockPos unstuck;
    /** The dimension it's on its way to through a portal (portals refuse bots that aren't). */
    public Integer travelling;
    /** Set while something (the bot test, an admin) wants it to leave its quests alone. */
    public boolean questsPaused;
    /** Its last death, until it has been back for its things. */
    public com.mrmcclean.tekkitbots.act.Recover.Death lastDeath;
    /** The model's latest pick (plan.ModelPlanner), and how it said to move: 0 normal, 1 careful, 2 fast. */
    public com.mrmcclean.tekkitbots.plan.ModelPlanner.Plan plan;
    public boolean planAsked; public long lastPlanAsk = -100000; public int planCount, planAnswers, moveStyle;
    /** The last few things it tried and how they went, for the model. */
    public final java.util.LinkedList<String> outcomes = new java.util.LinkedList<>();
    private BlockPos watchPos; private long watchAt, lastNavActive;
    /** Players took it off quests: until this time (ms since epoch), Long.MAX_VALUE for good, 0 when it's on them. */
    public long questsOffUntil;
    public boolean questsOff() {
        if (questsOffUntil != 0 && questsOffUntil != Long.MAX_VALUE && System.currentTimeMillis() >= questsOffUntil) { questsOffUntil = 0; say("Break's over, back to the quests."); }
        return questsOffUntil != 0;
    }
    /** Take it off quests for this many minutes (0: back on them, negative: for good). */
    public void setQuestsOff(int minutes) { questsOffUntil = minutes == 0 ? 0 : minutes < 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes * 60000L; }
    public String questState() {
        if (!questsOff()) return "on quests";
        if (questsOffUntil == Long.MAX_VALUE) return "off quests for good" + (roleGiven ? " (full-time " + personality.role.name().toLowerCase(java.util.Locale.ROOT) + ")" : "");
        return "off quests for " + Math.max(1, (questsOffUntil - System.currentTimeMillis()) / 60000) + " more min";
    }
    private int lastDim, arrivalCheck = -1, arrivedFrom;
    private long lastExploreFail = -100000, lastExploreLog = -100000;

    public Bot(String name, UUID uuid) { this.name = name; this.uuid = uuid; this.rand = new Random(uuid.getLeastSignificantBits()); }

    /** Something a player asked for. */
    public static final class Order {
        public enum Kind { FOLLOW, STAY, COME, HOME, OBTAIN, GIVE, EXPLORE, BUILD, BASE, HELP, SLEEP, FREE, PLAN, FARM }
        public final Kind kind; public final UUID from; public Want want; public int count; public boolean deliver;
        /** PLAN: what to build and where; FARM: the field's middle. */
        public com.mrmcclean.tekkitbots.plan.Blueprint plan; public net.minecraft.util.math.BlockPos at; public int facing;
        public Order(Kind kind, UUID from) { this.kind = kind; this.from = from; }
        public String describe() {
            switch (kind) {
                case OBTAIN: return (deliver ? "bring " : "get ") + count + " " + want.name();
                case GIVE: return "give " + count + " " + want.name();
                default: return kind.name().toLowerCase();
            }
        }
    }

    public void attach(EntityPlayerMP p) { entity = p; senses.lastDirection = null; visualUntil = -1; if (lastDim == 0) lastDim = p.dimension; }
    public int dim() { return entity.world.provider.getDimension(); }
    public boolean perm(String what) { return perms.getOrDefault(what, true) && !(what.equals("pvp") && !BotConfig.pvp); }

    // ------------------------------------------------------------------ every tick: run the task

    public void control() {
        keys.clear();
        if (entity.isPlayerSleeping()) { applyKeys(); return; }
        // 100: stuck inside an opaque block (falling sand/gravel or quarry wall): break out immediately every tick
        if (entity.isEntityInsideOpaqueBlock()) {
            BlockPos head = new BlockPos(entity.posX, entity.posY + entity.getEyeHeight(), entity.posZ);
            BlockPos feet = body.feet();
            if (!entity.world.isAirBlock(head) && com.mrmcclean.tekkitbots.faction.Protection.canBotBreak(this, head) && !head.equals(unstuck)) {
                unstuck = head; body.startBreaking(head);
            } else if (!entity.world.isAirBlock(feet) && !Terrain.passable(entity.world, feet) && com.mrmcclean.tekkitbots.faction.Protection.canBotBreak(this, feet) && !feet.equals(unstuck)) {
                unstuck = feet; body.startBreaking(feet);
            }
            if (entity.hurtTime > 0 && BotConfig.unstuckTeleport) {
                BlockPos out = com.mrmcclean.tekkitbots.act.Unstuck.safeSpot(this, 6);
                if (out == null) out = com.mrmcclean.tekkitbots.act.Unstuck.safeSpot(this, 16);
                if (out != null) {
                    entity.connection.setPlayerLocation(out.getX() + 0.5, out.getY(), out.getZ() + 0.5, entity.rotationYaw, 0);
                    unstuck = null;
                }
            }
            keys.jump = true;
            applyKeys();
            return;
        }
        unstuck = null;
        if ((BotConfig.pureAiMode || (BotConfig.selectiveMicroAi && com.mrmcclean.tekkitbots.act.PureAiMotor.shouldTakeMicroControl(this)))
                && com.mrmcclean.tekkitbots.act.PureAiMotor.tick(this)) {
            applyKeys();
            return;
        }
        Task active = task;
        if (active != null) {
            Task.Status s;
            long t0 = System.nanoTime();
            try { s = active.tick(this); }
            catch (Throwable e) { error("task " + active.describe(), e); s = Task.Status.FAILED; active.failure = e.toString(); }
            Task leaf = task == null ? null : task.leaf();
            if (leaf != null) BotManager.INSTANCE.timeSpent.merge(leaf.getClass().getSimpleName(), System.nanoTime() - t0, Long::sum);
            if (s != Task.Status.RUNNING && (task == active || task == null)) taskEnded(active, s);
        }
        applyKeys();
    }

    private void applyKeys() {
        entity.moveForward = keys.forward;
        entity.moveStrafing = keys.strafe;
        entity.setJumping(keys.jump);
        entity.setSneaking(keys.sneak);
    }

    private void taskEnded(Task t, Task.Status s) {
        nav.stop();
        task = null;
        outcomes.addFirst(t.describe() + ": " + (s == Task.Status.FAILED ? "failed (" + t.failure + ")" : "done"));
        while (outcomes.size() > 6) outcomes.removeLast();
        stats.merge(s == Task.Status.FAILED ? "failed" : "done", 1, Integer::sum);
        if (s == Task.Status.FAILED && !lastDenied.isEmpty() && entity.world.getTotalWorldTime() - lastDeniedSaid > 20 * 60 * 5) { lastDeniedSaid = entity.world.getTotalWorldTime(); say("I left something alone: " + lastDenied + "."); lastDenied = ""; }
        if (s == Task.Status.FAILED) {
            lastProblem = t.failure;
            if (t == townTask) {
                townFails = Math.min(townFails + 1, 5);
                retryTownAt = entity.world.getTotalWorldTime() + 20L * 60 * Math.min(5, townFails);
            }
            if (t.priority >= 50) com.mrmcclean.tekkitbots.plan.ModelPlanner.maybeAsk(this, entity.world.getTotalWorldTime(), true);
            if (t instanceof Explore) lastExploreFail = entity.world.getTotalWorldTime();
            if (!(t instanceof Explore) || entity.world.getTotalWorldTime() - lastExploreLog > 1200) {
                if (t instanceof Explore) lastExploreLog = entity.world.getTotalWorldTime();
                TekkitBots.LOG.info("{} gave up {}: {}", name, t.describe(), t.failure);
            }
            Order o = orders.peek();
            if (o != null && t instanceof OrderTask && ((OrderTask) t).order == o) {
                orders.poll();
                voice.orderFailed(o, t.failure);
            }
        } else {
            if (t == townTask) townFails = 0;
            Order o = orders.peek();
            if (o != null && t instanceof OrderTask && ((OrderTask) t).order == o && o.kind != Order.Kind.FOLLOW && o.kind != Order.Kind.STAY) {
                orders.poll();
                voice.orderDone(o);
            }
        }
    }

    /** The nearest such block a teammate (a bot on the same side, same dimension) remembers seeing, if it's still there. */
    public BlockPos teamKnows(java.util.function.Predicate<net.minecraft.block.state.IBlockState> what, BlockPos from, double r) {
        com.mrmcclean.tekkitbots.faction.Factions fs = com.mrmcclean.tekkitbots.faction.Factions.get();
        BlockPos best = null; double bd = r * r;
        for (Bot o : BotManager.INSTANCE.all()) {
            if (o == this || o.entity == null || o.dim() != dim() || !fs.sameSide(o.uuid, uuid)) continue;
            BlockPos p = o.memory.nearest(dim(), what, from, r);
            if (p == null || p.distanceSq(from) >= bd) continue;
            if (entity.world.isBlockLoaded(p) && !what.test(entity.world.getBlockState(p))) { o.memory.forgetAt(dim(), p); continue; }
            best = p; bd = p.distanceSq(from);
        }
        return best;
    }

    public void setTask(Task t, int priority) {
        if (task != null) task.stop(this);
        nav.stop();
        lastDenied = ""; // only what stopped this task gets explained
        t.priority = priority;
        task = t;
        townTask = null;
    }

    // ------------------------------------------------------------------ every few ticks: decide

    public void think(long now) {
        if (now - lastThink < BotConfig.thinkInterval) return;
        lastThink = now;
        if (entity.isPlayerSleeping()) { if (entity.world.isDaytime()) entity.wakeUpPlayer(false, true, true); return; }
        if (now - lastScan >= BotConfig.scanInterval) { lastScan = now; look(); }
        if (eyeCapture != null && BotConfig.visionBots.contains(name) && now - lastCapture >= 60 &&
                com.mrmcclean.tekkitbots.social.LocalModel.ready() && "ollama".equalsIgnoreCase(BotConfig.llmApi)) {
            lastCapture = now;
            eyeCapture.accept(this, null);
        }
        if (now % 20 == 0 && dim() != 0 && com.mrmcclean.tekkitbots.travel.Rockets.tier(dim()) > 0)
            com.mrmcclean.tekkitbots.travel.Rockets.suitUp(this);
        body.wearBestArmour();
        voice.tick(now);
        if (arrivalCheck >= 0 && arrivalCheck-- % 10 == 0) noteArrivalPortal();
        talk.tick();
        if (entity.getHealth() <= 6 && now - lastLowHealth > 2400) { lastLowHealth = now; voice.event("lowHealth", ""); }

        // 100: stuck in a block (sand or gravel fell on it): dig its head free
        if (entity.isEntityInsideOpaqueBlock()) {
            BlockPos head = new BlockPos(entity.posX, entity.posY + entity.getEyeHeight(), entity.posZ);
            if (!entity.world.isAirBlock(head) && !head.equals(unstuck)) { unstuck = head; body.startBreaking(head); }
            return;
        }
        // 96: trying to get somewhere and not moving for 30 seconds: get unstuck.
        // Keep the watch timer across brief nav.target()==null gaps (when moveTo fails and immediately retries).
        if (BotConfig.autoUnstuck && task != null && !(task instanceof com.mrmcclean.tekkitbots.act.Unstuck) && !task.has(com.mrmcclean.tekkitbots.act.Dungeons.Raid.class)) { // a raid: a boss throwing it about isn't being stuck
            if (nav.target() != null) lastNavActive = now;
            if (watchPos == null || now - lastNavActive > 60) { watchPos = body.feet(); watchAt = now; }
            else if (body.feet().distanceSq(watchPos) > 2 * 2) { watchPos = body.feet(); watchAt = now; }
            else if (now - watchAt > 20 * 30) {
                TekkitBots.LOG.info("{} looks stuck at {} while {}", name, body.feet(), task.describe());
                lastProblem = "No progress for 30 seconds at " + body.feet() + " while " + task.describe();
                com.mrmcclean.tekkitbots.plan.ModelPlanner.maybeAsk(this, now, true);
                watchPos = null;
                setTask(new com.mrmcclean.tekkitbots.act.Unstuck(), 96);
                return;
            }
        }
        // 100: get out of lava, fire, or deep water when low on air
        if (entity.isInLava() || (entity.isBurning() && !entity.isInWater()) || (entity.isInWater() && entity.getAir() < 100)) { if (!(task instanceof Escape)) setTask(new Escape(), 100); return; }

        // 92-95: a boss close by: fight it if the server allows and there are enough of us, else keep away
        EntityLivingBase boss = Boss.near(this, 24);
        if (boss != null && !(task != null && task.has(com.mrmcclean.tekkitbots.act.Dungeons.Raid.class))) { // a dungeon raid fights its own boss (it throws you about: no running off, no giving up)
            Task leaf = task == null ? null : task.leaf();
            if (Boss.mayFight(this)) {
                if (!(leaf instanceof Boss.Fight) && !(leaf != null && task.priority >= 92)) {
                    setTask(new Boss.Fight(boss), 92);
                    voice.event("boss", boss.getName());
                }
                return;
            }
            boolean coming = boss instanceof net.minecraft.entity.EntityLiving && ((net.minecraft.entity.EntityLiving) boss).getAttackTarget() == entity;
            if (coming || boss.getDistance(entity) < 20) {
                if (!(task instanceof Combat.Flee)) {
                    setTask(new Combat.Flee(boss), 95);
                    voice.event("bossAvoid", boss.getName());
                }
                return;
            }
        }

        // 90: fights
        boolean following = orders.peek() != null && orders.peek().kind == Order.Kind.FOLLOW;
        if (following && senses.observe(this, now) && (task == null || task.priority <= 91)) {
            if (!(task instanceof CompanionSenses.Retreat)) setTask(new CompanionSenses.Retreat(this, senses.lastDirection), 91);
            return;
        }
        if (task instanceof CompanionSenses.Retreat) return;
        Entity threat = threat();
        // The raid owns its boss fight, including healing and the transition to the dropped key.
        boolean raidBoss = threat != null && task != null && task.has(com.mrmcclean.tekkitbots.act.Dungeons.Raid.class)
                && Boss.isBoss(threat);
        if (threat != null && !raidBoss) {
            boolean weak = entity.getHealth() < 6 + (1 - personality.bravery) * 6;
            if (weak || threat instanceof EntityCreeper && entity.getHealth() < 12) {
                if (!(task instanceof Combat.Flee)) { setTask(new Combat.Flee(threat), 90); voice.event("flee", threat.getName()); }
            } else if (!(task instanceof Combat.Fight) || task.priority < 90) {
                setTask(new Combat.Fight(threat), 90);
                voice.event("fight", threat.getName());
            }
            return;
        }
        if (task != null && task.priority >= 90) return;

        // 85: eat when hungry or hurt
        boolean hungry = entity.getFoodStats().needFood() && entity.getFoodStats().getFoodLevel() < 14;
        if ((hungry || entity.getHealth() < 14 && entity.getFoodStats().needFood()) && now - lastEat > 100 && body.count(body::isFood) > 0) {
            lastEat = now;
            if (task == null || task.priority < 85) { Task was = task; setTask(new Combat.Eat(), 85); }
            return;
        }
        if (task != null && task.priority >= 85) return;

        // 80: what players asked for
        if (task != null && task.priority > 80) return;
        Order o = orders.peek();
        if (o != null) {
            if (!(task instanceof OrderTask) || ((OrderTask) task).order != o) setTask(new OrderTask(o), 80);
            return;
        }

        // 78: back for its things after dying (staying alive and players' orders come first)
        if (lastDeath != null && (task == null || task.priority < 78)) {
            if (!BotConfig.recoverDeaths) lastDeath = null;
            else { setTask(new com.mrmcclean.tekkitbots.act.Recover(lastDeath), 78); voice.event("recover", lastDeath.cause); return; }
        }
        if (task != null && task.priority >= 78) return;

        // 70: sleep when it's night and someone real is going to bed (or it has a bed of its own)
        World w = entity.world;
        boolean night = !w.isDaytime() && w.provider.isSurfaceWorld();
        if (night && w.provider.isSurfaceWorld()) {
            boolean someoneSleeps = false;
            for (EntityPlayer p : w.playerEntities) if (!BotManager.INSTANCE.isBot(p) && p.isPlayerSleeping()) someoneSleeps = true;
            BlockPos bed = memory.place("bed", dim());
            if ((someoneSleeps || bed != null) && bed != null && bed.distanceSq(body.feet()) < 96 * 96) {
                if (!(task instanceof Home.Sleep) && (task == null || task.priority < 70)) setTask(new Home.Sleep(), 70);
                if (task instanceof Home.Sleep) return;
            }
            // no home yet: build one as soon as there's stone or dirt enough
            if (home() == null && body.throwawayCount() >= Home.BuildShelter.blocksNeeded() && (task == null || task.priority < 65)) {
                setTask(new Home.BuildShelter(), 65);
                voice.event("shelter", "");
                return;
            }
        }
        if (task != null && task.priority >= 60) return;

        // 60: a teammate needs something it has spare
        Task help = Chat.teamHelp(this);
        if (help != null) { setTask(help, 60); return; }

        // 54: a standing chore a player set
        if (task == null || task.priority < 54) { Task c = choreTask(now); if (c != null) { setTask(c, 54); return; } }

        // 55: its job in a bot town (town.Town, off unless BotConfig.towns)
        if (task == null && entity.world.getTotalWorldTime() >= retryTownAt) {
            Task job = com.mrmcclean.tekkitbots.town.TownJobs.next(this, now);
            if (job != null) { setTask(job, 55); townTask = job; return; }
        }

        // 52: what the model picked (plan.ModelPlanner); asked in the background when there's time
        if (task == null || task.priority < 50) com.mrmcclean.tekkitbots.plan.ModelPlanner.maybeAsk(this, entity.world.getTotalWorldTime(), task == null);
        if (plan != null) {
            if (entity.world.getTotalWorldTime() > plan.until) plan = null;
            else if (task == null || task.priority < 52) {
                com.mrmcclean.tekkitbots.plan.ModelPlanner.Plan p = plan;
                plan = null;
                Task pt = p.make.get();
                if (pt != null) { setTask(pt, 52); if (p.label.startsWith("work on town ")) townTask = pt; return; }
            }
        }

        // 55: the job a player gave it, now and then between quests
        boolean off = questsOff();
        if (task == null && roleGiven && !questsPaused && now - lastRoleJob > (off ? 20 * 20 : 20 * 60 * 4)) {
            Task r = roleJob();
            lastRoleJob = now;
            if (r != null) { setTask(r, 55); return; }
        }
        // 50: quests
        if (task == null && !questsPaused && !off && BotConfig.progressionGuide) {
            Task q = QuestBook.nextTaskFor(this);
            if (q != null) { setTask(q, 50); return; }
        }
        // 25: something its teammate keeps asking for: get some ready and bring it
        if (task == null && leader != null && now - lastFavour > 20 * 60 * 10) {
            lastFavour = now;
            String fav = experience.favourite(leader);
            com.mrmcclean.tekkitbots.plan.Want fw = fav == null ? null : com.mrmcclean.tekkitbots.social.ItemNames.parse(fav);
            EntityPlayer l = fw == null ? null : w2(leader);
            if (fw != null && l != null) {
                Order fo = new Order(Order.Kind.OBTAIN, leader); fo.want = fw; fo.count = 16; fo.deliver = true;
                orders.addLast(fo);
                say("I'll get you some " + fw.name() + ", " + l.getName() + ". You always need it.");
                return;
            }
        }
        // diplomacy: its team and a friendly player's team, neither allied nor enemies, now and then
        if (now - lastDiplomacy > 20L * 60 * 30 && (task == null || task.priority < 80)) {
            lastDiplomacy = now;
            com.mrmcclean.tekkitbots.faction.Factions fs = com.mrmcclean.tekkitbots.faction.Factions.get();
            com.mrmcclean.tekkitbots.faction.Factions.Faction mine = fs.of(uuid);
            if (mine != null) for (EntityPlayer p : entity.world.playerEntities) {
                if (BotManager.INSTANCE.isBot(p) || p.getDistanceSq(entity) > 24 * 24) continue;
                com.mrmcclean.tekkitbots.faction.Factions.Faction theirs = fs.of(p.getUniqueID());
                if (theirs == null || theirs == mine || fs.allied(mine, theirs) || fs.enemies(mine, theirs)) continue;
                int op = opinion.getOrDefault(p.getUniqueID(), 0);
                if (op > 30) { diplomacy(p, "propose an alliance between " + mine.name + " (your team) and " + theirs.name + " (theirs); they've been good to you", "You lot from " + theirs.name + " have been good to us. Want " + mine.name + " and " + theirs.name + " to be allies?", " Say \"accept alliance\"."); break; }
                if (op < -40) { diplomacy(p, "warn them to keep " + theirs.name + " (their team) off " + mine.name + "'s (your team's) land; they've treated you badly", "Keep your " + theirs.name + " friends off " + mine.name + "'s land.", ""); break; }
            }
        }

        // small talk now and then (smallTalk), with a real player or bot close by, never in a fight
        if (BotConfig.smallTalk && now - lastIdleChat > 20L * 60 * BotConfig.smallTalkMinutes * (0.6 + rand.nextDouble()) && (task == null || task.priority < 80)) {
            lastIdleChat = now;
            EntityPlayer near = null;
            for (EntityPlayer p : entity.world.playerEntities) if (p != entity && p.getDistanceSq(entity) < 16 * 16) { near = p; break; }
            if (near != null && rand.nextFloat() < 0.3f + personality.chatty) com.mrmcclean.tekkitbots.social.Chat.smallTalk(this, near);
        }

        // 20: idle: go home and potter about, or explore
        if (task == null) {
            if (body.freeSlots() < 4) { Task stash = Chat.stashOrDrop(this); if (stash != null) { setTask(stash, 30); return; } }
            if (leader != null) {
                EntityPlayer l = w.getPlayerEntityByUUID(leader);
                if (l != null) { setTask(new Basic.Follow(leader, 3, 400), 20); return; }
            }
            // somewhere else with nothing left to do there: back to the Overworld
            if (dim() != 0 && (BotConfig.returnHome || !com.mrmcclean.tekkitbots.travel.Dimensions.allowed(dim())) && (leader == null || w.getPlayerEntityByUUID(leader) == null)) {
                setTask(new Travel(0, "going home"), 20);
                return;
            }
            // infinite progression: routines when there's nothing else (stock up, build onto home, explore)
            Task routine = com.mrmcclean.tekkitbots.plan.Routines.next(this);
            if (routine != null) { setTask(routine, 15); return; }
            boolean exploreFailed = w.getTotalWorldTime() - lastExploreFail < 20 * 60;
            if (!exploreFailed && rand.nextFloat() < 0.3f + personality.exploring * 0.4f) setTask(new Explore(64), 20);
            else setTask(new Basic.Wait(100 + rand.nextInt(100), "taking a break"), 10);
        }
    }

    /** A stint at its job: the miner mines, the lumberjack chops, the builder builds, the fighter guards. */
    public Task roleJobTask() { return roleJob(); }

    private Task roleJob() {
        switch (personality.role) {
            case MINER: return new Obtain(Want.of(Items.COAL), body.count(Want.of(Items.COAL)) + 8);
            case LUMBERJACK: return new Obtain(Want.ore("logWood"), body.count(Want.ore("logWood")) + 16);
            case BUILDER:
                if (home() == null) return body.throwawayCount() >= Home.BuildShelter.blocksNeeded() ? new Home.BuildShelter() : new Obtain(Want.of(new ItemStack(Blocks.COBBLESTONE)), Home.BuildShelter.blocksNeeded());
                return new Home.Furnish();
            case FIGHTER:
                if (leader != null && entity.world.getPlayerEntityByUUID(leader) != null) return new Basic.Follow(leader, 4, 20 * 60 * 3);
                return home() == null ? null : new Basic.GoTo(home(), 3);
            case EXPLORER: return new Explore(128);
            case TECHNICIAN: {
                // run its ores and the like through the machines it knows (macerator first: two dusts an ore)
                for (com.mrmcclean.tekkitbots.plan.Machines.Recipe r : com.mrmcclean.tekkitbots.plan.Machines.all) {
                    int have = body.count(r.input());
                    if (have >= r.amount) return new com.mrmcclean.tekkitbots.act.Process(r, Math.min(16, have / r.amount));
                }
                return new Obtain(Want.ore("oreIron"), body.count(Want.ore("oreIron")) + 4);
            }
            case TRADER: {
                // offer what it can spare to a player nearby it hasn't offered to lately
                for (EntityPlayer p : entity.world.playerEntities) {
                    if (BotManager.INSTANCE.isBot(p) || p.getDistanceSq(entity) > 32 * 32) continue;
                    Long last = offeredTo.get(p.getUniqueID());
                    if (last != null && entity.world.getTotalWorldTime() - last < 20 * 60 * 10) continue;
                    offeredTo.put(p.getUniqueID(), entity.world.getTotalWorldTime());
                    return new com.mrmcclean.tekkitbots.act.Pitch(p.getUniqueID());
                }
                return new Obtain(Want.of(Items.COAL), body.count(Want.of(Items.COAL)) + 16);
            }
            default: return null;
        }
    }

    private final Map<UUID, Long> offeredTo = new HashMap<>();
    /** Standing chores players set ("haul ore home"): kind -> minutes between runs. */
    public final Map<String, Integer> chores = new LinkedHashMap<>();
    public String offeredStock; public UUID offeredStockTo;
    private long lastChore, lastDiplomacy;

    /** A diplomatic line in the bot's own words when the model is there (the scripted one otherwise); the fixed part (how to answer) always added. */
    private void diplomacy(EntityPlayer p, String intent, String scripted, String fixed) {
        if (!com.mrmcclean.tekkitbots.social.LocalModel.ready()) { com.mrmcclean.tekkitbots.social.Chat.say(this, scripted + fixed, true, p); return; }
        String sys = "You speak for a Minecraft bot named " + name + " (" + personality.describe() + ") to a player from another team. Write one short sentence, in character, no quotes. Never threaten real harm.";
        com.mrmcclean.tekkitbots.social.LocalModel.ask(sys, "Talking to " + p.getName() + ". You want to " + intent + ".", 60, 0, null,
                a -> { String l = com.mrmcclean.tekkitbots.social.LocalModel.clean(a); com.mrmcclean.tekkitbots.social.Chat.say(this, (l.isEmpty() || l.length() > 160 ? scripted : l) + fixed, true, p); },
                () -> com.mrmcclean.tekkitbots.social.Chat.say(this, scripted + fixed, true, p));
    }
    /** Why the last block it wanted to break was off limits (a claim, someone's build), for explaining. */
    public String lastDenied = ""; private long lastDeniedSaid;

    /** The chore due now, if any: haul ores and the like home into its chest. */
    private Task choreTask(long now) {
        if (chores.isEmpty() || now - lastChore < 20 * 60) return null;
        lastChore = now;
        if (chores.containsKey("haul")) {
            BlockPos chest = memory.place("chest", dim());
            int haul = 0;
            for (net.minecraft.item.ItemStack st : entity.inventory.mainInventory) if (!st.isEmpty() && isHaul(st)) haul += st.getCount();
            if (chest != null && haul >= 16) return new com.mrmcclean.tekkitbots.act.Store(chest);
        }
        // learned chores: keep a stack of what a player keeps asking for
        for (Map.Entry<String, Integer> e : chores.entrySet()) {
            if (!e.getKey().startsWith("stock|")) continue;
            String[] k = e.getKey().split("\\|");
            String[] id = k[1].split(":");
            net.minecraft.item.Item it = id.length >= 2 ? net.minecraft.item.Item.getByNameOrId(id[0] + ":" + id[1]) : null;
            if (it == null) continue;
            Want w = Want.of(new net.minecraft.item.ItemStack(it, 1, id.length > 2 ? Integer.parseInt(id[2]) : 0));
            if (body.count(w) < e.getValue()) return new Obtain(w, e.getValue());
        }
        if (chores.containsKey("mine")) return new Obtain(Want.of(Items.COAL), body.count(Want.of(Items.COAL)) + 16);
        if (chores.containsKey("wood")) return new Obtain(Want.ore("logWood"), body.count(Want.ore("logWood")) + 16);
        return null;
    }

    static boolean isHaul(net.minecraft.item.ItemStack s) {
        for (int id : net.minecraftforge.oredict.OreDictionary.getOreIDs(s)) { String n = net.minecraftforge.oredict.OreDictionary.getOreName(id); if (n.startsWith("ore") || n.startsWith("ingot") || n.startsWith("gem") || n.startsWith("dust")) return true; }
        return s.getItem() == Items.COAL || s.getItem() == Items.REDSTONE;
    }

    /** Runs a player's order as a task. */
    public static final class OrderTask extends Task {
        public final Order order; boolean announced;
        OrderTask(Order o) { this.order = o; }
        @Override public String describe() { return order.describe() + (sub != null && sub.leaf() != this ? ": " + sub.leaf().describe() : ""); }
        @Override protected Status run(Bot b) {
            EntityPlayer from = b.entity.world.getPlayerEntityByUUID(order.from);
            switch (order.kind) {
                case FOLLOW: return start(new Basic.Follow(order.from, 3, 0));
                case HELP: return start(new Basic.Follow(order.from, 4, 20 * 60 * 3));
                case STAY:
                    if (b.stayAt == null) b.stayAt = b.body.feet();
                    if (b.body.feet().distanceSq(b.stayAt) > 4) return start(new Basic.GoTo(b.stayAt, 1));
                    return start(new Basic.Wait(100, "waiting here"));
                case COME:
                    if (from == null) return fail("I can't find you");
                    if (age > 1) return Status.DONE;
                    return start(new Basic.GoTo(new BlockPos(from), 2.5, true, 2400));
                case HOME:
                    if (b.home() == null) return fail("I don't have a home yet");
                    if (age > 1) return Status.DONE;
                    return start(new Basic.GoTo(b.home(), 1.5));
                case BASE:
                    if (age > 1) return Status.DONE;
                    return start(new Home.Base());
                case BUILD:
                    if (age > 1) return Status.DONE;
                    if (b.body.throwawayCount() < Home.BuildShelter.blocksNeeded()) return start(new Obtain(Want.of(new ItemStack(Blocks.COBBLESTONE)), Home.BuildShelter.blocksNeeded()));
                    return start(new Home.BuildShelter());
                case PLAN:
                    if (age > 1) return Status.DONE;
                    return start(new com.mrmcclean.tekkitbots.act.Construct.BuildPlan(order.plan, order.at, order.facing));
                case FARM:
                    if (age > 1) return Status.DONE;
                    return start(new com.mrmcclean.tekkitbots.act.Construct.Farm(order.at));
                case EXPLORE:
                    if (age > 1) return Status.DONE;
                    return start(new Explore(128));
                case SLEEP:
                    if (age > 1) return Status.DONE;
                    return start(new Home.Sleep());
                case OBTAIN: {
                    if (b.body.count(order.want) >= order.count) {
                        if (!order.deliver) return Status.DONE;
                        if (from == null) return fail("you're not here");
                        if (sub == null && delivered) return Status.DONE;
                        delivered = true;
                        return start(new Home.Deliver(order.from, order.want, order.count, order.want.name()));
                    }
                    return start(new Obtain(order.want, order.count));
                }
                case GIVE:
                    if (delivered) return Status.DONE;
                    delivered = true;
                    return start(new Home.Deliver(order.from, order.want, order.count, order.want.name()));
                default: return Status.DONE;
            }
        }
        boolean delivered;
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.FAILED) return fail(s.failure);
            if (order.kind == Order.Kind.FOLLOW || order.kind == Order.Kind.STAY) return null;
            if (order.kind == Order.Kind.OBTAIN || order.kind == Order.Kind.GIVE) return null;
            return Status.DONE;
        }
    }

    /** Out of lava or fire: the nearest dry, safe spot. */
    public static final class Escape extends Task {
        BlockPos to;
        @Override public String describe() { return "escaping danger"; }
        @Override protected Status run(Bot b) {
            boolean fire = b.entity.isInLava() || (b.entity.isBurning() && !b.entity.isInWater());
            boolean drown = b.entity.isInWater() && b.entity.getAir() < 260;
            if (!fire && !drown) return Status.DONE;
            if (age > 240) return Status.DONE;
            World w = b.entity.world;
            BlockPos f = b.body.feet();
            if (drown) {
                b.keys.jump = true;
                // stuck under an underwater overhang: break the ceiling block above head or teleport if critically low on air
                BlockPos overhead = f.up(2);
                if (!Terrain.passable(w, overhead) && com.mrmcclean.tekkitbots.faction.Protection.canBotBreak(b, overhead) && age % 15 == 1) {
                    b.body.startBreaking(overhead);
                }
                if (b.entity.getAir() <= 20 && BotConfig.unstuckTeleport) {
                    BlockPos safe = com.mrmcclean.tekkitbots.act.Unstuck.safeSpot(b, 24);
                    if (safe != null) {
                        b.entity.connection.setPlayerLocation(safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5, b.entity.rotationYaw, 0);
                        return Status.DONE;
                    }
                }
            }
            if (to == null) {
                for (int r = 1; r <= 8 && to == null; r++)
                    for (EnumFacing d : EnumFacing.HORIZONTALS) {
                        BlockPos c = f.offset(d, r);
                        for (int dy = 0; dy <= 4; dy++) {
                            BlockPos p = c.up(dy);
                            if (to == null && Terrain.standable(w, p) && !Terrain.dangerous(w.getBlockState(p))
                                    && (!drown || !Terrain.liquid(w.getBlockState(p)))) to = p;
                        }
                    }
                if (to == null) to = f.up(2);
            }
            b.keys.jump = true;
            Navigator.Status s = b.nav.moveTo(to, 0.8, drown);
            if (s == Navigator.Status.FAILED) { to = null; b.keys.forward = 1; b.keys.jump = true; }
            return s == Navigator.Status.ARRIVED && !drown ? Status.DONE : Status.RUNNING;
        }
    }

    /** The nearest thing that means harm: a hostile mob coming for it or a friend, or a player it may fight. */
    private final Map<UUID, Long> unreachableThreats = new HashMap<>();

    public void missedCombatPath(Entity target) {
        long now = entity.world.getTotalWorldTime();
        unreachableThreats.values().removeIf(until -> until <= now);
        unreachableThreats.put(target.getUniqueID(), now + 20 * 30);
    }

    private Entity threat() {
        World w = entity.world;
        Entity best = null;
        double bd = Double.MAX_VALUE;
        int range = "off".equals(BotConfig.pvpMode) ? 12 : 16;
        List<EntityLivingBase> near = w.getEntitiesWithinAABB(EntityLivingBase.class, entity.getEntityBoundingBox().grow(range, 6, range), e -> e != null && e != entity && e.isEntityAlive());
        for (EntityLivingBase e : near) {
            if (e instanceof EntityCreeper && orders.peek() != null && orders.peek().kind == Order.Kind.FOLLOW) continue;
            if (Boss.isBoss(e)) continue; // handled on their own
            double d = e.getDistanceSq(entity);
            boolean hostile = false;
            // neutral ones (endermen, zombie pigmen) only once they're after us or ours
            boolean neutral = e instanceof EntityEnderman || e instanceof net.minecraft.entity.monster.EntityPigZombie;
            if (neutral) {
                Entity tgt = ((net.minecraft.entity.EntityLiving) e).getAttackTarget();
                if (tgt != entity && !(tgt instanceof EntityPlayer && (Factions.get().sameSide(tgt.getUniqueID(), uuid) || tgt.getUniqueID().equals(leader)))) continue;
            }
            if (e instanceof IMob) {
                // a monster targeting us or anyone on our side, or one very close
                Entity tgt = e instanceof net.minecraft.entity.EntityLiving ? ((net.minecraft.entity.EntityLiving) e).getAttackTarget() : null;
                hostile = tgt == entity || d < 25 || tgt instanceof EntityPlayer && Factions.get().sameSide(tgt.getUniqueID(), uuid) || tgt instanceof EntityPlayer && tgt.getUniqueID().equals(leader);
                if (!canSee(e)) hostile = hostile && d < 9;
            } else if (e instanceof EntityPlayer && e != entity) {
                boolean isBot = BotManager.INSTANCE.isBot((EntityPlayer) e);
                boolean pvpTarget = ("bots".equals(BotConfig.pvpMode) && isBot) || "all".equals(BotConfig.pvpMode);
                hostile = ((pvpTarget && d < 256 && canSee(e)) || (attackedBy(e.getUniqueID()) && d < 100)) && Protection.canBotAttack(this, e);
            }
            if (hostile && unreachableThreats.getOrDefault(e.getUniqueID(), 0L) > w.getTotalWorldTime()
                    && !(d <= 2.6 * 2.6 && canSee(e)) && !(e instanceof EntityCreeper)) continue;
            if (hostile && d < bd && Protection.canBotAttack(this, e)) { bd = d; best = e; }
        }
        return best;
    }

    /** It died here: somewhere to keep away from, and a little more caution. */
    public void died(BlockPos where, String cause) {
        int carried = 0;
        for (net.minecraft.item.ItemStack st : entity.inventory.mainInventory) if (!st.isEmpty()) carried++;
        for (net.minecraft.item.ItemStack st : entity.inventory.armorInventory) if (!st.isEmpty()) carried++;
        boolean gone = where.getY() < 1 || cause.equals("outOfWorld") || cause.equals("lava") || cause.equals("inFire") || cause.equals("onFire"); // its things are destroyed
        if (BotConfig.recoverDeaths && carried > 0 && !gone) lastDeath = new com.mrmcclean.tekkitbots.act.Recover.Death(where.toImmutable(), dim(), entity.world.getTotalWorldTime(), cause, carried);
        TekkitBots.LOG.info("{} died at {} ({}) while {}", name, where, cause, task == null ? "idle" : task.describe());
        talk.learn("died from " + cause + " around " + where.getX() + " " + where.getY() + " " + where.getZ() + " while " + (task == null ? "idle" : task.describe()), dim(), where);
        talk.diary("died (" + cause + ") while " + (task == null ? "taking a break" : task.describe()));
        died(where);
    }

    public void died(BlockPos where) {
        experience.danger(dim(), where, 60, entity.world.getTotalWorldTime());
        Experience.nudge(personality, "bravery", -0.05f);
    }

    public void hurtAt(float amount) {
        if (amount >= 6) experience.danger(dim(), body.feet(), 20, entity.world.getTotalWorldTime());
    }

    public void hurtBy(Entity attacker) {
        if (attacker instanceof EntityPlayer) {
            hitBy.put(attacker.getUniqueID(), entity.world.getTotalWorldTime());
            opinion.merge(attacker.getUniqueID(), -15, (a, b2) -> Math.max(-100, a + b2));
            talk.note(attacker.getUniqueID(), "hit me once");
            voice.event("hurtByPlayer", attacker.getName());
        }
    }

    public boolean attackedBy(UUID who) {
        Long t = hitBy.get(who);
        return t != null && entity.world.getTotalWorldTime() - t < 20 * 30;
    }

    // ------------------------------------------------------------------ looking around

    /** Notes what's worth knowing nearby: ores and logs it can see, crafting tables, furnaces, chests, beds. */
    private void look() {
        World w = entity.world;
        BlockPos at = body.feet();
        memory.visit(new ChunkPos(at));
        int r = BotConfig.scanRadius, d = dim();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dy = -8; dy <= 8; dy++) {
            int y = at.getY() + dy;
            if (y < 1 || y > 254) continue;
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                p.setPos(at.getX() + dx, y, at.getZ() + dz);
                if (!w.isBlockLoaded(p)) continue;
                IBlockState s = w.getBlockState(p);
                Block b = s.getBlock();
                if (b == Blocks.AIR || b == Blocks.STONE || b == Blocks.DIRT || b == Blocks.GRASS) continue;
                Integer leads = com.mrmcclean.tekkitbots.travel.Dimensions.portalLeadsTo(s, d);
                if (leads != null) {
                    BlockPos was = memory.place("portal>" + leads, d);
                    if (was == null || was.distanceSq(at) > p.distanceSq(at) + 64) {
                        BlockPos q = p.toImmutable();
                        while (q.getY() > 1 && com.mrmcclean.tekkitbots.travel.Dimensions.portalLeadsTo(w.getBlockState(q.down()), d) != null) q = q.down();
                        memory.place("portal>" + leads, d, q);
                    }
                    continue;
                }
                boolean useful = b instanceof BlockWorkbench || b instanceof BlockFurnace || b instanceof BlockChest || b instanceof BlockBed;
                boolean wanted = !useful && Knowledge.natural.contains(s) && (Knowledge.isOre(s) || Knowledge.isLog(s) || b == Blocks.SAND || b == Blocks.GRAVEL || b == Blocks.CLAY || b == Blocks.OBSIDIAN || b == Blocks.REEDS || b instanceof net.minecraft.block.BlockLeaves && rand.nextInt(8) == 0);
                if (!useful && !wanted) continue;
                if (BotConfig.fairVision && !exposed(w, p)) continue;
                BlockPos imm = p.toImmutable();
                if (useful) {
                    UUID o = BlockOwners.get().owner(d, imm);
                    if (o != null && !Factions.get().sameSide(o, uuid)) continue; // someone else's
                }
                memory.saw(d, s, imm);
                if (!useful) shared.add(new Object[]{s, imm});
            }
        }
        // what it saw, its teammates know too
        if (!shared.isEmpty()) {
            Factions fs = Factions.get();
            if (fs.of(uuid) != null) for (Bot o : BotManager.INSTANCE.all()) {
                if (o == this || !fs.sameSide(o.uuid, uuid)) continue;
                for (Object[] x : shared) o.memory.saw(d, (IBlockState) x[0], (BlockPos) x[1]);
            }
            shared.clear();
        }
    }
    private final List<Object[]> shared = new ArrayList<>();

    private static boolean exposed(World w, BlockPos p) {
        for (EnumFacing f : EnumFacing.values()) {
            BlockPos n = p.offset(f);
            IBlockState s = w.getBlockState(n);
            if (!s.isOpaqueCube() || s.getMaterial().isLiquid()) return true;
        }
        return false;
    }

    /** The nearest block (within r) matching, looking only at loaded chunks; exposedOnly follows fairVision. */
    public BlockPos scanFor(Predicate<IBlockState> what, int r, boolean exposedOnly) {
        return scanFor((pos, s) -> what.test(s), r, exposedOnly);
    }

    /** The nearest block (within r) matching pos and state, looking only at loaded chunks; exposedOnly follows fairVision. */
    public BlockPos scanFor(java.util.function.BiPredicate<BlockPos, IBlockState> what, int r, boolean exposedOnly) {
        World w = entity.world;
        BlockPos at = body.feet();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        r = Math.min(r, 24);
        int vr = Math.min(r, 12); // at most about 60,000 blocks a look
        for (int dy = -vr; dy <= vr; dy++) {
            int y = at.getY() + dy;
            if (y < 1 || y > 254) continue;
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                double dd = dx * dx + dy * dy * (dy < 0 ? 4 : 1.5) + dz * dz; // rather not dig pits under itself
                if (dd >= bd) continue;
                p.setPos(at.getX() + dx, y, at.getZ() + dz);
                if (!w.isBlockLoaded(p)) continue;
                IBlockState s = w.getBlockState(p);
                if (!what.test(p, s)) continue;
                if (exposedOnly && BotConfig.fairVision && !exposed(w, p)) continue;
                bd = dd;
                best = p.toImmutable();
            }
        }
        if (best != null) memory.saw(dim(), w.getBlockState(best), best);
        return best;
    }

    public boolean canSee(BlockPos p) {
        Vec3d eye = body.eyes(), c = new Vec3d(p).add(0.5, 0.5, 0.5);
        RayTraceResult r = entity.world.rayTraceBlocks(eye, c, false, true, false);
        return r == null || r.typeOfHit != RayTraceResult.Type.BLOCK || r.getBlockPos().equals(p);
    }

    public boolean canSee(Entity e) { return entity.canEntityBeSeen(e); }

    // ------------------------------------------------------------------ places

    public BlockPos home() { return memory.place("home", dim()); }
    public void setHome(BlockPos p) {
        if (home() == null || home().distanceSq(p) > 64) talk.diary("made a home at " + p.getX() + " " + p.getZ());
        memory.place("home", dim(), p);
        entity.setSpawnPoint(p, true);
        Factions fs = Factions.get();
        Factions.Faction f = fs.of(uuid);
        if (f != null) fs.claim(f, dim(), p.getX() >> 4, p.getZ() >> 4, BotConfig.claimsPerMember);
    }

    public boolean tableNear() { return tableAt() != null; }
    public BlockPos tableAt() { return findPlace("table", s -> s.getBlock() instanceof BlockWorkbench, 24); }
    public boolean furnaceNear() { return furnaceAt() != null; }
    public BlockPos furnaceAt() { return findPlace("furnace", s -> s.getBlock() instanceof BlockFurnace, 48); }

    private BlockPos findPlace(String name, Predicate<IBlockState> what, int r) {
        BlockPos p = memory.place(name, dim());
        if (p != null && what.test(entity.world.getBlockState(p)) && p.distanceSq(body.feet()) < r * r) return p;
        if (p != null && entity.world.isBlockLoaded(p) && !what.test(entity.world.getBlockState(p))) memory.unplace(name, dim());
        BlockPos seen = memory.nearest(dim(), what, body.feet(), r);
        if (seen != null && what.test(entity.world.getBlockState(seen)) && Protection.canBotOpen(this, seen)) return seen;
        return null;
    }

    public int surfaceY(int x, int z) {
        World w = entity.world;
        BlockPos top = w.getHeight(new BlockPos(x, 0, z));
        if (!w.isBlockLoaded(top)) return body.feet().getY();
        // leaves and plants aren't ground
        BlockPos p = top;
        while (p.getY() > 1 && (Terrain.passable(w, p.down()) || w.getBlockState(p.down()).getBlock() instanceof net.minecraft.block.BlockLeaves)) p = p.down();
        return p.getY();
    }

    public void placeTorchIfDark() {
        if (entity.world.getLight(body.feet()) >= 6) return;
        if (body.count(Want.of(new ItemStack(Blocks.TORCH))) == 0) return;
        BlockPos f = body.feet();
        if (entity.world.getTotalWorldTime() % 20 != 0) return;
        for (EnumFacing d : EnumFacing.HORIZONTALS) {
            BlockPos t = f.offset(d);
            if (entity.world.isAirBlock(t) && Terrain.floor(entity.world, t.down())) { body.place(t, Want.of(new ItemStack(Blocks.TORCH))); return; }
        }
    }

    // ------------------------------------------------------------------ dealing with players

    /** Hands up to n matching items to a player (straight into their inventory, the rest at their feet). */
    public int give(EntityPlayer to, Predicate<ItemStack> what, int n) {
        List<ItemStack> l = body.takeStacks(what, n);
        int given = 0;
        for (ItemStack s : l) {
            given += s.getCount();
            if (!to.inventory.addItemStackToInventory(s) && !s.isEmpty()) to.dropItem(s, false);
        }
        if (given > 0) to.inventoryContainer.detectAndSendChanges();
        return given;
    }

    public boolean isJunk(ItemStack s) {
        net.minecraft.item.Item i = s.getItem();
        return i == Items.ROTTEN_FLESH || i == Items.POISONOUS_POTATO || i == Item(Blocks.DIRT) && body.count(x -> x.getItem() == i) > 128
                || i == Item(Blocks.GRAVEL) && body.count(x -> x.getItem() == i) > 32 || i == Item(Blocks.TALLGRASS) || i == Items.WHEAT_SEEDS && body.count(x -> x.getItem() == i) > 32;
    }

    private static net.minecraft.item.Item Item(Block b) { return net.minecraft.item.Item.getItemFromBlock(b); }

    public boolean isTamedByOthers(Entity e) {
        return e instanceof IEntityOwnable && ((IEntityOwnable) e).getOwnerId() != null && !((IEntityOwnable) e).getOwnerId().equals(uuid);
    }

    public void say(String msg) { Chat.say(this, msg); }
    public void sayMaybe(String key, float chance) { voice.maybe(key, chance); }

    public void noteCrafted(ItemStack s) { stats.merge("crafted", 1, Integer::sum); }
    public void onKilled(Entity e) { stats.merge("kills", 1, Integer::sum); Experience.nudge(personality, "bravery", 0.01f); }
    public void onRespawn() {
        task = null; nav.stop(); stats.merge("deaths", 1, Integer::sum);
        voice.event("respawn", "");
    }
    public void onDimensionChange() {
        nav.stop();
        arrivedFrom = lastDim;
        lastDim = dim();
        arrivalCheck = 60;
        if (travelling != null && travelling == dim()) travelling = null;
        if (task != null && !task.crossesDimensions()) task = null;
        if (arrivedFrom != dim()) { talk.diary("went to " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim())); voice.event("arrived", com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim())); }
        if (!com.mrmcclean.tekkitbots.travel.Dimensions.allowed(dim())) say("I'm not supposed to be in " + com.mrmcclean.tekkitbots.travel.Dimensions.displayName(dim()) + ". Heading back.");
    }

    /** Just came through a portal: the one it's standing by leads back. */
    private void noteArrivalPortal() {
        BlockPos at = body.feet();
        int d = dim();
        for (int r = 0; r <= 3; r++)
            for (BlockPos p : BlockPos.getAllInBoxMutable(at.add(-r, -2, -r), at.add(r, 3, r))) {
                Integer to = com.mrmcclean.tekkitbots.travel.Dimensions.portalLeadsTo(entity.world.getBlockState(p), d);
                if (to != null && to == arrivedFrom) {
                    BlockPos q = p.toImmutable();
                    while (q.getY() > 1 && com.mrmcclean.tekkitbots.travel.Dimensions.portalLeadsTo(entity.world.getBlockState(q.down()), d) != null) q = q.down();
                    memory.place("portal>" + arrivedFrom, d, q);
                    arrivalCheck = -1;
                    return;
                }
            }
    }

    public void error(String where, Throwable e) {
        if (errors++ < 20) TekkitBots.LOG.warn("Bot {} ran into a problem ({}): {}", name, where, e.toString(), e);
        task = null;
        try { nav.stop(); } catch (Throwable ignored) {}
    }

    public String status() {
        if (entity == null) return name + " is away";
        String doing = task == null ? "nothing much" : task.describe();
        return doing;
    }

    public static String blockName(BlockPos p) {
        try {
            net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
            IBlockState st = s.getWorld(0).getBlockState(p);
            return new ItemStack(st.getBlock(), 1, st.getBlock().damageDropped(st)).getDisplayName().toLowerCase();
        } catch (Throwable e) { return "block"; }
    }

    // ------------------------------------------------------------------ saving

    public void save() { /* the entity's inventory saves with playerdata; the rest goes in write() */ }

    public NBTTagCompound write() {
        NBTTagCompound t = new NBTTagCompound();
        t.setString("name", name);
        t.setString("uuid", uuid.toString());
        t.setTag("personality", personality.write());
        t.setTag("memory", memory.write());
        t.setTag("experience", experience.write());
        t.setTag("talk", talk.write());
        t.setBoolean("roleGiven", roleGiven);
        t.setLong("questsOffUntil", questsOffUntil);
        NBTTagCompound ch = new NBTTagCompound(); for (Map.Entry<String, Integer> e : chores.entrySet()) ch.setInteger(e.getKey(), e.getValue()); t.setTag("chores", ch);
        if (lastDeath != null) { t.setLong("deathAt", lastDeath.at.toLong()); t.setInteger("deathDim", lastDeath.dim); t.setLong("deathWhen", lastDeath.when); t.setString("deathCause", lastDeath.cause); t.setInteger("deathItems", lastDeath.items); }
        if (leader != null) t.setString("leader", leader.toString());
        NBTTagCompound pm = new NBTTagCompound();
        for (Map.Entry<String, Boolean> e : perms.entrySet()) pm.setBoolean(e.getKey(), e.getValue());
        t.setTag("perms", pm);
        NBTTagCompound op = new NBTTagCompound();
        for (Map.Entry<UUID, Integer> e : opinion.entrySet()) op.setInteger(e.getKey().toString(), e.getValue());
        t.setTag("opinion", op);
        NBTTagCompound st = new NBTTagCompound();
        for (Map.Entry<String, Integer> e : stats.entrySet()) st.setInteger(e.getKey(), e.getValue());
        t.setTag("stats", st);
        long[] ow = new long[Math.min(owned.size(), 4096)];
        int i = 0;
        for (long l : owned) { if (i >= ow.length) break; ow[i++] = l; }
        int[] oi = new int[ow.length * 2];
        for (int k = 0; k < ow.length; k++) { oi[2 * k] = (int) (ow[k] >>> 32); oi[2 * k + 1] = (int) ow[k]; }
        t.setIntArray("owned", oi);
        return t;
    }

    public static Bot read(NBTTagCompound t) {
        Bot b = new Bot(t.getString("name"), UUID.fromString(t.getString("uuid")));
        b.personality = Personality.read(t.getCompoundTag("personality"));
        b.memory.read(t.getCompoundTag("memory"));
        b.experience.read(t.getCompoundTag("experience"));
        b.talk.read(t.getCompoundTag("talk"));
        b.roleGiven = t.getBoolean("roleGiven");
        b.questsOffUntil = t.getLong("questsOffUntil");
        NBTTagCompound ch = t.getCompoundTag("chores"); for (String k : ch.getKeySet()) b.chores.put(k, ch.getInteger(k));
        if (t.hasKey("deathAt")) b.lastDeath = new com.mrmcclean.tekkitbots.act.Recover.Death(BlockPos.fromLong(t.getLong("deathAt")), t.getInteger("deathDim"), t.getLong("deathWhen"), t.getString("deathCause"), t.getInteger("deathItems"));
        if (t.hasKey("leader")) try { b.leader = UUID.fromString(t.getString("leader")); } catch (Exception ignored) {}
        NBTTagCompound pm = t.getCompoundTag("perms");
        for (String k : pm.getKeySet()) b.perms.put(k, pm.getBoolean(k));
        NBTTagCompound op = t.getCompoundTag("opinion");
        for (String k : op.getKeySet()) try { b.opinion.put(UUID.fromString(k), op.getInteger(k)); } catch (Exception ignored) {}
        NBTTagCompound st = t.getCompoundTag("stats");
        for (String k : st.getKeySet()) b.stats.put(k, st.getInteger(k));
        int[] oi = t.getIntArray("owned");
        for (int k = 0; k + 1 < oi.length; k += 2) b.owned.add((long) oi[k] << 32 | (oi[k + 1] & 0xFFFFFFFFL));
        return b;
    }
}
