package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.Locale;

/**
 * The server side of the bot quick menu (H): the list of bots with what the menu shows, and the orders its buttons
 * send. A button sends the same words you'd say in chat ("follow me", "bring me 16 iron"), so every permission,
 * claim and opinion check is the same as chat. Admin buttons run the /bot command as you, so they need op.
 */
public final class BotMenu {
    private BotMenu() {}

    public static JsonObject list(EntityPlayerMP p) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (Bot b : BotManager.INSTANCE.all()) {
            JsonObject j = new JsonObject();
            j.addProperty("name", b.name);
            j.addProperty("online", b.entity != null);
            if (b.entity != null) {
                j.addProperty("health", (int) b.entity.getHealth());
                j.addProperty("dim", b.dim());
                j.addProperty("dist", b.entity.dimension == p.dimension ? (int) b.entity.getDistance(p) : -1);
                j.addProperty("x", (int) Math.floor(b.entity.posX)); j.addProperty("y", (int) Math.floor(b.entity.posY)); j.addProperty("z", (int) Math.floor(b.entity.posZ));
            }
            j.addProperty("doing", Chat.statusLine(b));
            j.addProperty("role", b.personality.role.name().toLowerCase(Locale.ROOT) + (b.roleGiven ? "" : " (its own pick)"));
            j.addProperty("quests", b.questState());
            int op = b.opinion.getOrDefault(p.getUniqueID(), 0);
            j.addProperty("feels", op > 40 ? "likes you a lot" : op > 10 ? "friendly" : op < -40 ? "hates you" : op < -10 ? "wary of you" : "neutral");
            j.addProperty("team", Factions.get().sameSide(p.getUniqueID(), b.uuid));
            j.addProperty("following", p.getUniqueID().equals(b.leader));
            j.addProperty("said", b.lastLine == null ? "" : b.lastLine);
            j.addProperty("died", b.lastDeath != null);
            j.addProperty("inventory", Chat.inventoryLine(b));
            a.add(j);
        }
        o.add("bots", a);
        o.addProperty("op", BotManager.INSTANCE.server() != null && BotManager.INSTANCE.server().getPlayerList().canSendCommands(p.getGameProfile()));
        return o;
    }

    /** "Ash,Bea\tfollow me" (an order for those bots), or "Ash\t/bot unstuck Ash" (a command run as the player). */
    public static void order(EntityPlayerMP p, String m) {
        int tab = m.indexOf('\t');
        if (tab < 0) return;
        String text = m.substring(tab + 1).trim();
        if (text.isEmpty() || text.length() > 200) return;
        if (text.startsWith("/")) {
            if (BotManager.INSTANCE.server() != null) BotManager.INSTANCE.server().getCommandManager().executeCommand(p, text);
            return;
        }
        for (String n : m.substring(0, tab).split(",")) {
            Bot b = BotManager.INSTANCE.byName(n.trim());
            if (b == null || b.entity == null) continue;
            Chat.hear(b, p, text, true);
        }
    }
}
