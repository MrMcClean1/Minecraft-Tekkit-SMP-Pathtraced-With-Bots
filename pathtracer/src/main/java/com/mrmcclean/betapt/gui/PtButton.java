package com.mrmcclean.betapt.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

/**
 * 1.12.2 responsive button widget: renders crisp 4-quadrant sliced textures at ANY width/height
 * (12..20px tall) with vertically centered labels so compact layouts never overlap.
 */
public class PtButton extends GuiButton {
    public PtButton(int id, int x, int y, String text) { super(id, x, y, text); }
    public PtButton(int id, int x, int y, int width, int height, String text) { super(id, x, y, width, height, text); }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
        if (!this.visible) return;
        mc.getTextureManager().bindTexture(BUTTON_TEXTURES);
        GlStateManager.color(1f, 1f, 1f, 1f);
        this.hovered = mouseX >= this.x && mouseY >= this.y && mouseX < this.x + this.width && mouseY < this.y + this.height;
        int state = this.getHoverState(this.hovered);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        int v = 46 + state * 20;
        int wL = this.width / 2;
        int wR = this.width - wL;
        int hT = this.height / 2;
        int hB = this.height - hT;
        this.drawTexturedModalRect(this.x, this.y, 0, v, wL, hT);
        this.drawTexturedModalRect(this.x + wL, this.y, 200 - wR, v, wR, hT);
        this.drawTexturedModalRect(this.x, this.y + hT, 0, v + 20 - hB, wL, hB);
        this.drawTexturedModalRect(this.x + wL, this.y + hT, 200 - wR, v + 20 - hB, wR, hB);
        this.mouseDragged(mc, mouseX, mouseY);
        int col = !this.enabled ? 0xFFA0A0A0 : (this.hovered ? 0xFFFFFFA0 : 0xFFE0E0E0);
        this.drawCenteredString(mc.fontRenderer, this.displayString, this.x + this.width / 2, this.y + (this.height - 8) / 2, col);
    }
}
