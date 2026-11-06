package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.config.PtSettings;
import com.mrmcclean.betapt.render.PathTracer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiButton;

/**
 * Options > Video Settings > Path Tracer... : the mod's own settings page, styled like
 * Beta's. Changes apply immediately (watch the world behind the menu) and are saved to
 * .minecraft/config/betapt-settings.properties when you press Done.
 */
public class PathTracerOptionsScreen extends GuiScreen {
    private final GuiScreen parent;

    public PathTracerOptionsScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        PathTracer pt = PathTracer.INSTANCE;
        int left = this.width / 2 - 155, right = this.width / 2 + 5, top = this.height / 6;
        this.buttonList.clear();
        // whose settings these are: shared by every dimension, or this dimension's own (saved per dimension)
        GuiButton dimButton = new GuiButton(19, this.width / 2 - 110, top - 24, 220, 20, dimText());
        dimButton.enabled = PtSettings.inDimension() && this.mc.world != null;
        this.buttonList.add(dimButton);
        this.buttonList.add(new GuiButton(1, left, top, 150, 20, enabledText()));
        this.buttonList.add(new GuiButton(2, right, top, 150, 20, denoiseText()));
        this.buttonList.add(new PtSlider(3, left, top + 24, pt.realism, 20,
                v -> "Look: " + lookName(v), v -> pt.realism = v));
        this.buttonList.add(new PtSlider(4, right, top + 24, (pt.brightness - 0.5f) / 1.5f, 30,
                v -> "Brightness: " + Math.round((0.5f + v * 1.5f) * 100) + "%", v -> pt.brightness = 0.5f + v * 1.5f));
        // render scale 50..100% in 5% steps: the path tracer draws at this fraction of the window, then upscales
        this.buttonList.add(new PtSlider(6, left, top + 48, (pt.renderScale - 0.5f) / 0.5f, 10,
                v -> "Render scale: " + Math.round((0.5f + v * 0.5f) * 100) + "%", v -> pt.renderScale = 0.5f + v * 0.5f));
        this.buttonList.add(new PtSlider(7, right, top + 48, pt.sharpen, 20,
                v -> "Sharpening: " + (v < 0.001f ? "OFF" : Math.round(v * 100) + "%"), v -> pt.sharpen = v));
        this.buttonList.add(new GuiButton(8, left, top + 72, 150, 20, mobText()));
        this.buttonList.add(new GuiButton(9, right, top + 72, 150, 20, upscalerText()));
        // cloud shadow darkness 0..100% in 5% steps; all the way left is off
        this.buttonList.add(new PtSlider(10, left, top + 96, pt.cloudShadows, 20,
                v -> "Cloud shadows: " + (v < 0.001f ? "OFF" : Math.round(v * 100) + "%"), v -> pt.cloudShadows = v));
        // trace distance: Auto (Beta's render distance), then 32 .. 240 blocks in 16s, then 248 (the most the GPU copy holds)
        this.buttonList.add(new PtSlider(11, right, top + 96, distanceToSlider(pt.traceDistance), 15,
                v -> "Trace distance: " + distanceName(sliderToDistance(v)), v -> pt.traceDistance = sliderToDistance(v)));
        // presets: Beta -> Faithful -> Realistic; shows "Custom" once something is changed by hand
        presetButton = new GuiButton(12, left, top + 120, 150, 20, presetText());
        // quality: Very Low .. Very High (what costs frame rate), Auto (tries them and keeps the best that holds 60 fps)
        qualityButton = new GuiButton(21, right, top + 120, 150, 20, qualityText());
        this.buttonList.add(qualityButton);
        this.buttonList.add(presetButton);
        // Reset and Done share the last row: at 2560x1440 with GUI Scale on Auto the screen is only
        // 240 units tall, and a separate Done row below the help text would fall off the bottom
        // four to this row: Reset, Bounces, Leaves, Done
        this.buttonList.add(new GuiButton(5, left, top + 144, 74, 20, "Reset"));
        this.buttonList.add(new GuiButton(17, left + 78, top + 144, 76, 20, bounceText()));
        this.buttonList.add(new GuiButton(18, left + 158, top + 144, 76, 20, leavesText()));
        this.buttonList.add(new GuiButton(200, left + 238, top + 144, 72, 20, "Done"));
        // below Done: newer options (the help text that used to sit here is on F3 / in the README)
        // four to a row, like the row above: torch light, hand, reflections, the Effects page
        this.buttonList.add(new GuiButton(13, left, top + 168, 74, 20, heldText()));
        GuiButton hand = new GuiButton(14, left + 78, top + 168, 76, 20, "Hand: Minecraft");
        hand.enabled = false; // the traced first-person hand isn't on 1.12 yet: Minecraft draws it, lit as usual
        this.buttonList.add(hand);
        this.buttonList.add(new GuiButton(16, left + 158, top + 168, 76, 20, reflectText()));
        this.buttonList.add(new GuiButton(20, left + 238, top + 168, 72, 20, "Effects..."));
    }

    private String dimName() { return this.mc.world == null ? "this dimension" : PtSettings.dimensionName(this.mc.world.provider); }
    private String dimText() {
        if (!PtSettings.inDimension() || this.mc.world == null) return "Settings for: every dimension";
        return PtSettings.ownSettings() ? "Settings for: " + dimName() + " only" : "Settings for: every dimension";
    }
    private String leavesText() { return "Leaves: " + (PathTracer.INSTANCE.fastLeaves ? "Fast" : "Fancy"); }
    private String bounceText() { return "Bounces: " + PathTracer.INSTANCE.bounces; }
    private GuiButton qualityButton;
    private String qualityText() {
        if (com.mrmcclean.betapt.render.Quality.autoRunning()) return "Quality: Auto (testing...)";
        com.mrmcclean.betapt.render.Quality q = com.mrmcclean.betapt.render.Quality.of(PathTracer.INSTANCE);
        return "Quality: " + (q == null ? "Custom" : q.label);
    }
    private String handText() { return "Hand: " + (PathTracer.INSTANCE.handMode == PathTracer.HAND_TRACED ? "Traced" : "Minecraft"); }
    private String reflectText() {
        int r = PathTracer.INSTANCE.reflections;
        return "Reflect: " + (r == PathTracer.REFLECT_ALL ? "All" : r == PathTracer.REFLECT_WATER ? "Water" : "OFF");
    }

    private String heldText() {
        int h = PathTracer.INSTANCE.heldLights;
        return "Torch: " + (h == PathTracer.HELD_EVERYONE ? "All" : h == PathTracer.HELD_MINE ? "Yours" : "OFF");
    }

    private GuiButton presetButton;

    private String presetText() {
        PathTracer.Preset p = PathTracer.INSTANCE.preset();
        return "Style: " + (p == null ? "Custom" : p.label);
    }

    static int sliderToDistance(float v) {
        int i = Math.round(v * 15);
        return i == 0 ? 0 : i == 15 ? 248 : 32 + (i - 1) * 16;
    }
    static float distanceToSlider(int d) {
        if (d <= 0) return 0f;
        if (d >= 248) return 1f;
        return (1 + Math.round((d - 32) / 16f)) / 15f;
    }
    static String distanceName(int d) { return d == 0 ? "Auto" : d + " blocks"; }

    static String lookName(float v) {
        int p = Math.round(v * 100);
        if (p == 0) return "Beta";
        if (p == 100) return "Realistic";
        return p + "% realistic";
    }

    // Path tracer: RT hardware (Vulkan) -> OpenGL -> OFF (Beta's own renderer)
    private String enabledText() {
        PathTracer pt = PathTracer.INSTANCE;
        if (!pt.enabled) return "Path tracer: OFF";
        if (!pt.hardwareRt) return "Path tracer: OpenGL";
        return com.mrmcclean.betapt.render.VkBridge.failed() ? "Path tracer: RT (n/a, OpenGL)" : "Path tracer: RT hardware";
    }
    private String mobText() { return "Path-traced mobs: " + (PathTracer.INSTANCE.entityShadows ? "ON" : "OFF"); }
    private String upscalerText() {
        int u = PathTracer.INSTANCE.upscaler;
        return "Upscaler: " + (u == PathTracer.UPSCALER_DLSS ? "NVIDIA DLSS" : u == PathTracer.UPSCALER_FSR ? "AMD FSR 3.1" : u == PathTracer.UPSCALER_BASIC ? "Basic" : "OFF (native)");
    }
    private String denoiseText() {
        PathTracer pt = PathTracer.INSTANCE;
        return "Denoiser: " + (!pt.denoise ? "OFF" : pt.denoiserMode == PathTracer.DENOISER_ADVANCED ? "Advanced" : "Standard");
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        PathTracer pt = PathTracer.INSTANCE;
        switch (b.id) {
            case 1 -> {
                if (pt.enabled && pt.hardwareRt) pt.hardwareRt = false;
                else if (pt.enabled) pt.enabled = false;
                else { pt.enabled = true; pt.hardwareRt = true; }
                b.displayString = enabledText();
            }
            case 2 -> { // Advanced -> Standard -> OFF
                if (!pt.denoise) { pt.denoise = true; pt.denoiserMode = PathTracer.DENOISER_ADVANCED; }
                else if (pt.denoiserMode == PathTracer.DENOISER_ADVANCED) pt.denoiserMode = PathTracer.DENOISER_STANDARD;
                else pt.denoise = false;
                b.displayString = denoiseText();
            }
            case 8 -> { pt.entityShadows = !pt.entityShadows; b.displayString = mobText(); }
            case 20 -> this.mc.displayGuiScreen(new EffectsScreen(this));
            case 17 -> { pt.bounces = pt.bounces % 3 + 1; // 1 -> 2 -> 3 (3: for a fast ray tracing card)
                b.displayString = bounceText(); }
            case 19 -> { // this dimension's own settings on (a copy of what's showing) or off (back to the shared ones)
                PtSettings.setOwnSettings(!PtSettings.ownSettings(), dimName());
                this.initGui();
            }
            case 18 -> { pt.fastLeaves = !pt.fastLeaves; b.displayString = leavesText(); }
            case 16 -> { pt.reflections = (pt.reflections + 2) % 3; b.displayString = reflectText(); } // All -> Water -> OFF
            case 21 -> { // Very Low -> Low -> Medium -> High -> Very High -> Auto -> Very Low; Custom goes to Medium
                com.mrmcclean.betapt.render.Quality q = com.mrmcclean.betapt.render.Quality.of(pt);
                com.mrmcclean.betapt.render.Quality[] all = com.mrmcclean.betapt.render.Quality.values();
                if (com.mrmcclean.betapt.render.Quality.autoRunning()) { com.mrmcclean.betapt.render.Quality.cancelAuto(); all[0].apply(pt); }
                else if (q == null) com.mrmcclean.betapt.render.Quality.MEDIUM.apply(pt);
                else if (q.ordinal() == all.length - 1) com.mrmcclean.betapt.render.Quality.startAuto(pt);
                else all[q.ordinal() + 1].apply(pt);
                this.initGui(); // the sliders move to the level's values
            }
            case 14 -> { pt.handMode = 1 - pt.handMode; b.displayString = handText(); }
            case 13 -> { pt.heldLights = (pt.heldLights + 2) % 3; b.displayString = heldText(); } // Everyone -> Yours -> OFF
            case 12 -> {
                PathTracer.Preset p = pt.preset();
                PathTracer.Preset[] all = PathTracer.Preset.values();
                pt.apply(p == null ? PathTracer.Preset.FAITHFUL : all[(p.ordinal() + 1) % all.length]);
                this.initGui(); // the sliders move to the preset's values
            }
            case 9 -> { int was = pt.upscaler; pt.upscaler = was == 0 ? 3 : was == 3 ? 1 : was == 1 ? 2 : 0; if (was == 3 || pt.upscaler == 3) com.mrmcclean.betapt.render.VkBridge.reopen(); b.displayString = upscalerText(); } // FSR -> DLSS -> Basic -> OFF
            case 5 -> {
                pt.realism = PathTracer.DEFAULT_REALISM;
                pt.brightness = 1f;
                pt.denoise = true;
                pt.renderScale = 1f;
                pt.sharpen = 0.5f;
                pt.entityShadows = true;
                pt.upscaler = PathTracer.UPSCALER_FSR;
                pt.cloudShadows = PathTracer.DEFAULT_CLOUD_SHADOWS;
                pt.traceDistance = 0;
                pt.fastLeaves = false;
                pt.hardwareRt = true;
                pt.heldLights = PathTracer.HELD_EVERYONE;
                pt.handMode = PathTracer.HAND_BETA;
                pt.particleLight = true;
                pt.denoiserMode = PathTracer.DENOISER_ADVANCED;
                pt.reflections = PathTracer.REFLECT_WATER;
                pt.bounces = 1;
                pt.setEffects(PathTracer.FX_WET | PathTracer.FX_GODRAYS);
                this.initGui(); // rebuild the widgets so they show the new values
            }
            case 200 -> {
                PtSettings.save();
                this.mc.displayGuiScreen(this.parent);
            }
            default -> {}
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        this.drawDefaultBackground();
        int titleY = this.height / 6 - 36; // above the dimension button
        if (titleY >= 2) this.drawCenteredString(this.fontRenderer, "Path Tracer Settings", this.width / 2, titleY, 0xFFFFFF);
        // under the buttons: which other dimensions keep their own settings
        java.util.List<String> others = PtSettings.otherDimensionsWithOwnSettings();
        if (!others.isEmpty())
            this.drawCenteredString(this.fontRenderer, "Own settings also in: " + String.join(", ", others),
                    this.width / 2, Math.min(this.height - 10, this.height / 6 + 192), 0xA0A0A0);
        if (presetButton != null) presetButton.displayString = presetText(); // turns to "Custom" as soon as a slider moves
        if (qualityButton != null) qualityButton.displayString = qualityText();
        super.drawScreen(mouseX, mouseY, delta);
    }
}
