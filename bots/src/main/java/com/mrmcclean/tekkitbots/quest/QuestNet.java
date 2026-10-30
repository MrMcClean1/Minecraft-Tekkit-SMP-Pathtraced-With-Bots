package com.mrmcclean.tekkitbots.quest;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.plan.Want;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The quest book screen's link to the server. Players with the mod press J: the client asks, the server sends their
 * book (chapters, quests, what's done, task progress), and while a quest is tracked a small progress panel stays up.
 * Players without the mod use /quests in chat instead; nothing is ever sent to them.
 */
public final class QuestNet {
    private QuestNet() {}

    public static SimpleNetworkWrapper NET;
    /** Set by the client side: what to do with the book and the tracker lines when they arrive. */
    public static Consumer<String> onBook, onTracker, onBots;
    /** Players whose game has the mod (they asked for something). */
    static final Set<UUID> modded = new HashSet<>();
    static final Map<UUID, String> lastTracker = new HashMap<>();

    public static void init() {
        NET = NetworkRegistry.INSTANCE.newSimpleChannel(TekkitBots.MODID);
        NET.registerMessage(Request.Handler.class, Request.class, 0, Side.SERVER);
        NET.registerMessage(Data.Handler.class, Data.class, 1, Side.CLIENT);
    }

    // ------------------------------------------------------------------ messages

    /** Client to server: 0 open the book, 1 track a quest, 2 untrack, 3 ask a bot to help with a quest, 4 hello (has the mod), 5 the bot menu's list, 6 a bot menu order ("names\ttext"). */
    public static final class Request implements IMessage {
        public int what; public String quest = "";
        public Request() {}
        public Request(int what, String quest) { this.what = what; this.quest = quest == null ? "" : quest; }
        @Override public void fromBytes(ByteBuf b) { what = b.readByte(); quest = readString(b); }
        @Override public void toBytes(ByteBuf b) { b.writeByte(what); writeString(b, quest); }

        public static final class Handler implements IMessageHandler<Request, IMessage> {
            @Override public IMessage onMessage(Request m, MessageContext ctx) {
                EntityPlayerMP p = ctx.getServerHandler().player;
                p.getServerWorld().addScheduledTask(() -> handle(p, m));
                return null;
            }
        }
    }

    /** Server to client: 0 the whole book (gzipped JSON), 1 the tracker lines, 2 the bot menu's list (JSON). */
    public static final class Data implements IMessage {
        public int what; public String text = "";
        public Data() {}
        Data(int what, String text) { this.what = what; this.text = text; }
        @Override public void fromBytes(ByteBuf b) {
            what = b.readByte();
            byte[] z = new byte[b.readInt()];
            b.readBytes(z);
            text = gunzip(z);
        }
        @Override public void toBytes(ByteBuf b) {
            b.writeByte(what);
            byte[] z = gzip(text);
            b.writeInt(z.length);
            b.writeBytes(z);
        }

        public static final class Handler implements IMessageHandler<Data, IMessage> {
            @Override public IMessage onMessage(Data m, MessageContext ctx) {
                Consumer<String> c = m.what == 0 ? onBook : m.what == 2 ? onBots : onTracker;
                if (c != null) c.accept(m.text);
                return null;
            }
        }
    }

    // ------------------------------------------------------------------ server side

    static void handle(EntityPlayerMP p, Request m) {
        if (QuestBook.byId.isEmpty() || BotManager.INSTANCE.server() == null) return;
        modded.add(p.getUniqueID());
        switch (m.what) {
            case 1: track(p, m.quest); break;
            case 2: track(p, null); break;
            case 3: askForHelp(p, m.quest); break;
            case 4: lastTracker.remove(p.getUniqueID()); sendTracker(p); return;
            case 5: NET.sendTo(new Data(2, com.mrmcclean.tekkitbots.social.BotMenu.list(p).toString()), p); return;
            case 6: com.mrmcclean.tekkitbots.social.BotMenu.order(p, m.quest); NET.sendTo(new Data(2, com.mrmcclean.tekkitbots.social.BotMenu.list(p).toString()), p); return;
            default: break;
        }
        if (m.what <= 3) NET.sendTo(new Data(0, QuestBook.bookJson(p).toString()), p);
        sendTracker(p);
    }

    public static void track(EntityPlayer p, String quest) {
        QuestBook.Progress pr = QuestBook.progress();
        if (quest == null || !QuestBook.byId.containsKey(quest)) pr.tracked.remove(p.getUniqueID());
        else pr.tracked.put(p.getUniqueID(), quest);
        pr.markDirty();
        lastTracker.remove(p.getUniqueID());
    }

    /** Every 40 ticks: the tracker for players with the mod, when it changed. */
    static void tick() {
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return;
        for (EntityPlayerMP p : s.getPlayerList().getPlayers()) {
            if (BotManager.INSTANCE.isBot(p)) continue;
            if (modded.contains(p.getUniqueID())) { sendTracker(p); continue; }
            // no mod: a line over the hotbar whenever the tracked quest moves on
            String t = QuestBook.trackerText(p);
            String was = lastTracker.put(p.getUniqueID(), t);
            if (t.isEmpty() || t.equals(was) || was == null) continue;
            String[] lines = t.split("\n");
            int done = 0;
            for (int i = 1; i < lines.length; i++) if (lines[i].contains(TextFormatting.GREEN + "+")) done++;
            p.sendStatusMessage(new TextComponentString(lines[0] + TextFormatting.RESET + "  " + done + "/" + (lines.length - 1) + " tasks"), true);
        }
    }

    static void sendTracker(EntityPlayerMP p) {
        String t = QuestBook.trackerText(p);
        if (t.equals(lastTracker.get(p.getUniqueID()))) return;
        lastTracker.put(p.getUniqueID(), t);
        NET.sendTo(new Data(1, t), p);
    }

    public static void loggedOut(EntityPlayer p) { modded.remove(p.getUniqueID()); lastTracker.remove(p.getUniqueID()); }

    /**
     * The nearest bot on the player's side (or any friendly bot close by) takes on the quest's first unfinished
     * item: it fetches and brings it, or comes along for a fight.
     */
    public static void askForHelp(EntityPlayer p, String questId) {
        QuestBook.Quest q = QuestBook.byId.get(questId);
        if (q == null) return;
        QuestBook.QTask need = null;
        for (QuestBook.QTask t : q.tasks) if (!QuestBook.taskDone(p, t)) { need = t; break; }
        if (need == null) { p.sendMessage(new TextComponentString(TextFormatting.GRAY + "That quest is already done.")); return; }
        Bot best = null;
        double bd = Double.MAX_VALUE;
        Factions fs = Factions.get();
        for (Bot b : BotManager.INSTANCE.all()) {
            if (b.entity == null || b.dim() != p.dimension) continue;
            boolean side = fs.sameSide(b.uuid, p.getUniqueID()) || p.getUniqueID().equals(b.leader);
            double d = b.entity.getDistanceSq(p);
            if (!side && (d > 64 * 64 || b.opinion.getOrDefault(p.getUniqueID(), 0) < 0)) continue;
            if (side) d /= 4; // teammates first
            if (b.orders.size() > 2) continue;
            if (d < bd) { bd = d; best = b; }
        }
        if (best == null) { p.sendMessage(new TextComponentString(TextFormatting.GRAY + "No bot near enough to help (teammates help from anywhere in this dimension).")); return; }
        Bot.Order o;
        switch (need.type) {
            case "item": case "craft": case "smelt": case "place": {
                Want w = need.want;
                if (w == null) return;
                o = new Bot.Order(Bot.Order.Kind.OBTAIN, p.getUniqueID());
                o.want = w;
                o.count = Math.max(1, need.type.equals("item") ? need.count - QuestBook.count(p, w) : need.type.equals("place") ? 1 : need.count);
                o.deliver = true;
                best.say("I'll get you " + o.count + " " + w.name() + " for \"" + q.title + "\", " + p.getName() + ".");
                break;
            }
            case "kill": case "visit":
                o = new Bot.Order(Bot.Order.Kind.FOLLOW, p.getUniqueID());
                best.leader = p.getUniqueID();
                best.say("I'm with you for \"" + q.title + "\", " + p.getName() + ". Lead the way.");
                break;
            default:
                best.say("I'm not sure how to help with that one, " + p.getName() + ".");
                return;
        }
        best.orders.addLast(o);
    }

    // ------------------------------------------------------------------ bytes

    static void writeString(ByteBuf b, String s) { byte[] d = s.getBytes(StandardCharsets.UTF_8); b.writeShort(d.length); b.writeBytes(d); }
    static String readString(ByteBuf b) { byte[] d = new byte[b.readUnsignedShort()]; b.readBytes(d); return new String(d, StandardCharsets.UTF_8); }

    static byte[] gzip(String s) {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (GZIPOutputStream z = new GZIPOutputStream(o)) { z.write(s.getBytes(StandardCharsets.UTF_8)); }
            return o.toByteArray();
        } catch (Exception e) { return new byte[0]; }
    }

    static String gunzip(byte[] d) {
        try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(d))) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    static JsonArray arr(List<String> l) { JsonArray a = new JsonArray(); for (String s : l) a.add(s); return a; }
    static JsonObject obj() { return new JsonObject(); }
}
