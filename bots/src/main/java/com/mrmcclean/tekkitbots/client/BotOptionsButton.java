package com.mrmcclean.tekkitbots.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * The bots' own entry in Minecraft's Options (the path tracer's is in Video Settings): "Bots..." on the free row
 * above Done opens the bot menu (H in game). Only in a world: on the title screen there are no bots to show.
 */
public final class BotOptionsButton {
    private static final int BUTTON_ID = 7302;
    private static final BotOptionsButton INSTANCE = new BotOptionsButton();
    private BotOptionsButton() {}

    public static void install() { MinecraftForge.EVENT_BUS.register(INSTANCE); }

    @SubscribeEvent
    public void init(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiOptions)) return;
        GuiButton b = new GuiButton(BUTTON_ID, e.getGui().width / 2 - 100, e.getGui().height / 6 + 144 - 6, 200, 20, "Bots...");
        b.enabled = Minecraft.getMinecraft().world != null;
        e.getButtonList().add(b);
    }

    @SubscribeEvent
    public void click(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (e.getGui() instanceof GuiOptions && e.getButton().id == BUTTON_ID && e.getButton().enabled) {
            GuiBotMenu.open();
            e.setCanceled(true);
        }
    }
}
