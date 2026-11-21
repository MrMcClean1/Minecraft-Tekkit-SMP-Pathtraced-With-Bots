package com.mrmcclean.betapt.gui;

import com.mrmcclean.betapt.render.PhotoMode;
import com.mrmcclean.betapt.render.TimeLapse;
import net.minecraft.client.gui.GuiScreen;

/**
 * On screen while a time-lapse records (TimeLapse.start): the game is paused, the HUD hidden, each picture adds up
 * photo mode's samples and is saved before the camera moves on. Esc stops it (the pictures so far stay).
 */
public class TimeLapseScreen extends GuiScreen {
    private boolean keptHideGui;

    @Override
    public void initGui() {
        if (!PhotoMode.active()) {
            keptHideGui = mc.gameSettings.hideGUI;
            mc.gameSettings.hideGUI = true;
            PhotoMode.begin(mc);
        }
    }

    @Override
    public void onGuiClosed() {
        TimeLapse.finish(mc, false); // Esc: stop where it is (after the last picture this does nothing)
        PhotoMode.end(mc);
        mc.gameSettings.hideGUI = keptHideGui;
    }

    @Override
    public boolean doesGuiPauseGame() { return true; }

    @Override
    public void drawScreen(int mouseX, int mouseY, float delta) {
        String s = String.format(java.util.Locale.ROOT, "Time-lapse: picture %d of %d, %d / %d samples. Esc stops.",
                Math.min(TimeLapse.index() + 1, TimeLapse.frames), TimeLapse.frames, Math.min(PhotoMode.count, PhotoMode.samples), PhotoMode.samples);
        this.drawString(this.fontRenderer, s, 6, 6, 0xFFFFFF);
        super.drawScreen(mouseX, mouseY, delta);
    }
}
