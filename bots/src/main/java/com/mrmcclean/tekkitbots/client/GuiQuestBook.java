package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.quest.QuestNet;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The quest book: chapters on the left, the chapter's quests in the middle, the chosen quest on the right with its
 * tasks and progress. Track puts it on screen while you play; Ask a bot sends the nearest teammate bot to fetch
 * what it needs (or to come along).
 */
public final class GuiQuestBook extends GuiScreen {
    private JsonObject book;
    private int chapter, scroll;
    private String selected;
    private int left, top, w, h, colA, colB;
    private GuiButton track, help;

    public static void show(String json) {
        Minecraft mc = Minecraft.getMinecraft();
        JsonObject b;
        try { b = new JsonParser().parse(json).getAsJsonObject(); } catch (Throwable e) { return; }
        if (mc.currentScreen instanceof GuiQuestBook) { ((GuiQuestBook) mc.currentScreen).update(b); return; }
        if (mc.currentScreen != null) return;
        GuiQuestBook g = new GuiQuestBook();
        g.update(b);
        g.jumpTo(b.has("tracked") ? b.get("tracked").getAsString() : b.has("next") ? b.get("next").getAsString() : null);
        mc.displayGuiScreen(g);
    }

    void update(JsonObject b) {
        book = b;
        if (chapter >= chapters().size()) chapter = 0;
        if (track != null) refreshButtons();
    }

    private void jumpTo(String id) {
        if (id == null) return;
        JsonArray cs = chapters();
        for (int i = 0; i < cs.size(); i++)
            for (JsonElement q : cs.get(i).getAsJsonObject().getAsJsonArray("quests"))
                if (q.getAsJsonObject().get("id").getAsString().equals(id)) { chapter = i; selected = id; return; }
    }

    private JsonArray chapters() { return book.getAsJsonArray("chapters"); }
    private JsonArray quests() { JsonArray cs = chapters(); return cs.size() == 0 ? new JsonArray() : cs.get(chapter).getAsJsonObject().getAsJsonArray("quests"); }
    private JsonObject quest() {
        if (selected == null) return null;
        for (JsonElement e : quests()) if (e.getAsJsonObject().get("id").getAsString().equals(selected)) return e.getAsJsonObject();
        return null;
    }

    @Override public void initGui() {
        w = Math.min(width - 16, 470);
        h = Math.min(height - 16, 270);
        left = (width - w) / 2;
        top = (height - h) / 2;
        colA = left + 6 + Math.min(120, w / 4);
        colB = colA + 6 + Math.min(150, w / 3);
        buttonList.clear();
        int bw = Math.min(90, (left + w - colB - 16) / 3);
        track = new GuiButton(1, colB + 4, top + h - 24, bw, 20, "Track");
        help = new GuiButton(2, colB + 8 + bw, top + h - 24, bw, 20, "Ask a bot");
        buttonList.add(track);
        buttonList.add(help);
        buttonList.add(new GuiButton(3, colB + 12 + bw * 2, top + h - 24, bw, 20, "Close"));
        refreshButtons();
    }

    private void refreshButtons() {
        JsonObject q = quest();
        boolean isTracked = q != null && book.has("tracked") && book.get("tracked").getAsString().equals(selected);
        track.enabled = q != null && !"done".equals(q.get("state").getAsString());
        track.displayString = isTracked ? "Untrack" : "Track";
        help.enabled = q != null && "open".equals(q.get("state").getAsString()) && book.get("bots").getAsBoolean();
    }

    @Override protected void actionPerformed(GuiButton b) throws IOException {
        if (b.id == 3) { mc.displayGuiScreen(null); return; }
        if (selected == null) return;
        boolean isTracked = book.has("tracked") && book.get("tracked").getAsString().equals(selected);
        if (b.id == 1) QuestNet.NET.sendToServer(new QuestNet.Request(isTracked ? 2 : 1, selected));
        if (b.id == 2) { QuestNet.NET.sendToServer(new QuestNet.Request(3, selected)); mc.displayGuiScreen(null); }
    }

