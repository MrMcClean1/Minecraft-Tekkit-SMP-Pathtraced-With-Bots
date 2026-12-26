package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSlider;
import net.minecraft.client.gui.GuiPageButtonList;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The music screen: what's playing and where, play/pause, skip, previous, volume, shuffle, the gap between tracks,
 * and the tracks for each place, each one on or off. Places cycle with the button at the top.
 */
public class GuiMusic extends GuiScreen implements GuiPageButtonList.GuiResponder {
    private final GuiScreen parent;
    private Place view;
    private int scroll;
    private int visibleRows = 4;
    private final List<Track> rows = new ArrayList<>();

    public GuiMusic(GuiScreen parent) { this.parent = parent; }

    @Override
    public void initGui() {
        Minecraft mc = Minecraft.getMinecraft();
        if (view == null) view = Place.now(mc);
        buttonList.clear();
        int margin = Math.max(4, Math.min(16, width / 32));
        int panelW = Math.min(Math.max(200, width - 2 * margin), 316);
        int left = (width - panelW) / 2;
        int gap = Math.max(2, Math.min(4, panelW / 64));
        int w4 = (panelW - 3 * gap) / 4;
        int w2 = (panelW - gap) / 2;
        int y = 30;
        buttonList.add(new GuiButton(1, left, y, w4, 20, "< Prev"));
        buttonList.add(new GuiButton(2, left + (w4 + gap), y, w4, 20, Player.INSTANCE.paused || Player.INSTANCE.current() == null ? "Play" : "Pause"));
        buttonList.add(new GuiButton(3, left + 2 * (w4 + gap), y, w4, 20, "Skip >"));
        buttonList.add(new GuiButton(4, left + 3 * (w4 + gap), y, panelW - 3 * (w4 + gap), 20, "Music: " + (Settings.s.enabled ? "ON" : "OFF")));
        y += 23;
        GuiSlider vol = new GuiSlider(this, 5, left, y, "Volume", 0f, 1f, Settings.s.volume, (id, name, v) -> name + ": " + Math.round(v * 100) + "%");
        vol.width = w2;
        buttonList.add(vol);
        int rightStart = left + w2 + gap;
        int rightW = panelW - w2 - gap;
        int rw1 = (rightW - gap) / 2;
        buttonList.add(new GuiButton(6, rightStart, y, rw1, 20, "Shuffle: " + (Settings.s.shuffle ? "ON" : "OFF")));
        buttonList.add(new GuiButton(7, rightStart + rw1 + gap, y, rightW - rw1 - gap, 20, "Gap: " + gapLabel()));
        y += 23;
        buttonList.add(new GuiButton(8, left, y, panelW, 20, "Playlist for: " + view.label + (view == Place.now(mc) ? " (here)" : "")));
        y += 23;
        int footerReserve = 38; // Up/Down/Done row (20px) + bottom caption (14px) + padding
        visibleRows = Math.max(1, Math.min(10, (height - y - footerReserve) / 21));
        rows.clear();
        rows.addAll(Track.all());
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows)));
        int playW = Math.min(56, Math.max(40, panelW / 5));
        int trackW = panelW - playW - gap;
        for (int i = 0; i < visibleRows && scroll + i < rows.size(); i++) {
            Track t = rows.get(scroll + i);
            boolean on = Settings.s.plays(view, t);
            buttonList.add(new GuiButton(100 + i, left, y + i * 21, trackW, 20, (on ? "[on]  " : "[off] ") + t.title()));
            buttonList.add(new GuiButton(200 + i, left + trackW + gap, y + i * 21, playW, 20, "Play"));
        }
        int by = Math.min(height - 34, y + visibleRows * 21 + 2);
        int bw3 = (panelW - 2 * gap) / 3;
        buttonList.add(new GuiButton(9, left, by, bw3, 20, "Up"));
        buttonList.add(new GuiButton(10, left + bw3 + gap, by, bw3, 20, "Down"));
        buttonList.add(new GuiButton(11, left + 2 * (bw3 + gap), by, panelW - 2 * (bw3 + gap), 20, "Done"));
    }

    private static String gapLabel() {
        int a = Settings.s.minGapSeconds, b = Settings.s.maxGapSeconds;
        return a == 0 && b == 0 ? "none" : a + "-" + b + "s";
    }

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        Minecraft mc = Minecraft.getMinecraft();
        Player p = Player.INSTANCE;
        switch (b.id) {
            case 1: p.previous(mc); break;
            case 2: p.togglePause(mc); break;
            case 3: p.skip(mc); break;
            case 4: Settings.s.enabled = !Settings.s.enabled; if (!Settings.s.enabled) p.stop(mc); Settings.save(); break;
            case 6: Settings.s.shuffle = !Settings.s.shuffle; Settings.save(); break;
            case 7: { // none, 5-30, 20-120 (Minecraft-like), 60-300
                int[][] g = {{0, 0}, {5, 30}, {20, 120}, {60, 300}};
                int k = 0;
                for (int i = 0; i < g.length; i++) if (g[i][0] == Settings.s.minGapSeconds && g[i][1] == Settings.s.maxGapSeconds) k = (i + 1) % g.length;
                Settings.s.minGapSeconds = g[k][0]; Settings.s.maxGapSeconds = g[k][1]; Settings.save(); break;
            }
            case 8: view = Place.values()[(view.ordinal() + 1) % Place.values().length]; scroll = 0; break;
            case 9: scroll = Math.max(0, scroll - visibleRows); break;
            case 10: scroll = Math.min(Math.max(0, rows.size() - visibleRows), scroll + visibleRows); break;
            case 11: mc.displayGuiScreen(parent); return;
            default:
                if (b.id >= 100 && b.id < 100 + visibleRows) { Track t = rows.get(scroll + b.id - 100); Settings.s.set(view, t, !Settings.s.plays(view, t)); }
                else if (b.id >= 200 && b.id < 200 + visibleRows) p.play(mc, rows.get(scroll + b.id - 200));
        }
        initGui();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int w = org.lwjgl.input.Mouse.getEventDWheel();
        if (w != 0) { scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows), scroll + (w > 0 ? -1 : 1))); initGui(); }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        Track t = Player.INSTANCE.current();
        drawCenteredString(fontRenderer, "Music", width / 2, 8, 0xFFFFFF);
        String now = Player.INSTANCE.paused ? "Paused" : t != null ? "Now playing: " + t.title() : "Waiting for the next track";
        drawCenteredString(fontRenderer, now + "   (" + (Player.INSTANCE.place() != null ? Player.INSTANCE.place().label : "") + ")", width / 2, 19, 0xA0A0A0);
        super.drawScreen(mouseX, mouseY, partialTicks);
        drawCenteredString(fontRenderer, Track.all().size() + " tracks. The volume is on top of Minecraft's Music slider (" + Math.round(Player.musicSlider(mc) * 100) + "%).", width / 2, height - 12, 0x808080);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    // slider
    @Override public void setEntryValue(int id, float value) { if (id == 5) { Settings.s.volume = value; Settings.save(); } }
    @Override public void setEntryValue(int id, boolean value) {}
    @Override public void setEntryValue(int id, String value) {}
}
