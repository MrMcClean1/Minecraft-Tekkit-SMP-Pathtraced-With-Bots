package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.quest.QuestNet;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.RayTraceResult;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.*;

/**
 * The bot quick menu (H): your bots down the left (click to pick one, shift-click for several), orders on the
 * right, and what the picked bot is up to. Look at a bot and press H to open it with that bot picked. Each button
 * sends the same words as chat, so it works just like telling them.
 */
public class GuiBotMenu extends GuiScreen {
    static volatile JsonObject data;
    static String lookedAt;
    final Set<String> picked = new LinkedHashSet<>();
    GuiTextField item;
    String note = "";
    int tab; // 0 orders, 1 jobs and quests, 2 team and admin
    private static final String[] ROLES = {"miner", "lumberjack", "builder", "explorer", "fighter", "trader", "technician"};
    int role;
    boolean fullTime;

    /** For the bot test: open it, and how many bots and order buttons it shows. */
    public static void openForTest() { Minecraft.getMinecraft().addScheduledTask(GuiBotMenu::open); }
    public static int[] shownForTest() {
        net.minecraft.client.gui.GuiScreen s = Minecraft.getMinecraft().currentScreen;
        if (!(s instanceof GuiBotMenu)) return null;
        int bots = 0, orders = 0;
        for (GuiButton b : ((GuiBotMenu) s).buttonList) { if (b.id >= 1000 && b.id < 2000) bots++; else if (b.id >= 2000 && b.id < 3000) orders++; }
        return new int[]{bots, orders};
    }

    static void open() {
        Minecraft mc = Minecraft.getMinecraft();
        lookedAt = null;
        RayTraceResult r = mc.objectMouseOver;
        if (r != null && r.typeOfHit == RayTraceResult.Type.ENTITY && r.entityHit != null) lookedAt = r.entityHit.getName();
        else {
            // a bot near the crosshair a bit further out
            Entity best = null; double bd = 0.97;
            for (Entity e : mc.world.playerEntities) {
                if (e == mc.player || e.getDistance(mc.player) > 32) continue;
                net.minecraft.util.math.Vec3d to = e.getPositionEyes(1).subtract(mc.player.getPositionEyes(1)).normalize();
                double d = to.dotProduct(mc.player.getLook(1));
                if (d > bd) { bd = d; best = e; }
            }
            if (best != null) lookedAt = best.getName();
        }
        QuestNet.NET.sendToServer(new QuestNet.Request(5, ""));
        mc.displayGuiScreen(new GuiBotMenu());
    }

