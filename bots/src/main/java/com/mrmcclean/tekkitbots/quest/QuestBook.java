package com.mrmcclean.tekkitbots.quest;

import com.mrmcclean.tekkitbots.*;
import com.mrmcclean.tekkitbots.act.*;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.social.ItemNames;
import com.google.gson.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.storage.WorldSavedData;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The quest book: a line of goals through the pack (from punching trees to rockets), the same for players and
 * bots. Bots pick their next goal from it; players see it with /quests and get told when they finish one. A quest
 * finished by one member counts for the whole faction (shareQuestsInTeam). Loaded from
 * config/tekkitbots/quests.json (written from the built-in book the first time; edit it freely). Quests whose
 * items aren't in the pack are left out.
 */
public final class QuestBook {
    private QuestBook() {}

    public static final class QTask {
        public String type;      // item, craft, smelt, place, kill, visit, depth
        public String item;      // item spec (ItemNames.parse): "minecraft:bucket", "ore:ingotCopper", "minecraft:coal:1"
        public String entity;    // kill: entity id
        public int dim, y, count = 1;
        public String dimension; // visit: "nether", "end", "aether", "twilight" (found by name, whatever its ID)
        public transient Want want;
        public String describe() {
            switch (type) {
                case "craft": return "craft " + count + " " + name();
                case "smelt": return "smelt " + count + " " + name();
                case "place": return "place " + name();
                case "kill": return "defeat " + count + " " + entity.replace("minecraft:", "").replace('_', ' ');
                case "visit": return "visit " + dimName(dim);
                case "depth": return "reach y " + y;
                default: return "have " + count + " " + name();
            }
        }
        String name() { return want == null ? item : want.name(); }
        String counterKey() { return type + "|" + (item != null ? item : entity != null ? entity : String.valueOf(dim)); }
    }

    public static final class Quest {
        public String id, title, chapter, text;
        public List<String> requires = new ArrayList<>();
        public List<QTask> tasks = new ArrayList<>();
        public int xp;
        public transient boolean usable = true;
    }

    public static final class Chapter { public String id, title; public List<Quest> quests = new ArrayList<>(); }

    public static final List<Chapter> chapters = new ArrayList<>();
    public static final Map<String, Quest> byId = new LinkedHashMap<>();

    // ------------------------------------------------------------------ loading

