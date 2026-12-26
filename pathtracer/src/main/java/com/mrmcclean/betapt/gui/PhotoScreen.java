package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.render.PhotoMode;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Photo mode on screen (the photo key, when Photo mode is on in Path Tracer > Effects > Photo, time-lapse...). The
 * game pauses, the HUD and hand go, and the picture adds up its samples; when it has them all it is saved to
 * screenshots/. The sliders change the sample count, the lens (depth of field, focused where the crosshair pointed)
 * and the time of day; any change starts the picture over. F1 hides the controls, Esc leaves.
 */
public class PhotoScreen extends GuiScreen {
    private boolean keptHideGui;
    private boolean controls = true;

    @Override
    public void initGui() {
        if (!PhotoMode.active()) {
            keptHideGui = mc.gameSettings.hideGUI;
            mc.gameSettings.hideGUI = true;
            PhotoMode.begin(mc);
        }
        this.buttonList.clear();
        UiLayout l3 = new UiLayout(this.width, this.height, 2, false, false, 462);
        UiLayout l2 = new UiLayout(this.width, this.height, 2, false, false, 316);
        int bh = Math.min(20, Math.max(14, (this.height - 40) / 8));
        int gapY = 4;
        int y2 = Math.max(bh + gapY + 4, this.height - bh - 6);
        int y1 = y2 - bh - gapY;
        this.buttonList.add(samplesSlider(1, l3.colX(0, 3), y1, l3.colW(0, 3), bh));
        this.buttonList.add(apertureSlider(2, l3.colX(1, 3), y1, l3.colW(1, 3), bh));
        this.buttonList.add(sunSlider(3, l3.colX(2, 3), y1, l3.colW(2, 3), bh));
        this.buttonList.add(new PtButton(4, l2.colX(0, 2), y2, l2.colW(0, 2), bh, "Focus on crosshair"));
        this.buttonList.add(new PtButton(5, l2.colX(1, 2), y2, l2.colW(1, 2), bh, "Done"));
        for (GuiButton b : this.buttonList) b.visible = controls;
    }

    static PtSlider samplesSlider(int id, int x, int y) { return samplesSlider(id, x, y, 150, 20); }
    static PtSlider samplesSlider(int id, int x, int y, int w, int h) {
        int last = PhotoMode.SAMPLE_STEPS.length - 1;
        return new PtSlider(id, x, y, w, h, PhotoMode.sampleStep(PhotoMode.samples) / (float) last, last,
                v -> "Samples: " + PhotoMode.SAMPLE_STEPS[Math.round(v * last)],
                v -> { PhotoMode.samples = PhotoMode.SAMPLE_STEPS[Math.round(v * last)]; if (PhotoMode.count > PhotoMode.samples) PhotoMode.restart(); });
    }

    /** Lens radius 0..0.5 blocks on a squared scale (small apertures need the finer steps). */
    static PtSlider apertureSlider(int id, int x, int y) { return apertureSlider(id, x, y, 150, 20); }
    static PtSlider apertureSlider(int id, int x, int y, int w, int h) {
        return new PtSlider(id, x, y, w, h, (float) Math.sqrt(PhotoMode.aperture / PhotoMode.MAX_APERTURE), 50,
                v -> v <= 0f ? "Depth of field: Off" : String.format(java.util.Locale.ROOT, "Aperture: %.3f", PhotoMode.MAX_APERTURE * v * v),
                v -> PhotoMode.aperture = PhotoMode.MAX_APERTURE * v * v);
    }

    /** The world's own time, or a time of day every half hour. */
    static PtSlider sunSlider(int id, int x, int y) { return sunSlider(id, x, y, 150, 20); }
    static PtSlider sunSlider(int id, int x, int y, int w, int h) {
        return new PtSlider(id, x, y, w, h, PhotoMode.sunTime < 0 ? 0f : (PhotoMode.sunTime / 500 + 1) / 48f, 48,
                v -> { int k = Math.round(v * 48); return k == 0 ? "Sun: the world's" : "Sun: " + PhotoMode.clock((k - 1) * 500L); },
                v -> {
                    int k = Math.round(v * 48);
                    PhotoMode.sunTime = k == 0 ? -1 : (k - 1) * 500;
                    if (PhotoMode.active()) PhotoMode.timeOverride = PhotoMode.sunTime;
                });
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == 4) { PhotoMode.focusFromCrosshair(mc); PhotoMode.wantFocus = true; }
        if (b.id == 5) mc.displayGuiScreen(null);
    }

    @Override
    protected void keyTyped(char c, int key) throws java.io.IOException {
        if (key == org.lwjgl.input.Keyboard.KEY_F1) {
            controls = !controls;
            for (GuiButton b : this.buttonList) b.visible = controls;
            return;
        }
        if (key == com.mrmcclean.betapt.config.BetaPTKeys.PHOTO.getKeyCode()) { mc.displayGuiScreen(null); return; }
        super.keyTyped(c, key);
    }

    @Override
    public void onGuiClosed() {
        PhotoMode.end(mc);
        mc.gameSettings.hideGUI = keptHideGui;
        com.mrmcclean.betapt.config.PtSettings.save();
    }

    @Override
    public boolean doesGuiPauseGame() { return true; }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        // no background: the picture is the world behind this screen
        if (controls) {
            String s = PhotoMode.finished() ? (PhotoMode.status.isEmpty() ? "Saving..." : PhotoMode.status)
                    : "Photo: " + Math.min(PhotoMode.count, PhotoMode.samples) + " / " + PhotoMode.samples + " samples";
            this.drawString(this.fontRenderer, s, 6, 6, 0xFFFFFF);
            this.drawString(this.fontRenderer, String.format(java.util.Locale.ROOT, "Focus %.1f blocks. F1 hides this, Esc leaves.", PhotoMode.focus), 6, 18, 0xA0A0A0);
        }
        super.drawScreen(mouseX, mouseY, delta);
    }
}
