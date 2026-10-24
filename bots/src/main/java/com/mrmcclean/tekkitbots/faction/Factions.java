package com.mrmcclean.tekkitbots.faction;

import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;

import java.util.*;

/**
 * Factions (teams) for players and bots alike: members, a leader, allies and enemies, and claimed chunks. Each
 * faction is also a vanilla scoreboard team (coloured names, no friendly fire), so the game and other mods see the
 * same teams. Saved with the world.
 */
public final class Factions extends WorldSavedData {
    public static final String NAME = "tekkitbots_factions";

    public static final class Faction {
        public String name;
        public UUID leader;
        public final Set<UUID> members = new LinkedHashSet<>();
        public final Set<UUID> invited = new HashSet<>();
        public final Set<String> allies = new HashSet<>(), enemies = new HashSet<>();
        public final Set<String> claims = new HashSet<>(); // "dim:cx:cz"
        public boolean open;
        public String color = "WHITE";
        /** Requests members have posted ("item|count|who"), for teammates to help with. */
        public final List<String> board = new ArrayList<>();
    }

    public final Map<String, Faction> byName = new LinkedHashMap<>();
    private final Map<UUID, String> memberOf = new HashMap<>();
    private final Map<String, String> claimOwner = new HashMap<>();

    public Factions(String name) { super(name); }

    public static Factions get() {
        MinecraftServer s = BotManager.INSTANCE.server();
        World w = s.getWorld(0);
        Factions f = (Factions) w.getMapStorage().getOrLoadData(Factions.class, NAME);
        if (f == null) { f = new Factions(NAME); w.getMapStorage().setData(NAME, f); }
        return f;
    }

    public Faction of(UUID player) { String n = memberOf.get(player); return n == null ? null : byName.get(n.toLowerCase()); }
    public Faction named(String name) { return name == null ? null : byName.get(name.toLowerCase()); }

    public static String claimKey(int dim, int cx, int cz) { return dim + ":" + cx + ":" + cz; }
    public Faction claimAt(int dim, int cx, int cz) { String n = claimOwner.get(claimKey(dim, cx, cz)); return n == null ? null : named(n); }

    public boolean sameSide(UUID a, UUID b) {
        if (a.equals(b)) return true;
        Faction fa = of(a), fb = of(b);
        return fa != null && fa == fb;
    }

    public boolean allied(Faction a, Faction b) { return a != null && b != null && (a == b || a.allies.contains(b.name.toLowerCase()) && b.allies.contains(a.name.toLowerCase())); }
    public boolean enemies(Faction a, Faction b) { return a != null && b != null && a != b && (a.enemies.contains(b.name.toLowerCase()) || b.enemies.contains(a.name.toLowerCase())); }

    // ------------------------------------------------------------------ changes

    public Faction create(String name, UUID leader) {
        if (named(name) != null || of(leader) != null) return null;
        Faction f = new Faction();
        f.name = name;
        f.leader = leader;
        TextFormatting[] colours = {TextFormatting.AQUA, TextFormatting.GOLD, TextFormatting.GREEN, TextFormatting.LIGHT_PURPLE, TextFormatting.YELLOW, TextFormatting.RED, TextFormatting.BLUE, TextFormatting.DARK_GREEN};
        f.color = colours[Math.abs(name.hashCode()) % colours.length].name();
        byName.put(name.toLowerCase(), f);
        join(f, leader);
        markDirty();
        return f;
    }

    public void join(Faction f, UUID who) {
        leave(who);
        f.members.add(who);
        f.invited.remove(who);
        memberOf.put(who, f.name);
        syncTeam(f);
        markDirty();
    }

    public void leave(UUID who) {
        Faction f = of(who);
        if (f == null) return;
        f.members.remove(who);
        memberOf.remove(who);
        removeFromTeam(who);
        if (f.members.isEmpty()) disband(f);
        else if (who.equals(f.leader)) f.leader = f.members.iterator().next();
        markDirty();
    }

    public void disband(Faction f) {
        for (UUID m : new ArrayList<>(f.members)) { memberOf.remove(m); removeFromTeam(m); }
        for (String c : f.claims) claimOwner.remove(c);
        byName.remove(f.name.toLowerCase());
        for (Faction o : byName.values()) { o.allies.remove(f.name.toLowerCase()); o.enemies.remove(f.name.toLowerCase()); }
        try {
            Scoreboard sb = BotManager.INSTANCE.server().getWorld(0).getScoreboard();
            ScorePlayerTeam t = sb.getTeam(teamName(f));
            if (t != null) sb.removeTeam(t);
        } catch (Throwable ignored) {}
        markDirty();
    }

    /** False if it's someone else's, or the faction is at its limit. */
    public boolean claim(Faction f, int dim, int cx, int cz, int perMember) {
        String k = claimKey(dim, cx, cz);
        if (claimOwner.containsKey(k)) return false;
        if (f.claims.size() >= perMember * Math.max(1, f.members.size())) return false;
        f.claims.add(k);
        claimOwner.put(k, f.name);
        markDirty();
        return true;
    }

