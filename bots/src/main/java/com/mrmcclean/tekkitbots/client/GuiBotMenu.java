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
    int page; // which page of the tab's buttons, when they don't all fit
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

    /**
     * For the bot test: the menu at the smallest and some larger GUI sizes (320 x 240 is the smallest any window and
     * GUI scale gives), every tab and page, ten bots and an op's buttons: what goes off the screen or overlaps.
     */
    public static List<String> layoutProblems() {
        List<String> out = new ArrayList<>();
        JsonObject was = data;
        try {
            JsonObject d = new JsonObject(); d.addProperty("op", true);
            JsonArray bs = new JsonArray();
            for (int i = 0; i < 10; i++) { JsonObject b = new JsonObject(); b.addProperty("name", "Botname" + i); bs.add(b); }
            d.add("bots", bs);
            data = d;
            int[][] sizes = {{320, 240}, {427, 240}, {480, 254}, {640, 360}, {854, 480}, {960, 509}};
            for (int[] sz : sizes) for (int t = 0; t < 3; t++) {
                GuiBotMenu m = new GuiBotMenu();
                m.picked.add("Botname0");
                m.tab = t;
                for (int pg = 0; pg < 10; pg++) {
                    m.page = pg;
                    m.setWorldAndResolution(Minecraft.getMinecraft(), sz[0], sz[1]);
                    if (m.page != pg) break; // past the last page
                    List<GuiButton> l = m.buttonList;
                    for (int i = 0; i < l.size(); i++) {
                        GuiButton a = l.get(i);
                        String where = sz[0] + "x" + sz[1] + " tab " + t + " page " + (pg + 1) + ": \"" + a.displayString + "\"";
                        if (a.x < 0 || a.y < 0 || a.x + a.width > sz[0] || a.y + a.height > sz[1]) out.add(where + " goes off the screen");
                        for (int j = i + 1; j < l.size(); j++) {
                            GuiButton b = l.get(j);
                            if (a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height) out.add(where + " overlaps \"" + b.displayString + "\"");
                        }
                    }
                    boolean more = false;
                    for (GuiButton b : l) if (b.id == 3201 && b.enabled) more = true;
                    if (!more) break;
                }
            }
        } catch (Throwable t) { out.add("menu check: " + t); }
        finally { data = was; }
        return out;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        List<JsonObject> bots = bots();
        if (picked.isEmpty() && lookedAt != null) for (JsonObject b : bots) if (b.get("name").getAsString().equals(lookedAt)) picked.add(lookedAt);
        if (picked.isEmpty() && bots.size() == 1) picked.add(bots.get(0).get("name").getAsString());
        // the full layout is about 404 across; a narrower screen (320 at the largest GUI scale) gets slimmer columns,
        // and a short one (240) pages through the buttons, so nothing goes off the screen or under Done
        boolean narrow = width < 412;
        int listW = narrow ? 64 : 100, left = narrow ? 4 : width / 2 - 200, top = 28;
        int x = left + listW + 6, colW = narrow ? Math.min(94, (width - 4 - x) / 3 - 4) : 94, step = colW + 4;
        int bottom = height - 30; // the Done row starts below this
        for (int i = 0; i < Math.min(bots.size(), Math.min(10, (bottom - top) / 22)); i++) {
            String n = bots.get(i).get("name").getAsString();
            buttonList.add(new GuiButton(1000 + i, left, top + i * 22, listW, 20, (picked.contains(n) ? "> " : "") + n));
        }
        int y = top;
        String[] tabs = narrow ? new String[]{"Orders", "Jobs", "Team"} : new String[]{"Orders", "Jobs & quests", "Team & admin"};
        for (int i = 0; i < 3; i++) buttonList.add(new GuiButton(900 + i, x + i * step, y, colW, 20, (tab == i ? "[" + tabs[i] + "]" : tabs[i])));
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
            b.add(new String[]{"Invulnerable on", "/bot invulnerable on"}); b.add(new String[]{"Invulnerable off", "/bot invulnerable off"});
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
                b.add(new String[]{"Bot timber on", "/bot timber on"}); b.add(new String[]{"Bot timber off", "/bot timber off"});
                b.add(new String[]{"PvP: off", "/bot pvp off"}); b.add(new String[]{"PvP: bots", "/bot pvp bots"}); b.add(new String[]{"PvP: all (FFA)", "/bot pvp all"});
            }
        }
        // rows that fit above Done (and, on Orders, the "bring me" box under them); more than that: pages
        int below = tab == 0 ? 48 : 4, rows = Math.max(1, (bottom - below - y + 2) / 22), per = rows * 3;
        boolean paged = b.size() > per;
        if (paged) { rows = Math.max(1, rows - 1); per = rows * 3; } // a row for Prev / Next
        int pages = (b.size() + per - 1) / per;
        page = Math.max(0, Math.min(page, pages - 1));
        cmds.clear();
        for (int i = page * per; i < Math.min(b.size(), (page + 1) * per); i++) {
            int k = i - page * per;
            GuiButton g = new GuiButton(2000 + i, x + (k % 3) * step, y + (k / 3) * 22, colW, 20, b.get(i)[0]);
            g.enabled = !picked.isEmpty() || b.get(i)[1].startsWith("/bot model") || b.get(i)[1].startsWith("/bot timber") || b.get(i)[1].startsWith("/bot pvp");
            buttonList.add(g);
            cmds.put(2000 + i, b.get(i)[1]);
        }
        y += ((Math.min(b.size() - page * per, per) + 2) / 3) * 22;
        if (paged) {
            y = Math.max(y, 54 + rows * 22);
            GuiButton prev = new GuiButton(3200, x, y, colW, 20, "< Prev"), next = new GuiButton(3201, x + 2 * step, y, colW, 20, "Next >");
            prev.enabled = page > 0; next.enabled = page < pages - 1;
            buttonList.add(prev); buttonList.add(next);
            pageLabel = "Page " + (page + 1) + " of " + pages; pageLabelX = x + step + colW / 2; pageLabelY = y + 6;
            y += 22;
        } else pageLabel = "";
        y += 4;
        if (tab == 0) {
            if (item == null) { item = new GuiTextField(1, fontRenderer, x, y, 2 * step - 4, 20); item.setMaxStringLength(60); item.setText("16 iron"); }
            item.x = x; item.y = y; item.width = 2 * step - 4;
            buttonList.add(new GuiButton(3000, x + 2 * step, y, colW, 20, narrow ? "Bring me" : "Bring me this"));
            buttonList.add(new GuiButton(3001, x + 2 * step, y + 22, colW, 20, "Get this"));
            infoY = y + 48;
        } else infoY = y + 4;
        infoX = x;
        int doneX = narrow ? width - 4 - 100 : width / 2 + 100;
        buttonList.add(new GuiButton(3100, doneX, height - 26, 100, 20, "Done"));
        buttonList.add(new GuiButton(3101, doneX - 102, height - 26, 98, 20, "Refresh"));
    }

    final Map<Integer, String> cmds = new HashMap<>();
    int infoY, infoX, pageLabelX, pageLabelY;
    String pageLabel = "";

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
        } else if (b.id >= 900 && b.id < 910) { if (tab != b.id - 900) page = 0; tab = b.id - 900; }
        else if (b.id == 3200) page--;
        else if (b.id == 3201) page++;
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
        if (!pageLabel.isEmpty()) drawCenteredString(fontRenderer, pageLabel, pageLabelX, pageLabelY, 0xA0A0A0);
        int x = infoX, y = infoY, last = height - 44;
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
            for (String l : lines) { for (String w : fontRenderer.listFormattedStringToWidth(l, Math.max(60, width - x - 4))) { if (y + 10 > last) break; fontRenderer.drawStringWithShadow(w, x, y, 0xE0E0E0); y += 10; } }
        }
        if (picked.size() > 1) fontRenderer.drawStringWithShadow(picked.size() + " bots picked: " + String.join(", ", picked), x, y, 0xE0E0E0);
        if (!note.isEmpty()) drawCenteredString(fontRenderer, note, width / 2, height - 40, 0x80FF80);
        if (width >= 412) fontRenderer.drawStringWithShadow("Shift-click for several bots", width / 2 - 200, height - 20, 0x808080);
    }
}
