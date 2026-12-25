package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.render.PathTracer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiButton;

/**
 * Path Tracer > Effects... : the optional effects, each its own switch. They belong to the same settings as the
 * main page (shared, or this dimension's own) and the presets set them too: Beta none, Faithful wet surfaces and
 * god rays, Realistic all six. Saved with the main page's Done.
 */
public class EffectsScreen extends GuiScreen {
    private final GuiScreen parent;

    public EffectsScreen(GuiScreen parent) { this.parent = parent; }

    @Override
    public void initGui() {
        int left = this.width / 2 - 155, right = this.width / 2 + 5, top = this.height / 6;
        this.buttonList.clear();
        this.buttonList.add(new GuiButton(1, left, top, 150, 20, text(1)));
        this.buttonList.add(new GuiButton(2, right, top, 150, 20, text(2)));
        this.buttonList.add(new GuiButton(3, left, top + 24, 150, 20, text(3)));
        this.buttonList.add(new GuiButton(4, right, top + 24, 150, 20, text(4)));
        this.buttonList.add(new GuiButton(5, left, top + 48, 150, 20, text(5)));
        this.buttonList.add(new GuiButton(6, right, top + 48, 150, 20, text(6)));
        this.buttonList.add(new GuiButton(8, left, top + 72, 150, 20, text(8)));
        this.buttonList.add(new GuiButton(9, right, top + 72, 150, 20, text(9)));
        // cinematic shader mode and the test switch share this row
        this.buttonList.add(new GuiButton(15, left, top + 96, 150, 20, text(15)));
        this.buttonList.add(new GuiButton(7, right, top + 96, 150, 20, testText()));
        // particles and rain (moved here from the main page, which has the Quality button now)
        GuiButton particles = new GuiButton(10, this.width / 2 - 155, top + 120, 150, 20, "Particles, rain: Minecraft");
        particles.enabled = false; // traced light on particles isn't on 1.12 yet
        this.buttonList.add(particles);
        this.buttonList.add(new GuiButton(11, this.width / 2 + 5, top + 120, 150, 20, dhText()));
        this.buttonList.add(new GuiButton(13, this.width / 2 - 155, top + 144, 150, 20, "Photo, time-lapse..."));
        this.buttonList.add(new GuiButton(14, this.width / 2 + 5, top + 144, 150, 20, machineText()));
        this.buttonList.add(new GuiButton(16, this.width / 2 - 155, top + 168, 150, 20, invTweaksText()));
        this.buttonList.add(new GuiButton(12, this.width / 2 + 5, top + 168, 150, 20, "NVIDIA RTX..."));
        this.buttonList.add(new GuiButton(200, this.width / 2 - 100, top + 192, 200, 20, "Done"));
    }

    private static String dhText() { return "Far terrain (DH): " + ("off".equalsIgnoreCase(com.mrmcclean.betapt.compat.DistantHorizonsBridge.mode) ? "OFF" : "ON"); }

    private static String onOff(boolean b) { return b ? "ON" : "OFF"; }
    private static String invTweaksText() { return "Inventory tweaks: " + onOff(com.mrmcclean.betapt.client.InvTweaks112.isEnabled()); }
    private static String machineText() { return "Machine light: " + onOff(com.mrmcclean.betapt.render.ModLights.enabled); }

    private static String testText() {
        com.mrmcclean.betapt.config.BetaPTConfig.TestMode m = com.mrmcclean.betapt.config.BetaPTConfig.testMode();
        return "Test at title screen: " + m.label;
    }

    private String text(int id) {
        PathTracer pt = PathTracer.INSTANCE;
        return switch (id) {
            case 1 -> "Wet surfaces: " + onOff(pt.fxWet);
            case 2 -> "Rain haze: " + onOff(pt.fxHaze);
            case 3 -> "God rays: " + onOff(pt.fxGodRays);
            case 4 -> "Snow sparkle: " + onOff(pt.fxSparkle);
            case 5 -> "Waving plants: " + onOff(pt.fxWaving);
            case 6 -> "Water waves: " + onOff(pt.fxWaves);
            case 8 -> "Nights: " + (pt.darkNights ? "Dark (Beta)" : "Bright");
            case 9 -> "Hand collision: " + onOff(pt.handCollide);
            case 10 -> "Particles, rain: " + (pt.particleLight ? "Traced light" : "Minecraft");
            case 15 -> "Cinematic shader: " + onOff(pt.fxCinematic);
            default -> "";
        };
    }

