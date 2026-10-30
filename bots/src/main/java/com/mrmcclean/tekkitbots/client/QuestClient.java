package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.quest.QuestNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

/** The quest book key (J), the book screen when the server's answer arrives, and the tracked-quest panel. */
public final class QuestClient {
    public static final QuestClient INSTANCE = new QuestClient();
    static KeyBinding key;
    static volatile String[] tracker = new String[0];
    static boolean hudHidden;
    static KeyBinding hudKey;
    public static KeyBinding botKey;

    public static void install() {
        key = new KeyBinding("Quest book", Keyboard.KEY_J, "Tekkit Bots");
        hudKey = new KeyBinding("Hide/show tracked quest", Keyboard.KEY_NONE, "Tekkit Bots");
        ClientRegistry.registerKeyBinding(key);
        ClientRegistry.registerKeyBinding(hudKey);
        botKey = new KeyBinding("Bot menu", Keyboard.KEY_B, "Tekkit Bots");
        ClientRegistry.registerKeyBinding(botKey);
        QuestNet.onBots = GuiBotMenu::received;
        MinecraftForge.EVENT_BUS.register(INSTANCE);
        QuestNet.onBook = json -> Minecraft.getMinecraft().addScheduledTask(() -> GuiQuestBook.show(json));
        QuestNet.onTracker = text -> tracker = text.isEmpty() ? new String[0] : text.split("\n");
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null) { tracker = new String[0]; return; }
        while (key.isPressed()) if (mc.currentScreen == null) QuestNet.NET.sendToServer(new QuestNet.Request(0, ""));
        while (hudKey.isPressed()) hudHidden = !hudHidden;
        while (botKey.isPressed()) if (mc.currentScreen == null) GuiBotMenu.open();
    }

    /** Joined a world: tell the server this game has the mod (so the tracker comes). */
    @SubscribeEvent
    public void onJoin(EntityJoinWorldEvent e) {
        if (!e.getWorld().isRemote || e.getEntity() != Minecraft.getMinecraft().player) return;
        Minecraft.getMinecraft().addScheduledTask(() -> { try { QuestNet.NET.sendToServer(new QuestNet.Request(4, "")); } catch (Throwable ignored) {} });
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Text e) {
        String[] t = tracker;
        Minecraft mc = Minecraft.getMinecraft();
        if (t.length == 0 || hudHidden || mc.gameSettings.showDebugInfo || mc.currentScreen instanceof GuiQuestBook) return;
        FontRenderer f = mc.fontRenderer;
        int w = 0;
        for (String s : t) w = Math.max(w, f.getStringWidth(s));
        int x = 4, y = e.getResolution().getScaledHeight() / 3;
        Gui.drawRect(x - 2, y - 2, x + w + 2, y + t.length * 10, 0x70000000);
        for (int i = 0; i < t.length; i++) f.drawStringWithShadow(t[i], x, y + i * 10, 0xFFFFFF);
    }
}