    public static void load(File configDir) {
        chapters.clear(); byId.clear();
        File f = new File(configDir, "tekkitbots/quests.json");
        String json = null;
        try {
            String builtIn;
            try (InputStream in = QuestBook.class.getResourceAsStream("/assets/tekkitbots/quests/tekkit.json")) { builtIn = read(in); }
            int newVersion = version(builtIn);
            if (f.exists()) {
                try (InputStream in = new FileInputStream(f)) { json = read(in); }
                if (version(json) < newVersion) {
                    // a newer book came with the mod: keep the old one beside it
                    File old = new File(f.getParentFile(), "quests-v" + version(json) + ".json");
                    if (!old.exists()) try (Writer w = new OutputStreamWriter(new FileOutputStream(old), StandardCharsets.UTF_8)) { w.write(json); }
                    TekkitBots.LOG.info("Quest book updated to version {} (your old one is in {})", newVersion, old.getName());
                    json = null;
                }
            }
            if (json == null) {
                f.getParentFile().mkdirs();
                json = builtIn;
                try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) { w.write(json); }
            }
            JsonObject root = new JsonParser().parse(json).getAsJsonObject();
            Gson g = new Gson();
            for (JsonElement ce : root.getAsJsonArray("chapters")) {
                Chapter c = g.fromJson(ce, Chapter.class);
                for (Quest q : c.quests) {
                    q.chapter = c.id;
                    for (QTask t : q.tasks) {
                        if (t.item != null) { t.want = ItemNames.parse(t.item); if (t.want == null) q.usable = false; }
                        if (t.type.equals("kill") && (t.entity == null || EntityList.getClass(new net.minecraft.util.ResourceLocation(t.entity)) == null)) q.usable = false;
                        if (t.type.equals("visit") && t.dimension != null) {
                            Integer id = null;
                            switch (t.dimension) {
                                case "nether": id = -1; break;
                                case "end": id = 1; break;
                                case "aether": id = com.mrmcclean.tekkitbots.travel.Dimensions.find(com.mrmcclean.tekkitbots.travel.Dimensions.Kind.AETHER); break;
                                case "twilight": id = com.mrmcclean.tekkitbots.travel.Dimensions.find(com.mrmcclean.tekkitbots.travel.Dimensions.Kind.TWILIGHT); break;
                                default:
                            }
                            if (id != null) t.dim = id;
                        }
                        if (t.type.equals("visit") && !net.minecraftforge.common.DimensionManager.isDimensionRegistered(t.dim)) q.usable = false;
                    }
                    byId.put(q.id, q);
                }
                chapters.add(c);
            }
            // a quest needing one that can't be done can't be done either
            boolean changed = true;
            while (changed) {
                changed = false;
                for (Quest q : byId.values()) if (q.usable) for (String r : q.requires) { Quest p = byId.get(r); if (p == null || !p.usable) { q.usable = false; changed = true; } }
            }
            int usable = 0;
            for (Quest q : byId.values()) if (q.usable) usable++;
            TekkitBots.LOG.info("Quest book: {} chapters, {} quests ({} possible with these mods)", chapters.size(), byId.size(), usable);
        } catch (Throwable e) {
            TekkitBots.LOG.error("Couldn't read the quest book {}", f, e);
        }
    }

    private static int version(String json) {
        try { JsonObject o = new JsonParser().parse(json).getAsJsonObject(); return o.has("version") ? o.get("version").getAsInt() : 1; } catch (Throwable e) { return 1; }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ progress (saved with the world)

    public static final class Progress extends WorldSavedData {
        public static final String NAME = "tekkitbots_quests";
        final Map<UUID, Set<String>> done = new HashMap<>();
        final Map<UUID, Map<String, Integer>> counters = new HashMap<>();
        final Map<UUID, String> tracked = new HashMap<>();
        public Progress(String n) { super(n); }

        @Override public void readFromNBT(NBTTagCompound nbt) {
            done.clear(); counters.clear(); tracked.clear();
            NBTTagCompound tr = nbt.getCompoundTag("tracked");
            for (String k : tr.getKeySet()) try { tracked.put(UUID.fromString(k), tr.getString(k)); } catch (Exception ignored) {}
            NBTTagCompound d = nbt.getCompoundTag("done");
            for (String k : d.getKeySet()) {
                Set<String> s = new HashSet<>();
                NBTTagList l = d.getTagList(k, 8);
                for (int i = 0; i < l.tagCount(); i++) s.add(l.getStringTagAt(i));
                try { done.put(UUID.fromString(k), s); } catch (Exception ignored) {}
            }
            NBTTagCompound c = nbt.getCompoundTag("counters");
            for (String k : c.getKeySet()) {
                Map<String, Integer> m = new HashMap<>();
                NBTTagCompound t = c.getCompoundTag(k);
                for (String x : t.getKeySet()) m.put(x, t.getInteger(x));
                try { counters.put(UUID.fromString(k), m); } catch (Exception ignored) {}
            }
        }

        @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
            NBTTagCompound d = new NBTTagCompound();
            for (Map.Entry<UUID, Set<String>> e : done.entrySet()) {
                NBTTagList l = new NBTTagList();
                for (String s : e.getValue()) l.appendTag(new NBTTagString(s));
                d.setTag(e.getKey().toString(), l);
            }
            nbt.setTag("done", d);
            NBTTagCompound c = new NBTTagCompound();
            for (Map.Entry<UUID, Map<String, Integer>> e : counters.entrySet()) {
                NBTTagCompound t = new NBTTagCompound();
                for (Map.Entry<String, Integer> x : e.getValue().entrySet()) t.setInteger(x.getKey(), x.getValue());
                c.setTag(e.getKey().toString(), t);
            }
            nbt.setTag("counters", c);
            NBTTagCompound tr = new NBTTagCompound();
            for (Map.Entry<UUID, String> e : tracked.entrySet()) tr.setString(e.getKey().toString(), e.getValue());
            nbt.setTag("tracked", tr);
            return nbt;
        }
    }

    public static Progress progress() {
        net.minecraft.world.World w = BotManager.INSTANCE.server().getWorld(0);
        Progress p = (Progress) w.getMapStorage().getOrLoadData(Progress.class, Progress.NAME);
        if (p == null) { p = new Progress(Progress.NAME); w.getMapStorage().setData(Progress.NAME, p); }
        return p;
    }

    public static boolean done(UUID who, String quest) { Set<String> s = progress().done.get(who); return s != null && s.contains(quest); }

    static int counter(UUID who, String key) { Map<String, Integer> m = progress().counters.get(who); return m == null ? 0 : m.getOrDefault(key, 0); }

    static void bump(EntityPlayer p, String type, ItemStack s, int n) {
        if (byId.isEmpty() || BotManager.INSTANCE.server() == null) return;
        Progress pr = progress();
        for (Quest q : byId.values()) for (QTask t : q.tasks) {
            if (!t.type.equals(type) || t.want == null || !t.want.test(s)) continue;
            pr.counters.computeIfAbsent(p.getUniqueID(), k -> new HashMap<>()).merge(t.counterKey(), n, Integer::sum);
        }
        pr.markDirty();
    }

    // events
    public static void crafted(EntityPlayer p, ItemStack s) { if (p != null && !s.isEmpty() && !p.world.isRemote) bump(p, "craft", s, Math.max(1, s.getCount())); }
    public static void smelted(EntityPlayer p, ItemStack s) { if (p != null && !s.isEmpty() && !p.world.isRemote) bump(p, "smelt", s, Math.max(1, s.getCount())); }
    public static void placed(EntityPlayer p, ItemStack s) { if (p != null && !s.isEmpty() && !p.world.isRemote) bump(p, "place", s, 1); }

    public static void killed(EntityPlayer p, Entity e) {
        if (p == null || p.world.isRemote || byId.isEmpty()) return;
        String id = String.valueOf(EntityList.getKey(e));
        Progress pr = progress();
        for (Quest q : byId.values()) for (QTask t : q.tasks)
            if (t.type.equals("kill") && id.equals(t.entity)) pr.counters.computeIfAbsent(p.getUniqueID(), k -> new HashMap<>()).merge(t.counterKey(), 1, Integer::sum);
        pr.markDirty();
    }

    // ------------------------------------------------------------------ checking

    public static boolean available(UUID who, Quest q) {
        if (!q.usable || done(who, q.id)) return false;
        for (String r : q.requires) if (!done(who, r)) return false;
        return true;
    }

    public static boolean taskDone(EntityPlayer p, QTask t) {
        UUID id = p.getUniqueID();
        switch (t.type) {
            case "item": return count(p, t.want) >= t.count;
            case "craft": case "smelt": case "place": case "kill": return counter(id, t.counterKey()) >= t.count;
            case "visit": return p.dimension == t.dim || counter(id, t.counterKey()) > 0;
            case "depth": return p.posY <= t.y;
            default: return false;
        }
    }

    public static int count(EntityPlayer p, Want w) {
        if (w == null) return 0;
        int n = 0;
        for (ItemStack s : p.inventory.mainInventory) if (!s.isEmpty() && w.test(s)) n += s.getCount();
        for (ItemStack s : p.inventory.armorInventory) if (!s.isEmpty() && w.test(s)) n += s.getCount();
        for (ItemStack s : p.inventory.offHandInventory) if (!s.isEmpty() && w.test(s)) n += s.getCount();
        return n;
    }

    /** Every 40 ticks: has anyone finished a quest? */
    public static void tick(long ticks) {
        if (ticks % 40 != 0 || byId.isEmpty()) return;
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return;
        for (EntityPlayerMP p : s.getPlayerList().getPlayers()) {
            if (p.isDead) continue;
            // visits count once seen
            for (Quest q : byId.values()) for (QTask t : q.tasks)
                if (t.type.equals("visit") && p.dimension == t.dim && counter(p.getUniqueID(), t.counterKey()) == 0) {
                    progress().counters.computeIfAbsent(p.getUniqueID(), k -> new HashMap<>()).put(t.counterKey(), 1);
                    progress().markDirty();
                }
            for (Quest q : byId.values()) {
                if (!available(p.getUniqueID(), q)) continue;
                boolean all = true;
                for (QTask t : q.tasks) if (!taskDone(p, t)) { all = false; break; }
                if (all) complete(p, q);
            }
        }
        QuestNet.tick();
    }

    static void complete(EntityPlayerMP p, Quest q) {
        Progress pr = progress();
        Set<UUID> who = new LinkedHashSet<>();
        who.add(p.getUniqueID());
        Factions.Faction f = BotConfig.shareQuestsInTeam ? Factions.get().of(p.getUniqueID()) : null;
        if (f != null) who.addAll(f.members);
        for (UUID u : who) pr.done.computeIfAbsent(u, k -> new HashSet<>()).add(q.id);
        pr.markDirty();
        if (q.xp > 0) p.addExperience(q.xp);
        if (q.id.equals(pr.tracked.get(p.getUniqueID()))) {
            Quest n = next(p.getUniqueID(), null);
            if (n != null) pr.tracked.put(p.getUniqueID(), n.id); else pr.tracked.remove(p.getUniqueID());
        }
        String title = chapterTitle(q.chapter) + ": " + q.title;
        Bot b = BotManager.INSTANCE.botOf(p);
        if (b != null) { b.talk.diary("finished the quest \"" + q.title + "\""); b.voice.event("quest", q.title); }
        else {
            int usableTotal = 0;
            for (Quest qq : byId.values()) if (qq.usable) usableTotal++;
            BotRoster.recordChapter(BotRoster.CHAPTER_KEY, p.getName(), pr.done.get(p.getUniqueID()).size(), usableTotal);
        }
        for (EntityPlayerMP o : BotManager.INSTANCE.humans()) {
            if (o == p) o.sendMessage(new TextComponentString(TextFormatting.GOLD + "[Quest] " + TextFormatting.RESET + "Done: " + title + nextHint(o)));
            else if (who.contains(o.getUniqueID())) o.sendMessage(new TextComponentString(TextFormatting.GOLD + "[Quest] " + TextFormatting.RESET + p.getName() + " finished " + title + " for the team."));
            else if (b != null && o.getDistance(p) < 64) o.sendMessage(new TextComponentString(TextFormatting.GRAY + "[Quest] " + p.getName() + " finished " + title + "."));
        }
    }

    private static String nextHint(EntityPlayer p) {
        Quest n = next(p.getUniqueID(), null);
        return n == null ? "" : TextFormatting.GRAY + " Next: " + n.title + " (/quests)";
    }

    static String chapterTitle(String id) { for (Chapter c : chapters) if (c.id.equals(id)) return c.title; return id; }

    /** The first quest someone can do now (in book order), optionally skipping some. */
    static Quest next(UUID who, Set<String> skip) {
        for (Chapter c : chapters) for (Quest q : c.quests) if (available(who, q) && (skip == null || !skip.contains(q.id))) return q;
        return null;
    }

    public static String currentFor(EntityPlayer p) {
        if (p == null || byId.isEmpty()) return null;
        Bot b = BotManager.INSTANCE.botOf(p);
        if (b != null && b.focusQuest != null && byId.containsKey(b.focusQuest)) return byId.get(b.focusQuest).title;
        Quest q = next(p.getUniqueID(), null);
        return q == null ? null : q.title;
    }

    public static String summary(EntityPlayer p) {
        int done = 0, total = 0;
        for (Quest q : byId.values()) if (q.usable) { total++; if (done(p.getUniqueID(), q.id)) done++; }
        String cur = currentFor(p);
        return "I've done " + done + " of " + total + " quests." + (cur == null ? "" : " Now: " + cur + ".");
    }

    // ------------------------------------------------------------------ bots

    private static final Map<String, Long> cooldown = new HashMap<>();

    /** What the bot needs for the quest it's on (traders keep it). */
    public static Want neededBy(Bot b) {
        if (b.focusQuest == null) return null;
        Quest q = byId.get(b.focusQuest);
        if (q == null) return null;
        for (QTask t : q.tasks) if (t.want != null && !taskDone(b.entity, t)) return t.want;
        return null;
    }

    /** The next task towards a quest, or null if there's nothing it can work on. */
    /** A player told the bot to drop what it's on: leave this quest alone for a while. */
    public static void skip(Bot b, String questId, int minutes) {
        if (questId != null) cooldown.put(b.uuid + "|" + questId, BotManager.INSTANCE.ticks + 20L * 60 * minutes);
    }

    /** The quest it would take up next, by title, without starting anything (for the model's options). */
    public static String peekNext(Bot b) {
        if (byId.isEmpty()) return null;
        long now = BotManager.INSTANCE.ticks;
        for (Chapter c : chapters) for (Quest q : c.quests) {
            Long cd = cooldown.get(b.uuid + "|" + q.id);
            if (available(b.uuid, q) && (cd == null || cd <= now)) return "\"" + q.title + "\"";
        }
        return null;
    }

    public static Task nextTaskFor(Bot b) {
        if (byId.isEmpty()) return null;
        long now = BotManager.INSTANCE.ticks;
        Set<String> skip = new HashSet<>();
        for (Map.Entry<String, Long> e : cooldown.entrySet()) if (e.getKey().startsWith(b.uuid + "|") && e.getValue() > now) skip.add(e.getKey().substring(e.getKey().indexOf('|') + 1));
        // look a little ahead, so a team spreads out over different quests
        List<Quest> open = new ArrayList<>();
        for (Chapter c : chapters) for (Quest q : c.quests) if (available(b.uuid, q) && !skip.contains(q.id)) open.add(q);
        if (open.isEmpty()) { b.focusQuest = null; return null; }
        Quest q = open.get(0);
        if (open.size() > 1 && Factions.get().of(b.uuid) != null) {
            // a teammate already on the first one: take the next
            for (Bot o : BotManager.INSTANCE.all()) if (o != b && q.id.equals(o.focusQuest) && Factions.get().sameSide(o.uuid, b.uuid)) { q = open.get(Math.min(1 + b.rand.nextInt(2), open.size() - 1)); break; }
        }
        b.focusQuest = q.id;
        for (QTask t : q.tasks) {
            if (taskDone(b.entity, t)) continue;
            Task task = taskFor(b, q, t);
            if (task == null) { cooldown.put(b.uuid + "|" + q.id, now + 20 * 60 * 5); b.focusQuest = null; return null; }
            return new QuestTask(q, task);
        }
        return null;
    }

    static Task taskFor(Bot b, Quest q, QTask t) {
        switch (t.type) {
            case "item": return new Obtain(t.want, t.count);
            case "craft": case "smelt": {
                int left = t.count - counter(b.uuid, t.counterKey());
                return new Obtain(t.want, count(b.entity, t.want) + Math.max(1, left));
            }
            case "place":
                if (count(b.entity, t.want) == 0) return new Obtain(t.want, 1);
                return new Make.PlaceNear(t.want, "quest:" + t.item);
            case "kill": {
                if (Boss.isBossId(t.entity)) {
                    if (Boss.never()) return null;
                    Integer where = bossDim(t.entity);
                    if (where != null && where != b.dim()) return com.mrmcclean.tekkitbots.travel.Dimensions.canTravelTo(where) ? new Travel(where, "to fight the boss") : null;
                    if (where == null && b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(64),
                            e -> e != null && t.entity.equals(String.valueOf(EntityList.getKey(e)))).isEmpty()) return null; // summoned bosses: only when one is out
                    return new Boss.Hunt(t.entity);
                }
                return new Kill(t.entity, t.count - counter(b.uuid, t.counterKey()));
            }
            case "depth": return new Basic.GoTo(new BlockPos(b.entity.posX, t.y, b.entity.posZ), 2, true, 20 * 60 * 3);
            case "visit":
                if (!com.mrmcclean.tekkitbots.travel.Dimensions.canTravelTo(t.dim)) return null;
                return new Travel(t.dim, "for the quest");
            default: return null;
        }
    }

    /** A quest task: remembers to back off from a quest that keeps failing. */
    public static final class QuestTask extends Task {
        final Quest quest;
        QuestTask(Quest q, Task t) { this.quest = q; this.sub = t; }
        @Override public String describe() { return "\"" + quest.title + "\": " + (sub == null ? "checking" : sub.leaf().describe()); }
        @Override protected Status run(Bot b) { return Status.DONE; }
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.FAILED) {
                cooldown.put(b.uuid + "|" + quest.id, BotManager.INSTANCE.ticks + 20 * 60 * 3);
                failure = s.failure;
                return Status.FAILED;
            }
            return Status.DONE;
        }
    }

    /** Fight a number of a kind of mob. */
    static final class Kill extends Task {
        final String id; final int n; int killed; Entity target;
        Kill(String id, int n) { this.id = id; this.n = Math.max(1, n); }
        @Override public String describe() { return "hunting " + id.replace("minecraft:", "").replace('_', ' '); }
        @Override protected Status run(Bot b) {
            if (killed >= n) return Status.DONE;
            if (age > 20 * 60 * 8) return fail("couldn't find enough to fight");
            List<EntityLivingBase> l = b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(48, 16, 48),
                    e -> e != null && e.isEntityAlive() && id.equals(String.valueOf(EntityList.getKey(e))));
            if (l.isEmpty()) return start(new Explore(64));
            l.sort(Comparator.comparingDouble(e -> e.getDistanceSq(b.entity)));
            target = l.get(0);
            return start(new Combat.Fight(target));
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) { if (s instanceof Combat.Fight && st == Status.DONE) killed++; return null; }
    }

    /** Where a boss lives (null: wherever someone summons it). */
    static Integer bossDim(String id) {
        if (id.startsWith("twilightforest:")) return com.mrmcclean.tekkitbots.travel.Dimensions.find(com.mrmcclean.tekkitbots.travel.Dimensions.Kind.TWILIGHT);
        if (id.startsWith("aether_legacy:")) return com.mrmcclean.tekkitbots.travel.Dimensions.find(com.mrmcclean.tekkitbots.travel.Dimensions.Kind.AETHER);
        if (id.equals("minecraft:ender_dragon")) return 1;
        return null;
    }

    static String dimName(int d) {
        if (com.mrmcclean.tekkitbots.travel.Dimensions.kind(d) != com.mrmcclean.tekkitbots.travel.Dimensions.Kind.OTHER) return com.mrmcclean.tekkitbots.travel.Dimensions.displayName(d);
        switch (d) {
            case -1: return "the Nether";
            case 1: return "the End";
            case 7: return "the Twilight Forest";
            case 4: return "the Aether";
            case -28: return "the Moon";
            case -29: return "Mars";
            default: return "dimension " + d;
        }
    }

    // ------------------------------------------------------------------ the quest book screen

    /** The player's next quest and what's left of it, in a line (null when there's none). */
    public static String nextLine(EntityPlayer p) {
        String id = tracked(p);
        Quest q = id != null && byId.containsKey(id) && available(p.getUniqueID(), byId.get(id)) ? byId.get(id) : next(p.getUniqueID(), null);
        if (q == null) return null;
        StringBuilder s = new StringBuilder("\"" + q.title + "\" (" + chapterTitle(q.chapter) + ")");
        List<String> left = new ArrayList<>();
        for (QTask t : q.tasks) if (!taskDone(p, t)) left.add(t.describe() + progressText(p, t));
        if (!left.isEmpty()) s.append(": ").append(String.join(", ", left));
        return s.toString();
    }

    public static String tracked(EntityPlayer p) { return progress().tracked.get(p.getUniqueID()); }

    /** Everything the book screen shows for this player. */
    public static JsonObject bookJson(EntityPlayer p) {
        UUID u = p.getUniqueID();
        JsonObject root = new JsonObject();
        JsonArray cs = new JsonArray();
        for (Chapter c : chapters) {
            JsonObject co = new JsonObject();
            co.addProperty("id", c.id);
            co.addProperty("title", c.title);
            JsonArray qs = new JsonArray();
            int d = 0, t = 0;
            for (Quest q : c.quests) {
                if (!q.usable) continue;
                t++;
                boolean dn = done(u, q.id), av = available(u, q);
                if (dn) d++;
                JsonObject qo = new JsonObject();
                qo.addProperty("id", q.id);
                qo.addProperty("title", q.title);
                qo.addProperty("text", q.text == null ? "" : q.text);
                qo.addProperty("state", dn ? "done" : av ? "open" : "locked");
                qo.addProperty("xp", q.xp);
                JsonArray req = new JsonArray();
                for (String r : q.requires) { Quest rq = byId.get(r); if (rq != null) req.add((done(u, r) ? "+" : "-") + rq.title); }
                qo.add("requires", req);
                JsonArray ts = new JsonArray();
                for (QTask tk : q.tasks) {
                    JsonObject to = new JsonObject();
                    to.addProperty("text", tk.describe() + progressText(p, tk));
                    to.addProperty("done", dn || taskDone(p, tk));
                    ts.add(to);
                }
                qo.add("tasks", ts);
                // who on the team is on it (bots)
                JsonArray on = new JsonArray();
                for (Bot b : BotManager.INSTANCE.all()) if (q.id.equals(b.focusQuest) && (Factions.get().sameSide(b.uuid, u) || u.equals(b.leader))) on.add(b.name);
                qo.add("bots", on);
                qs.add(qo);
            }
            if (t == 0) continue;
            co.addProperty("done", d);
            co.addProperty("total", t);
            co.add("quests", qs);
            cs.add(co);
        }
        root.add("chapters", cs);
        String tr = tracked(p);
        if (tr != null) root.addProperty("tracked", tr);
        Quest n = next(u, null);
        if (n != null) root.addProperty("next", n.id);
        int d = 0, t = 0;
        for (Quest q : byId.values()) if (q.usable) { t++; if (done(u, q.id)) d++; }
        root.addProperty("done", d);
        root.addProperty("total", t);
        root.addProperty("bots", !BotManager.INSTANCE.all().isEmpty());
        return root;
    }

    /** The small panel for the tracked quest: its title, then one line per task (empty: nothing tracked). */
    public static String trackerText(EntityPlayer p) {
        String id = tracked(p);
        Quest q = id == null ? null : byId.get(id);
        if (q == null) return "";
        StringBuilder s = new StringBuilder(TextFormatting.GOLD + q.title);
        for (QTask t : q.tasks) s.append('\n').append(taskDone(p, t) ? TextFormatting.GREEN + "+ " : TextFormatting.GRAY + "- ").append(t.describe()).append(progressText(p, t));
        return s.toString();
    }

    /** /quests info id */
    public static List<String> info(EntityPlayer p, String id) {
        List<String> out = new ArrayList<>();
        Quest q = byId.get(id);
        if (q == null) { for (Quest x : byId.values()) if (x.title.equalsIgnoreCase(id)) q = x; }
        if (q == null || !q.usable) { out.add("No quest called " + id + " (/quests <chapter> lists them)."); return out; }
        UUID u = p.getUniqueID();
        out.add(TextFormatting.GOLD + q.title + TextFormatting.GRAY + " [" + q.id + "] " + chapterTitle(q.chapter) + (done(u, q.id) ? TextFormatting.GREEN + " done" : available(u, q) ? TextFormatting.YELLOW + " open" : TextFormatting.DARK_GRAY + " locked"));
        if (q.text != null && !q.text.isEmpty()) out.add(TextFormatting.ITALIC + q.text);
        if (!q.requires.isEmpty()) {
            StringBuilder r = new StringBuilder("Needs: ");
            for (String x : q.requires) { Quest rq = byId.get(x); if (rq != null) r.append(done(u, x) ? TextFormatting.GREEN : TextFormatting.RED).append(rq.title).append(TextFormatting.RESET).append("  "); }
            out.add(r.toString());
        }
        for (QTask t : q.tasks) out.add("  " + (taskDone(p, t) ? TextFormatting.GREEN + "+ " : TextFormatting.GRAY + "- ") + t.describe() + progressText(p, t));
        if (q.xp > 0) out.add(TextFormatting.GRAY + "Reward: " + q.xp + " xp");
        out.add(TextFormatting.GRAY + "/quests track " + q.id + "   /quests help " + q.id);
        return out;
    }

    public static Quest find(String idOrTitle) {
        Quest q = byId.get(idOrTitle);
        if (q != null) return q;
        for (Quest x : byId.values()) if (x.title.equalsIgnoreCase(idOrTitle)) return x;
        return null;
    }

    // ------------------------------------------------------------------ /quests

    public static List<String> book(EntityPlayer p, String chapter) {
        List<String> out = new ArrayList<>();
        UUID u = p.getUniqueID();
        if (chapter == null) {
            out.add(TextFormatting.GOLD + "Quest book" + TextFormatting.RESET + " (/quests <chapter>, /quests info|track|help <id>; J opens the book if you have the mod)");
            for (Chapter c : chapters) {
                int d = 0, t = 0;
                for (Quest q : c.quests) if (q.usable) { t++; if (done(u, q.id)) d++; }
                if (t == 0) continue;
                out.add((d == t ? TextFormatting.GREEN : d > 0 ? TextFormatting.YELLOW : TextFormatting.GRAY) + c.id + TextFormatting.RESET + "  " + c.title + "  " + d + "/" + t);
            }
            Quest n = next(u, null);
            if (n != null) {
                out.add(TextFormatting.AQUA + "Next: " + n.title + TextFormatting.RESET + " (" + chapterTitle(n.chapter) + ")");
                for (QTask t : n.tasks) out.add("  " + (taskDone(p, t) ? TextFormatting.GREEN + "✔ " : TextFormatting.GRAY + "• ") + t.describe() + progressText(p, t));
            }
            return out;
        }
        for (Chapter c : chapters) {
            if (!c.id.equalsIgnoreCase(chapter) && !c.title.equalsIgnoreCase(chapter)) continue;
            out.add(TextFormatting.GOLD + c.title);
            for (Quest q : c.quests) {
                if (!q.usable) continue;
                boolean d = done(u, q.id), a = available(u, q);
                out.add((d ? TextFormatting.GREEN + "✔ " : a ? TextFormatting.YELLOW + "• " : TextFormatting.DARK_GRAY + "• ") + q.title + TextFormatting.DARK_GRAY + " [" + q.id + "]" + TextFormatting.RESET
                        + (a ? ": " + describeTasks(p, q) : ""));
            }
            return out;
        }
        out.add("No chapter called " + chapter + ".");
        return out;
    }

    private static String describeTasks(EntityPlayer p, Quest q) {
        StringBuilder s = new StringBuilder();
        for (QTask t : q.tasks) { if (s.length() > 0) s.append(", "); s.append(t.describe()).append(progressText(p, t)); }
        return s.toString();
    }

    private static String progressText(EntityPlayer p, QTask t) {
        switch (t.type) {
            case "item": return t.count > 1 ? " (" + Math.min(t.count, count(p, t.want)) + "/" + t.count + ")" : "";
            case "craft": case "smelt": case "kill": case "place": return t.count > 1 ? " (" + Math.min(t.count, counter(p.getUniqueID(), t.counterKey())) + "/" + t.count + ")" : "";
            default: return "";
        }
    }
}
