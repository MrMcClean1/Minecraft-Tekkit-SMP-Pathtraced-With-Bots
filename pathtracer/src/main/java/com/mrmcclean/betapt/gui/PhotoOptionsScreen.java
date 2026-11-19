package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.render.PhotoMode;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Path Tracer > Effects > Photo, time-lapse... : photo mode's switch and the settings its stills use. Saved with
 * the main page's Done (and when photo mode closes).
 */
public class PhotoOptionsScreen extends GuiScreen {
    private final GuiScreen parent;

    public PhotoOptionsScreen(GuiScreen parent) { this.parent = parent; }

    @Override
    public void initGui() {
        int left = this.width / 2 - 155, right = this.width / 2 + 5, top = this.height / 6;
        this.buttonList.clear();
        this.buttonList.add(new GuiButton(1, left, top, 150, 20, photoText()));
        this.buttonList.add(PhotoScreen.samplesSlider(2, right, top));
        this.buttonList.add(PhotoScreen.apertureSlider(3, left, top + 24));
        this.buttonList.add(PhotoScreen.sunSlider(4, right, top + 24));
        this.buttonList.add(new GuiButton(200, this.width / 2 - 100, top + 168, 200, 20, "Done"));
    }

    private static String photoText() { return "Photo mode: " + (PhotoMode.enabled ? "ON" : "OFF"); }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == 1) { PhotoMode.enabled = !PhotoMode.enabled; b.displayString = photoText(); }
        if (b.id == 200) this.mc.displayGuiScreen(parent);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        this.drawDefaultBackground();
        int top = this.height / 6;
        if (top - 20 >= 2) this.drawCenteredString(this.fontRenderer, "Photo and Time-lapse", this.width / 2, top - 20, 0xFFFFFF);
        String key = org.lwjgl.input.Keyboard.getKeyName(com.mrmcclean.betapt.config.BetaPTKeys.PHOTO.getKeyCode());
        this.drawCenteredString(this.fontRenderer, "Photo key: " + key + ". Stills go to screenshots/, focused where the crosshair points.",
                this.width / 2, top + 50, 0xA0A0A0);
        super.drawScreen(mouseX, mouseY, delta);
    }
}
