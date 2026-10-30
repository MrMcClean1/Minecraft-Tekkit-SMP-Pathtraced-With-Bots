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
    private static final int ROWS = 8;
    private final List<Track> rows = new ArrayList<>();

    public GuiMusic(GuiScreen parent) { this.parent = parent; }

    @Override
    public void initGui() {
        Minecraft mc = Minecraft.getMinecraft();
        if (view == null) view = Place.now(mc);
        buttonList.clear();
        int cx = width / 2, y = 30;
        buttonList.add(new GuiButton(1, cx - 155, y, 74, 20, "< Prev"));
        buttonList.add(new GuiButton(2, cx - 77, y, 74, 20, Player.INSTANCE.paused || Player.INSTANCE.current() == null ? "Play" : "Pause"));
        buttonList.add(new GuiButton(3, cx + 3, y, 74, 20, "Skip >"));
        buttonList.add(new GuiButton(4, cx + 81, y, 74, 20, "Music: " + (Settings.s.enabled ? "ON" : "OFF")));
        y += 24;
        GuiSlider vol = new GuiSlider(this, 5, cx - 155, y, "Volume", 0f, 1f, Settings.s.volume, (id, name, v) -> name + ": " + Math.round(v * 100) + "%");
        vol.width = 150;
        buttonList.add(vol);
        buttonList.add(new GuiButton(6, cx + 5, y, 74, 20, "Shuffle: " + (Settings.s.shuffle ? "ON" : "OFF")));
        buttonList.add(new GuiButton(7, cx + 81, y, 74, 20, "Gap: " + gapLabel()));
        y += 26;
        buttonList.add(new GuiButton(8, cx - 155, y, 310, 20, "Playlist for: " + view.label + (view == Place.now(mc) ? " (here)" : "")));
        y += 24;
        rows.clear();
        rows.addAll(Track.all());
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - ROWS)));
        for (int i = 0; i < ROWS && scroll + i < rows.size(); i++) {
            Track t = rows.get(scroll + i);
            boolean on = Settings.s.plays(view, t);
            buttonList.add(new GuiButton(100 + i, cx - 155, y + i * 21, 250, 20, (on ? "[on]  " : "[off] ") + t.title()));
            buttonList.add(new GuiButton(200 + i, cx + 99, y + i * 21, 56, 20, "Play"));
        }
        int by = y + ROWS * 21 + 2;
        buttonList.add(new GuiButton(9, cx - 155, by, 74, 20, "Up"));
        buttonList.add(new GuiButton(10, cx - 77, by, 74, 20, "Down"));
        buttonList.add(new GuiButton(11, cx + 81, by, 74, 20, "Done"));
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
            case 9: scroll = Math.max(0, scroll - ROWS); break;
            case 10: scroll = Math.min(Math.max(0, rows.size() - ROWS), scroll + ROWS); break;
            case 11: mc.displayGuiScreen(parent); return;
            default:
                if (b.id >= 100 && b.id < 100 + ROWS) { Track t = rows.get(scroll + b.id - 100); Settings.s.set(view, t, !Settings.s.plays(view, t)); }
                else if (b.id >= 200 && b.id < 200 + ROWS) p.play(mc, rows.get(scroll + b.id - 200));
        }
        initGui();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int w = org.lwjgl.input.Mouse.getEventDWheel();
        if (w != 0) { scroll = Math.max(0, Math.min(Math.max(0, rows.size() - ROWS), scroll + (w > 0 ? -1 : 1))); initGui(); }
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