    public boolean unclaim(Faction f, int dim, int cx, int cz) {
        String k = claimKey(dim, cx, cz);
        if (!f.name.equals(claimOwner.get(k))) return false;
        f.claims.remove(k);
        claimOwner.remove(k);
        markDirty();
        return true;
    }

    // ------------------------------------------------------------------ scoreboard teams

    static String teamName(Faction f) { String n = "f_" + f.name.replaceAll("[^A-Za-z0-9_]", ""); return n.length() > 16 ? n.substring(0, 16) : n; }

    public void syncTeam(Faction f) {
        try {
            MinecraftServer s = BotManager.INSTANCE.server();
            Scoreboard sb = s.getWorld(0).getScoreboard();
            ScorePlayerTeam t = sb.getTeam(teamName(f));
            if (t == null) t = sb.createTeam(teamName(f));
            TextFormatting c = TextFormatting.getValueByName(f.color);
            if (c != null) { t.setColor(c); t.setPrefix(c.toString()); t.setSuffix(TextFormatting.RESET.toString()); }
            t.setAllowFriendlyFire(false);
            t.setSeeFriendlyInvisiblesEnabled(true);
            t.setDisplayName(f.name);
            for (UUID m : f.members) {
                String n = nameOf(m);
                if (n != null && !t.getMembershipCollection().contains(n)) sb.addPlayerToTeam(n, t.getName());
            }
        } catch (Throwable ignored) {}
    }

    private void removeFromTeam(UUID who) {
        try {
            String n = nameOf(who);
            if (n == null) return;
            Scoreboard sb = BotManager.INSTANCE.server().getWorld(0).getScoreboard();
            if (sb.getPlayersTeam(n) != null && sb.getPlayersTeam(n).getName().startsWith("f_")) sb.removePlayerFromTeams(n);
        } catch (Throwable ignored) {}
    }

    public static String nameOf(UUID id) {
        MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return null;
        net.minecraft.entity.player.EntityPlayerMP p = s.getPlayerList().getPlayerByUUID(id);
        if (p != null) return p.getName();
        com.mojang.authlib.GameProfile g = s.getPlayerProfileCache().getProfileByUUID(id);
        if (g != null) return g.getName();
        com.mrmcclean.tekkitbots.Bot b = BotManager.INSTANCE.get(id);
        return b == null ? null : b.name;
    }

    // ------------------------------------------------------------------ saving

    @Override public void readFromNBT(NBTTagCompound nbt) {
        byName.clear(); memberOf.clear(); claimOwner.clear();
        NBTTagList l = nbt.getTagList("factions", 10);
        for (int i = 0; i < l.tagCount(); i++) {
            NBTTagCompound t = l.getCompoundTagAt(i);
            Faction f = new Faction();
            f.name = t.getString("name");
            try { f.leader = UUID.fromString(t.getString("leader")); } catch (Exception e) { continue; }
            for (String m : list(t, "members")) try { UUID u = UUID.fromString(m); f.members.add(u); memberOf.put(u, f.name); } catch (Exception ignored) {}
            f.allies.addAll(list(t, "allies"));
            f.enemies.addAll(list(t, "enemies"));
            for (String c : list(t, "claims")) { f.claims.add(c); claimOwner.put(c, f.name); }
            f.board.addAll(list(t, "board"));
            f.open = t.getBoolean("open");
            f.color = t.getString("color");
            byName.put(f.name.toLowerCase(), f);
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        NBTTagList l = new NBTTagList();
        for (Faction f : byName.values()) {
            NBTTagCompound t = new NBTTagCompound();
            t.setString("name", f.name);
            t.setString("leader", f.leader.toString());
            List<String> m = new ArrayList<>();
            for (UUID u : f.members) m.add(u.toString());
            t.setTag("members", tags(m));
            t.setTag("allies", tags(f.allies));
            t.setTag("enemies", tags(f.enemies));
            t.setTag("claims", tags(f.claims));
            t.setTag("board", tags(f.board));
            t.setBoolean("open", f.open);
            t.setString("color", f.color);
            l.appendTag(t);
        }
        nbt.setTag("factions", l);
        return nbt;
    }

    private static List<String> list(NBTTagCompound t, String k) {
        List<String> out = new ArrayList<>();
        NBTTagList l = t.getTagList(k, 8);
        for (int i = 0; i < l.tagCount(); i++) out.add(l.getStringTagAt(i));
        return out;
    }

    private static NBTTagList tags(Collection<String> c) {
        NBTTagList l = new NBTTagList();
        for (String s : c) l.appendTag(new NBTTagString(s));
        return l;
    }

    /** Team of the scoreboard: friends don't hurt each other (vanilla handles it once both are on the team). */
    public static boolean friendlyFireOff(Team t) { return t != null && !t.getAllowFriendlyFire(); }
}
