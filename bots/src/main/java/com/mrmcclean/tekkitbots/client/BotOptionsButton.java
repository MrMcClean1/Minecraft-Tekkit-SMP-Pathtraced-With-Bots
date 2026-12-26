package com.mrmcclean.tekkitbots.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.List;

/**
 * Dynamically adds a collision-free "Bots..." button to Minecraft 1.12.2's Options screen.
 * Scans existing vanilla and modded buttons to place "Bots..." in the free band above Done,
 * or splits the Done row evenly side-by-side when the screen or mods fill that band.
 */
public final class BotOptionsButton {
    private static final int BUTTON_ID = 7302;
    private static final BotOptionsButton INSTANCE = new BotOptionsButton();
    private BotOptionsButton() {}

    public static void install() { MinecraftForge.EVENT_BUS.register(INSTANCE); }

    @SubscribeEvent
    public void init(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiOptions)) return;
        int w = e.getGui().width;
        int h = e.getGui().height;
        List<GuiButton> list = e.getButtonList();
        GuiButton done = null;
        int maxAboveDone = 0;
        for (GuiButton b : list) {
            if (b.id == 200) { done = b; break; }
        }
        int doneY = done != null ? done.y : (h - 26);
        for (GuiButton b : list) {
            if (b == done) continue;
            if (b.y < doneY && b.y + b.height > maxAboveDone) {
                maxAboveDone = b.y + b.height;
            }
        }

        int margin = Math.max(4, Math.min(16, w / 32));
        int panelW = Math.min(Math.max(140, w - 2 * margin), 310);
        int gap = Math.max(4, Math.min(8, panelW / 48));

        GuiButton botsBtn;
        int freeGap = doneY - maxAboveDone;
        if (freeGap >= 24) {
            int bw = Math.min(panelW, 200);
            int bx = (w - bw) / 2;
            int by = maxAboveDone + (freeGap - 20) / 2;
            botsBtn = new GuiButton(BUTTON_ID, bx, by, bw, 20, "Bots...");
        } else if (done != null) {
            int colW = (panelW - gap) / 2;
            int left = (w - panelW) / 2;
            done.x = left;
            done.width = colW;
            botsBtn = new GuiButton(BUTTON_ID, left + colW + gap, done.y, panelW - colW - gap, done.height, "Bots...");
        } else {
            int bw = Math.min(panelW, 200);
            botsBtn = new GuiButton(BUTTON_ID, (w - bw) / 2, Math.max(4, h - 24), bw, 20, "Bots...");
        }
        botsBtn.enabled = Minecraft.getMinecraft().world != null;
        list.add(botsBtn);
    }

    @SubscribeEvent
    public void click(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (e.getGui() instanceof GuiOptions && e.getButton().id == BUTTON_ID && e.getButton().enabled) {
            GuiBotMenu.open();
            e.setCanceled(true);
        }
    }
}