    @Override protected void mouseClicked(int mx, int my, int button) throws IOException {
        super.mouseClicked(mx, my, button);
        if (book == null) return;
        // chapters
        if (mx >= left + 4 && mx < colA && my >= top + 24) {
            int i = (my - top - 24) / 12;
            if (i >= 0 && i < chapters().size()) { chapter = i; scroll = 0; selected = null; refreshButtons(); }
        }
        // quests
        if (mx >= colA + 2 && mx < colB && my >= top + 24) {
            int i = (my - top - 24) / 12 + scroll;
            JsonArray qs = quests();
            if (i >= 0 && i < qs.size()) { selected = qs.get(i).getAsJsonObject().get("id").getAsString(); refreshButtons(); }
        }
    }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int d = Mouse.getEventDWheel();
        if (d != 0) {
            int rows = (h - 30) / 12;
            scroll = Math.max(0, Math.min(Math.max(0, quests().size() - rows), scroll + (d > 0 ? -1 : 1)));
        }
    }

    @Override public void drawScreen(int mx, int my, float pt) {
        drawDefaultBackground();
        drawRect(left, top, left + w, top + h, 0xE0101018);
        drawRect(left, top, left + w, top + 18, 0xFF2A2A40);
        if (book == null) { super.drawScreen(mx, my, pt); return; }
        fontRenderer.drawStringWithShadow(TextFormatting.GOLD + "Quest Book", left + 6, top + 5, 0xFFFFFF);
        String prog = book.get("done").getAsInt() + " / " + book.get("total").getAsInt() + " done";
        fontRenderer.drawStringWithShadow(prog, left + w - 6 - fontRenderer.getStringWidth(prog), top + 5, 0xAAAAAA);
        drawRect(colA, top + 20, colA + 1, top + h - 4, 0xFF444455);
        drawRect(colB, top + 20, colB + 1, top + h - 4, 0xFF444455);

        // chapters
        JsonArray cs = chapters();
        for (int i = 0; i < cs.size(); i++) {
            JsonObject c = cs.get(i).getAsJsonObject();
            int y = top + 24 + i * 12;
            if (y > top + h - 12) break;
            int d = c.get("done").getAsInt(), t = c.get("total").getAsInt();
            if (i == chapter) drawRect(left + 3, y - 2, colA - 2, y + 10, 0xFF33334D);
            TextFormatting col = d == t ? TextFormatting.GREEN : d > 0 ? TextFormatting.YELLOW : TextFormatting.GRAY;
            String n = d + "/" + t;
            String title = trim(c.get("title").getAsString(), colA - left - 14 - fontRenderer.getStringWidth(n));
            fontRenderer.drawString(col + title, left + 6, y, 0xFFFFFF);
            fontRenderer.drawString(TextFormatting.DARK_GRAY + n, colA - 4 - fontRenderer.getStringWidth(n), y, 0xFFFFFF);
        }

        // quests in the chapter
        JsonArray qs = quests();
        int rows = (h - 30) / 12;
        String tracked = book.has("tracked") ? book.get("tracked").getAsString() : "";
        for (int i = scroll; i < qs.size() && i - scroll < rows; i++) {
            JsonObject q = qs.get(i).getAsJsonObject();
            int y = top + 24 + (i - scroll) * 12;
            String id = q.get("id").getAsString(), st = q.get("state").getAsString();
            if (id.equals(selected)) drawRect(colA + 2, y - 2, colB - 2, y + 10, 0xFF33334D);
            String mark = st.equals("done") ? TextFormatting.GREEN + "✔ " : st.equals("open") ? TextFormatting.YELLOW + "• " : TextFormatting.DARK_GRAY + "• ";
            String name = (id.equals(tracked) ? TextFormatting.AQUA + "» " : "") + (st.equals("locked") ? TextFormatting.DARK_GRAY : TextFormatting.WHITE) + q.get("title").getAsString();
            fontRenderer.drawString(mark + trim(name, colB - colA - 22), colA + 6, y, 0xFFFFFF);
        }
        if (qs.size() > rows) fontRenderer.drawString(TextFormatting.DARK_GRAY + "scroll for more", colA + 6, top + h - 12, 0xFFFFFF);

        // the chosen quest
        JsonObject q = quest();
        int x = colB + 6, y = top + 24, tw = left + w - x - 6;
        if (q == null) {
            for (String l : fontRenderer.listFormattedStringToWidth(TextFormatting.GRAY + "Pick a quest. Yellow ones are open now, grey ones need others first. Quests count for your whole team.", tw)) { fontRenderer.drawString(l, x, y, 0xFFFFFF); y += 10; }
        } else {
            for (String l : fontRenderer.listFormattedStringToWidth(TextFormatting.GOLD + q.get("title").getAsString(), tw)) { fontRenderer.drawStringWithShadow(l, x, y, 0xFFFFFF); y += 10; }
            String st = q.get("state").getAsString();
            fontRenderer.drawString(st.equals("done") ? TextFormatting.GREEN + "Done" : st.equals("open") ? TextFormatting.YELLOW + "Open" : TextFormatting.DARK_GRAY + "Locked", x, y, 0xFFFFFF);
            y += 13;
            String text = q.get("text").getAsString();
            if (!text.isEmpty()) {
                for (String l : fontRenderer.listFormattedStringToWidth(TextFormatting.ITALIC + text, tw)) { fontRenderer.drawString(TextFormatting.GRAY + l, x, y, 0xFFFFFF); y += 10; }
                y += 3;
            }
            JsonArray req = q.getAsJsonArray("requires");
            if (req.size() > 0 && !st.equals("done")) {
                fontRenderer.drawString(TextFormatting.WHITE + "Needs first:", x, y, 0xFFFFFF); y += 10;
                for (JsonElement r : req) {
                    String s = r.getAsString();
                    fontRenderer.drawString((s.startsWith("+") ? TextFormatting.GREEN + "✔ " : TextFormatting.RED + "✖ ") + trim(s.substring(1), tw - 12), x + 4, y, 0xFFFFFF);
                    y += 10;
                }
                y += 3;
            }
            fontRenderer.drawString(TextFormatting.WHITE + "Tasks:", x, y, 0xFFFFFF); y += 10;
            for (JsonElement te : q.getAsJsonArray("tasks")) {
                JsonObject t = te.getAsJsonObject();
                boolean d = t.get("done").getAsBoolean();
                for (String l : fontRenderer.listFormattedStringToWidth((d ? TextFormatting.GREEN + "✔ " : TextFormatting.GRAY + "○ ") + t.get("text").getAsString(), tw - 4)) { fontRenderer.drawString(l, x + 4, y, 0xFFFFFF); y += 10; }
            }
            JsonArray bots = q.getAsJsonArray("bots");
            if (bots.size() > 0) {
                List<String> n = new ArrayList<>();
                for (JsonElement e : bots) n.add(e.getAsString());
                y += 3;
                for (String l : fontRenderer.listFormattedStringToWidth(TextFormatting.AQUA + "Working on it: " + String.join(", ", n), tw)) { fontRenderer.drawString(l, x, y, 0xFFFFFF); y += 10; }
            }
            if (q.get("xp").getAsInt() > 0) { y += 3; fontRenderer.drawString(TextFormatting.DARK_GREEN + "Reward: " + q.get("xp").getAsInt() + " xp", x, y, 0xFFFFFF); }
        }
        super.drawScreen(mx, my, pt);
    }

    private String trim(String s, int width) { return fontRenderer.getStringWidth(s) <= width ? s : fontRenderer.trimStringToWidth(s, width - 6) + "…"; }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override protected void keyTyped(char c, int code) throws IOException {
        if (code == QuestClient.key.getKeyCode()) { mc.displayGuiScreen(null); return; }
        super.keyTyped(c, code);
    }
}