    private static final String[] HELP = {
            "",
            "Rain wets what's open to the sky; puddles reflect.",
            "Rain pulls the fog in, like a storm.",
            "Sun shafts through leaves. Up to 4 extra rays a pixel.",
            "Snow and ice glint in the sun.",
            "Leaves, grass, flowers and crops sway, more in rain.",
            "Water ripples, so reflections shimmer.",
            "Runs once from the title screen, then turns itself off.",
            "Dark dims the picture at night, as Beta's nights are.",
            "OFF: walls you stand at don't hide the traced hand (Beta).",
            "Particles and rain are drawn and lit by Minecraft on 1.12.",
            "Distant Horizons far terrain beyond the tracer's range.",
            "NVIDIA RTX: DLSS, Ray Reconstruction, Frame Generation...",
            "Photo mode and time-lapse recording.",
            "IC2 machines, BuildCraft engines and lava in tanks/pipes glow.",
            "Volumetric clouds, valley mist, HDR bloom, ACES grading, caustics.",
            "Shift-click chests/crafting, Ctrl+Shift move all, wheel transfer, sort.",
    };
    private int hovered;

    @Override
    protected void actionPerformed(GuiButton b) {
        PathTracer pt = PathTracer.INSTANCE;
        switch (b.id) {
            case 1 -> pt.fxWet = !pt.fxWet;
            case 2 -> pt.fxHaze = !pt.fxHaze;
            case 3 -> pt.fxGodRays = !pt.fxGodRays;
            case 4 -> pt.fxSparkle = !pt.fxSparkle;
            case 5 -> pt.fxWaving = !pt.fxWaving;
            case 6 -> pt.fxWaves = !pt.fxWaves;
            case 8 -> pt.darkNights = !pt.darkNights;
            case 9 -> pt.handCollide = !pt.handCollide;
            case 10 -> pt.particleLight = !pt.particleLight;
            case 15 -> pt.fxCinematic = !pt.fxCinematic;
            case 7 -> { // Off -> Quick -> Full -> Off
                com.mrmcclean.betapt.config.BetaPTConfig.TestMode[] all = com.mrmcclean.betapt.config.BetaPTConfig.TestMode.values();
                com.mrmcclean.betapt.config.BetaPTConfig.TestMode next = all[(com.mrmcclean.betapt.config.BetaPTConfig.testMode().ordinal() + 1) % all.length];
                com.mrmcclean.betapt.config.BetaPTConfig.setTestMode(next);
                if (next == com.mrmcclean.betapt.config.BetaPTConfig.TestMode.QUICK || next == com.mrmcclean.betapt.config.BetaPTConfig.TestMode.FULL)
                    com.mrmcclean.betapt.test.PackTest.armFromMenu(next == com.mrmcclean.betapt.config.BetaPTConfig.TestMode.FULL);
                else com.mrmcclean.betapt.test.PackTest.disarm();
                b.displayString = testText();
                return;
            }
            case 11 -> { com.mrmcclean.betapt.compat.DistantHorizonsBridge.mode = "off".equalsIgnoreCase(com.mrmcclean.betapt.compat.DistantHorizonsBridge.mode) ? "far" : "off"; b.displayString = dhText(); return; }
            case 12 -> { this.mc.displayGuiScreen(new RtxScreen(this)); return; }
            case 13 -> { this.mc.displayGuiScreen(new PhotoOptionsScreen(this)); return; }
            case 14 -> { com.mrmcclean.betapt.render.ModLights.enabled = !com.mrmcclean.betapt.render.ModLights.enabled; com.mrmcclean.betapt.render.ModLights.reset(); b.displayString = machineText(); return; }
            case 16 -> { com.mrmcclean.betapt.client.InvTweaks112.toggle(); b.displayString = invTweaksText(); return; }
            case 200 -> { this.mc.displayGuiScreen(this.parent); return; }
            default -> { return; }
        }
        b.displayString = text(b.id);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        this.drawDefaultBackground();
        int top = this.height / 6;
        if (top - 20 >= 2) this.drawCenteredString(this.fontRenderer, "Path Tracer Effects", this.width / 2, top - 20, 0xFFFFFF);
        hovered = 0;
        for (Object o : this.buttonList) {
            GuiButton w = (GuiButton) o;
            if (w.id >= 1 && w.id <= 16 && mouseX >= w.x && mouseY >= w.y && mouseX < w.x + 150 && mouseY < w.y + 20) hovered = w.id;
        }
        String help = hovered > 0 ? HELP[hovered] : "Presets set these too. Done on the main page saves.";
        this.drawCenteredString(this.fontRenderer, help, this.width / 2, Math.min(this.height - 10, top + 216), 0xA0A0A0); // under Done
        super.drawScreen(mouseX, mouseY, delta);
    }
}