    static void received(String json) {
        try { data = new JsonParser().parse(json).getAsJsonObject(); } catch (Exception ignored) {}
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> { if (mc.currentScreen instanceof GuiBotMenu) mc.currentScreen.initGui(); });
    }

    List<JsonObject> bots() {
        List<JsonObject> l = new ArrayList<>();
        JsonObject d = data;
        if (d == null || !d.has("bots")) return l;
        for (JsonElement e : d.getAsJsonArray("bots")) l.add(e.getAsJsonObject());
        return l;
    }

    boolean op() { JsonObject d = data; return d != null && d.has("op") && d.get("op").getAsBoolean(); }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        List<JsonObject> bots = bots();
        if (picked.isEmpty() && lookedAt != null) for (JsonObject b : bots) if (b.get("name").getAsString().equals(lookedAt)) picked.add(lookedAt);
        if (picked.isEmpty() && bots.size() == 1) picked.add(bots.get(0).get("name").getAsString());
        int left = width / 2 - 200, top = 28;
        for (int i = 0; i < Math.min(bots.size(), 10); i++) {
            String n = bots.get(i).get("name").getAsString();
            buttonList.add(new GuiButton(1000 + i, left, top + i * 22, 100, 20, (picked.contains(n) ? "> " : "") + n));
        }
        int x = left + 108, y = top;
        String[] tabs = {"Orders", "Jobs & quests", "Team & admin"};
        for (int i = 0; i < 3; i++) buttonList.add(new GuiButton(900 + i, x + i * 98, y, 94, 20, (tab == i ? "[" + tabs[i] + "]" : tabs[i])));
        y += 26;
        List<String[]> b = new ArrayList<>();
        if (tab == 0) {
            b.add(new String[]{"Follow me", "follow me"}); b.add(new String[]{"Stay here", "stay here"}); b.add(new String[]{"Come here", "come here"});
            b.add(new String[]{"Protect me", "protect me"}); b.add(new String[]{"Go home", "go home"}); b.add(new String[]{"Set home here", "set home here"});
            b.add(new String[]{"Stop", "stop"}); b.add(new String[]{"Skip that", "skip that"}); b.add(new String[]{"Get unstuck", "get unstuck"});
            b.add(new String[]{"Go to bed", "go to bed"}); b.add(new String[]{"Explore", "go exploring"}); b.add(new String[]{"Build a house", "build a house"}); b.add(new String[]{"Set up a base", "set up a base"});
            b.add(new String[]{"Go mining", "go mining"}); b.add(new String[]{"Farm wood", "farm wood"}); b.add(new String[]{"What are you doing?", "what are you doing"});
            b.add(new String[]{"What next?", "what next"}); b.add(new String[]{"Names off", "/bot nametags off"}); b.add(new String[]{"Names on", "/bot nametags on"});
            b.add(new String[]{"Chat: all", "/bot chat all"}); b.add(new String[]{"Chat: replies", "/bot chat replies"}); b.add(new String[]{"Chat: off", "/bot chat off"});
        } else if (tab == 1) {
            b.add(new String[]{"Role: " + ROLES[role], "#role"}); b.add(new String[]{fullTime ? "Full-time: ON" : "Full-time: OFF", "#full"}); b.add(new String[]{"Give the job", "#give"});
            b.add(new String[]{"Quests on", "go back to questing"}); b.add(new String[]{"Quests off", "stop questing"}); b.add(new String[]{"Break 10 min", "take a 10 minute break from quests"});
            b.add(new String[]{"Break 30 min", "take a 30 minute break from quests"}); b.add(new String[]{"Break 60 min", "no quests for an hour"}); b.add(new String[]{"Quest status", "are you on quests"});
            b.add(new String[]{"Get your stuff", "go get your stuff"}); b.add(new String[]{"Leave it", "leave it"}); b.add(new String[]{"What did you do today?", "what did you do today"});
        } else {
            b.add(new String[]{"Join my team", "join my team"}); b.add(new String[]{"Leave team", "leave my team"}); b.add(new String[]{"Trade", "what do you sell"});
            b.add(new String[]{"Be quieter", "be quieter please"}); b.add(new String[]{"Be chattier", "be chattier"}); b.add(new String[]{"Hi", "hi"});
            if (op()) {
                b.add(new String[]{"Teleport to me", "/bot tp %s"}); b.add(new String[]{"Unstuck (cmd)", "/bot unstuck %s"}); b.add(new String[]{"Cancel (cmd)", "/bot cancel %s"});
                b.add(new String[]{"Roll back 10 min", "/bot rollback %s 10"}); b.add(new String[]{"Status", "/bot status %s"}); b.add(new String[]{"Model status", "/bot model"});
                // the AI model off frees its graphics memory for the path tracer (singleplayer: the model runs on this PC)
                b.add(new String[]{"AI model off", "/bot model off"}); b.add(new String[]{"AI model on", "/bot model on"});
                // optional features (off by default): bot towns and the progression run
                b.add(new String[]{"Towns on", "/bot town on"}); b.add(new String[]{"Found town here", "/bot town start"}); b.add(new String[]{"Town status", "/bot town"});
                b.add(new String[]{"Progress run on", "/bot progress on"}); b.add(new String[]{"Start run", "/bot progress start %s"}); b.add(new String[]{"Run summary", "/bot progress"});
                b.add(new String[]{"Machine help on", "/bot doctor on"}); b.add(new String[]{"Machine help off", "/bot doctor off"}); b.add(new String[]{"Towns off", "/bot town off"});
                b.add(new String[]{"Voice on (restart)", "/bot voice on"}); b.add(new String[]{"Voice off", "/bot voice off"}); b.add(new String[]{"Voice status", "/bot voice"});
            }
        }
        for (int i = 0; i < b.size(); i++) {
            GuiButton g = new GuiButton(2000 + i, x + (i % 3) * 98, y + (i / 3) * 22, 94, 20, b.get(i)[0]);
            g.enabled = !picked.isEmpty() || b.get(i)[1].startsWith("/bot model");
            buttonList.add(g);
            cmds.put(2000 + i, b.get(i)[1]);
        }
        y += ((b.size() + 2) / 3) * 22 + 4;
        if (tab == 0) {
            if (item == null) { item = new GuiTextField(1, fontRenderer, x, y, 192, 20); item.setMaxStringLength(60); item.setText("16 iron"); }
            item.x = x; item.y = y;
            buttonList.add(new GuiButton(3000, x + 196, y, 94, 20, "Bring me this"));
            buttonList.add(new GuiButton(3001, x + 196, y + 22, 94, 20, "Get this"));
            infoY = y + 48;
        } else infoY = y + 4;
        buttonList.add(new GuiButton(3100, width / 2 + 100, height - 26, 100, 20, "Done"));
        buttonList.add(new GuiButton(3101, width / 2 - 2, height - 26, 98, 20, "Refresh"));
    }

    final Map<Integer, String> cmds = new HashMap<>();
    int infoY;

    void send(String text) {
        if (text.startsWith("/")) {
            if (!text.contains("%s")) QuestNet.NET.sendToServer(new QuestNet.Request(6, "\t" + text));
            else for (String n : picked) QuestNet.NET.sendToServer(new QuestNet.Request(6, n + "\t" + text.replace("%s", n)));
        } else {
            if (picked.isEmpty()) return;
            QuestNet.NET.sendToServer(new QuestNet.Request(6, String.join(",", picked) + "\t" + text));
        }
        note = "Sent: " + text.replace("%s", String.join(", ", picked));
    }

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        if (b.id >= 1000 && b.id < 1100) {
            List<JsonObject> bots = bots();
            String n = bots.get(b.id - 1000).get("name").getAsString();
            if (isShiftKeyDown()) { if (!picked.remove(n)) picked.add(n); }
            else { boolean only = picked.size() == 1 && picked.contains(n); picked.clear(); if (!only) picked.add(n); }
        } else if (b.id >= 900 && b.id < 910) tab = b.id - 900;
        else if (b.id == 3000) send("bring me " + item.getText());
        else if (b.id == 3001) send("get " + item.getText());
        else if (b.id == 3100) { mc.displayGuiScreen(null); return; }
        else if (b.id == 3101) QuestNet.NET.sendToServer(new QuestNet.Request(5, ""));
        else {
            String c = cmds.get(b.id);
            if ("#role".equals(c)) role = (role + 1) % ROLES.length;
            else if ("#full".equals(c)) fullTime = !fullTime;
            else if ("#give".equals(c)) send("you're our " + ROLES[role] + (fullTime ? " full-time" : ""));
            else if (c != null) send(c);
        }
        initGui();
    }

    @Override
    protected void keyTyped(char c, int key) throws IOException {
        if (item != null && item.isFocused()) { if (key == Keyboard.KEY_RETURN) { send("bring me " + item.getText()); return; } item.textboxKeyTyped(c, key); return; }
        if (key == QuestClient.botKey.getKeyCode()) { mc.displayGuiScreen(null); return; }
        super.keyTyped(c, key);
    }

    @Override
    protected void mouseClicked(int mx, int my, int btn) throws IOException {
        super.mouseClicked(mx, my, btn);
        if (item != null && tab == 0) item.mouseClicked(mx, my, btn);
    }

    @Override public void onGuiClosed() { Keyboard.enableRepeatEvents(false); }
    @Override public boolean doesGuiPauseGame() { return false; }

    @Override
    public void drawScreen(int mx, int my, float pt) {
        drawDefaultBackground();
        drawCenteredString(fontRenderer, "Bots", width / 2, 10, 0xFFFFFF);
        List<JsonObject> bots = bots();
        if (data == null) drawCenteredString(fontRenderer, "Asking the server...", width / 2, height / 2, 0xA0A0A0);
        else if (bots.isEmpty()) drawCenteredString(fontRenderer, "No bots on this server.", width / 2, height / 2, 0xA0A0A0);
        super.drawScreen(mx, my, pt);
        if (item != null && tab == 0) item.drawTextBox();
        int x = width / 2 - 92, y = infoY;
        for (JsonObject b : bots) {
            if (!picked.contains(b.get("name").getAsString()) || picked.size() > 1) continue;
            String[] lines = {
                b.get("name").getAsString() + (b.get("online").getAsBoolean() ? "" : " (away)") + (b.has("health") ? "   health " + b.get("health").getAsInt() + "/20" : "")
                        + (b.has("dist") && b.get("dist").getAsInt() >= 0 ? "   " + b.get("dist").getAsInt() + " blocks away" : ""),
                "Doing: " + b.get("doing").getAsString(),
                "Job: " + b.get("role").getAsString() + "   " + b.get("quests").getAsString(),
                "Feels: " + b.get("feels").getAsString() + (b.get("team").getAsBoolean() ? ", on your team" : "") + (b.get("following").getAsBoolean() ? ", with you" : "")
                        + (b.get("died").getAsBoolean() ? ", going back for its things" : ""),
                "Has: " + b.get("inventory").getAsString(),
                "Last said: " + b.get("said").getAsString()};
            for (String l : lines) { for (String w : fontRenderer.listFormattedStringToWidth(l, width / 2 + 180)) { fontRenderer.drawStringWithShadow(w, x, y, 0xE0E0E0); y += 10; } }
        }
        if (picked.size() > 1) fontRenderer.drawStringWithShadow(picked.size() + " bots picked: " + String.join(", ", picked), x, y, 0xE0E0E0);
        if (!note.isEmpty()) drawCenteredString(fontRenderer, note, width / 2, height - 40, 0x80FF80);
        fontRenderer.drawStringWithShadow("Shift-click for several bots", width / 2 - 200, height - 20, 0x808080);
    }
}
