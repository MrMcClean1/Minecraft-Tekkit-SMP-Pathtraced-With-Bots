package com.mrmcclean.betapt.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 1.12.2 responsive slider widget supporting arbitrary width/height via 4-quadrant texture slicing.
 */
public class PtSlider extends GuiButton {
    public float value;           // 0..1
    private boolean dragging;
    private final float steps;    // snap to this many steps (0 = smooth)
    private final Function<Float, String> label;
    private final Consumer<Float> onChange;

    public PtSlider(int id, int x, int y, float value, float steps, Function<Float, String> label, Consumer<Float> onChange) {
        this(id, x, y, 150, 20, value, steps, label, onChange);
    }

    public PtSlider(int id, int x, int y, int width, int height, float value, float steps, Function<Float, String> label, Consumer<Float> onChange) {
        super(id, x, y, width, height, "");
        this.value = value;
        this.steps = steps;
        this.label = label;
        this.onChange = onChange;
        this.displayString = label.apply(value);
    }

    private void setFromMouse(int mouseX) {
        float v = (mouseX - (this.x + 4)) / (float) Math.max(1, this.width - 8);
        v = Math.max(0f, Math.min(1f, v));
        if (steps > 0) v = Math.round(v * steps) / steps;
        if (v != value) {
            value = v;
            onChange.accept(v);
        }
        this.displayString = label.apply(value);
    }

    @Override
    protected int getHoverState(boolean mouseOver) { return 0; }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
        if (!this.visible) return;
        if (dragging) setFromMouse(mouseX);
        mc.getTextureManager().bindTexture(BUTTON_TEXTURES);
        GlStateManager.color(1f, 1f, 1f, 1f);
        this.hovered = mouseX >= this.x && mouseY >= this.y && mouseX < this.x + this.width && mouseY < this.y + this.height;
        int wL = this.width / 2;
        int wR = this.width - wL;
        int hT = this.height / 2;
        int hB = this.height - hT;
        this.drawTexturedModalRect(this.x, this.y, 0, 46, wL, hT);
        this.drawTexturedModalRect(this.x + wL, this.y, 200 - wR, 46, wR, hT);
        this.drawTexturedModalRect(this.x, this.y + hT, 0, 46 + 20 - hB, wL, hB);
        this.drawTexturedModalRect(this.x + wL, this.y + hT, 200 - wR, 46 + 20 - hB, wR, hB);
        int knob = this.x + (int) (value * Math.max(0, this.width - 8));
        this.drawTexturedModalRect(knob, this.y, 0, 66, 4, hT);
        this.drawTexturedModalRect(knob + 4, this.y, 196, 66, 4, hT);
        this.drawTexturedModalRect(knob, this.y + hT, 0, 66 + 20 - hB, 4, hB);
        this.drawTexturedModalRect(knob + 4, this.y + hT, 196, 66 + 20 - hB, 4, hB);
        int col = !this.enabled ? 0xFFA0A0A0 : (this.hovered ? 0xFFFFFFA0 : 0xFFE0E0E0);
        this.drawCenteredString(mc.fontRenderer, this.displayString, this.x + this.width / 2, this.y + (this.height - 8) / 2, col);
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        if (super.mousePressed(mc, mouseX, mouseY)) {
            setFromMouse(mouseX);
            dragging = true;
            return true;
        }
        return false;
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY) { dragging = false; }
}
