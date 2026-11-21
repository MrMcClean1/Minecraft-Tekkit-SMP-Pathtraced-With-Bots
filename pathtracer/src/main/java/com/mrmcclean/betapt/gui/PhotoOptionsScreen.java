package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.render.PhotoMode;
import com.mrmcclean.betapt.render.TimeLapse;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Path Tracer > Effects > Photo, time-lapse... : photo mode's switch and the settings its stills use, then the
 * time-lapse recorder's (its pictures use the same samples, lens and so on). Saved with the main page's Done (and when
 * photo mode closes).
 */
public class PhotoOptionsScreen extends GuiScreen {
    private final GuiScreen parent;
    static final int[] FRAME_STEPS = {24, 48, 72, 96, 120, 180, 240, 360, 480, 600};

    public PhotoOptionsScreen(GuiScreen parent) { this.parent = parent; }

    @Override
    public void initGui() {
        TimeLapse.ensureLoaded();
        int left = this.width / 2 - 155, right = this.width / 2 + 5, top = this.height / 6;
        this.buttonList.clear();
        this.buttonList.add(new GuiButton(1, left, top, 150, 20, photoText()));
        this.buttonList.add(PhotoScreen.samplesSlider(2, right, top));
        this.buttonList.add(PhotoScreen.apertureSlider(3, left, top + 24));
        this.buttonList.add(PhotoScreen.sunSlider(4, right, top + 24));
        this.buttonList.add(new GuiButton(5, left, top + 72, 150, 20, timeLapseText()));
        int last = FRAME_STEPS.length - 1, step = 0;
        for (int i = 0; i < FRAME_STEPS.length; i++) if (Math.abs(FRAME_STEPS[i] - TimeLapse.frames) < Math.abs(FRAME_STEPS[step] - TimeLapse.frames)) step = i;
        this.buttonList.add(new PtSlider(6, right, top + 72, step / (float) last, last,
                v -> "Pictures: " + FRAME_STEPS[Math.round(v * last)] + " (" + FRAME_STEPS[Math.round(v * last)] / Math.max(1, TimeLapse.fps) + " s)",
                v -> TimeLapse.frames = FRAME_STEPS[Math.round(v * last)]));
        this.buttonList.add(new GuiButton(7, left, top + 96, 150, 20, keysText()));
        this.buttonList.add(new GuiButton(8, right, top + 96, 150, 20, videoText()));
        GuiButton record = new GuiButton(9, this.width / 2 - 100, top + 120, 200, 20, "Record time-lapse");
        record.enabled = TimeLapse.enabled && TimeLapse.keys.size() >= 2 && this.mc.world != null;
        this.buttonList.add(record);
        this.buttonList.add(new GuiButton(200, this.width / 2 - 100, top + 168, 200, 20, "Done"));
    }

    private static String photoText() { return "Photo mode: " + (PhotoMode.enabled ? "ON" : "OFF"); }
    private static String timeLapseText() { return "Time-lapse: " + (TimeLapse.enabled ? "ON" : "OFF"); }
    private static String keysText() { return "Keyframes: " + TimeLapse.keys.size() + (TimeLapse.keys.isEmpty() ? "" : " (clear)"); }
    private static String videoText() { return "Video (ffmpeg): " + (TimeLapse.video ? "ON" : "OFF"); }

    @Override
    protected void actionPerformed(GuiButton b) {
        switch (b.id) {
            case 1 -> { PhotoMode.enabled = !PhotoMode.enabled; b.displayString = photoText(); }
            case 5 -> { TimeLapse.enabled = !TimeLapse.enabled; initGui(); }
            case 7 -> { TimeLapse.clearKeys(); initGui(); }
            case 8 -> { TimeLapse.video = !TimeLapse.video; b.displayString = videoText(); }
            case 9 -> { com.mrmcclean.betapt.config.PtSettings.save(); this.mc.displayGuiScreen(null); TimeLapse.start(this.mc); }
            case 200 -> this.mc.displayGuiScreen(parent);
            default -> { }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        this.drawDefaultBackground();
        int top = this.height / 6;
        if (top - 20 >= 2) this.drawCenteredString(this.fontRenderer, "Photo and Time-lapse", this.width / 2, top - 20, 0xFFFFFF);
        String key = org.lwjgl.input.Keyboard.getKeyName(com.mrmcclean.betapt.config.BetaPTKeys.PHOTO.getKeyCode());
        this.drawCenteredString(this.fontRenderer, "Photo key: " + key + ". Stills go to screenshots/, focused where the crosshair points.",
                this.width / 2, top + 50, 0xA0A0A0);
        String kf = org.lwjgl.input.Keyboard.getKeyName(com.mrmcclean.betapt.config.BetaPTKeys.KEYFRAME.getKeyCode());
        String tl = TimeLapse.status.isEmpty() ? "Keyframe key: " + kf + " (where you stand, where you look, the time of day)." : TimeLapse.status;
        this.drawCenteredString(this.fontRenderer, tl, this.width / 2, top + 146, 0xA0A0A0);
        super.drawScreen(mouseX, mouseY, delta);
    }
}
