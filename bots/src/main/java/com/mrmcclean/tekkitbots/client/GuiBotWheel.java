package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.quest.QuestNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.RayTraceResult;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The quick order wheel: hold H (the bot key: a tap opens the full menu), move the mouse toward an order, let go. It goes to the
 * bot you're looking at, or the nearest one within 16 blocks. The same words as typing them in chat, so every rule
 * (permissions, claims, the bot's own judgement) still applies. 
 */
public final class GuiBotWheel extends GuiScreen {
    static final String[][] ORDERS = {
            {"Follow me", "follow me"}, {"Stay here", "stay here"}, {"Come here", "come here"}, {"Protect me", "protect me"},
            {"Go home", "go home"}, {"Skip that", "skip that"}, {"Get unstuck", "get unstuck"}, {"Stop", "stop"}};
    final String target;
    int picked = -1;

    GuiBotWheel(String target) { this.target = target; }

    static void open() {
        Minecraft mc = Minecraft.getMinecraft();
        String t = null;
        RayTraceResult r = mc.objectMouseOver;
        if (r != null && r.typeOfHit == RayTraceResult.Type.ENTITY && r.entityHit instanceof EntityPlayer) t = r.entityHit.getName();
        else {
            double bd = 16 * 16;
            for (EntityPlayer e : mc.world.playerEntities) {
                if (e == mc.player) continue;
                double d = e.getDistanceSq(mc.player);
                if (d < bd) { bd = d; t = e.getName(); }
            }
        }
        if (t == null) { mc.ingameGUI.setOverlayMessage("No bot close by", false); return; }
        mc.displayGuiScreen(new GuiBotWheel(t));
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void drawScreen(int mx, int my, float partial) {
        int cx = width / 2, cy = height / 2, r = Math.min(width, height) / 4;
        double dx = mx - cx, dy = my - cy;
        picked = dx * dx + dy * dy < 15 * 15 ? -1 : (int) Math.floorMod(Math.round(Math.atan2(dx, -dy) / (2 * Math.PI) * ORDERS.length), ORDERS.length);
        drawCenteredString(fontRenderer, target, cx, cy - 4, 0xFFFFFF);
        for (int i = 0; i < ORDERS.length; i++) {
            double a = 2 * Math.PI * i / ORDERS.length;
            int x = cx + (int) (Math.sin(a) * r), y = cy - (int) (Math.cos(a) * r);
            int w = fontRenderer.getStringWidth(ORDERS[i][0]) / 2 + 6;
            Gui.drawRect(x - w, y - 9, x + w, y + 9, i == picked ? 0xC0308030 : 0x90000000);
            drawCenteredString(fontRenderer, ORDERS[i][0], x, y - 4, i == picked ? 0xFFFF80 : 0xFFFFFF);
        }
        super.drawScreen(mx, my, partial);
    }

    @Override public void updateScreen() {
        // let go of the key: send what's picked (nothing if the mouse is still in the middle)
        int code = QuestClient.botKey.getKeyCode();
        boolean down = code < 0 ? Mouse.isButtonDown(code + 100) : code > 0 && Keyboard.isKeyDown(code);
        if (!down) choose();
    }

    @Override protected void mouseClicked(int mx, int my, int button) { choose(); }

    void choose() {
        if (picked >= 0) QuestNet.NET.sendToServer(new QuestNet.Request(6, target + "\t" + ORDERS[picked][1]));
        mc.displayGuiScreen(null);
    }
}
