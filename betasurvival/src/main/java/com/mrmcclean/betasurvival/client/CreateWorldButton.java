package com.mrmcclean.betasurvival.client;

import com.mrmcclean.betasurvival.BetaSurvival;
import com.mrmcclean.betasurvival.Rules;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiCreateWorld;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

/** "Beta survival: ON" on the Create World screen, between Game Mode and More World Options (hidden with the more options). */
@Mod.EventBusSubscriber(modid = BetaSurvival.MOD_ID, value = Side.CLIENT)
public final class CreateWorldButton {
    private CreateWorldButton() {}
    private static final int ID = 7317;
    private static GuiButton button, gameMode;

    private static String text() { return "Beta survival: " + (Rules.nextWorld != null ? Rules.nextWorld : BetaSurvival.Settings.enabledByDefault ? "ON" : "OFF").toString().replace("true", "ON").replace("false", "OFF"); }

    @SubscribeEvent
    public static void init(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiCreateWorld)) return;
        if (Rules.nextWorld == null) Rules.nextWorld = BetaSurvival.Settings.enabledByDefault;
        gameMode = null;
        for (GuiButton b : e.getButtonList()) if (b.id == 2) gameMode = b;
        button = new GuiButton(ID, e.getGui().width / 2 - 75, 136, 150, 20, text());
        e.getButtonList().add(button);
    }

    @SubscribeEvent
    public static void click(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (!(e.getGui() instanceof GuiCreateWorld) || e.getButton().id != ID) return;
        Rules.nextWorld = !Boolean.TRUE.equals(Rules.nextWorld);
        e.getButton().displayString = text();
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void draw(GuiScreenEvent.DrawScreenEvent.Pre e) {
        if (e.getGui() instanceof GuiCreateWorld && button != null && gameMode != null) button.visible = gameMode.visible;
    }
}
