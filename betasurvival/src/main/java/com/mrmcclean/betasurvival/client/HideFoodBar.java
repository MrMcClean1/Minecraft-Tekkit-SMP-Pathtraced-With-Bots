package com.mrmcclean.betasurvival.client;

import com.mrmcclean.betasurvival.BetaSurvival;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

/** Client side: no food bar (or what mods draw on it), and the sprint key does nothing. */
@Mod.EventBusSubscriber(modid = BetaSurvival.MOD_ID, value = Side.CLIENT)
public final class HideFoodBar {
    private HideFoodBar() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void overlay(RenderGameOverlayEvent.Pre e) {
        if (BetaSurvival.Settings.noHunger && e.getType() == RenderGameOverlayEvent.ElementType.FOOD && com.mrmcclean.betasurvival.Rules.clientOn) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !BetaSurvival.Settings.noSprinting || !com.mrmcclean.betasurvival.Rules.clientOn) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings == null) return;
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSprint.getKeyCode(), false);
        if (mc.player != null && mc.player.isSprinting()) mc.player.setSprinting(false);
    }
}
