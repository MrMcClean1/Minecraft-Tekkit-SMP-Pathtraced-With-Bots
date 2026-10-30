package com.mrmcclean.betasurvival.client;

import com.mrmcclean.betasurvival.BetaSurvival;
import com.mrmcclean.betasurvival.Rules;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiCreateWorld;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

/**
 * "Beta rules: ALL / SURVIVAL / COMBAT / OFF" on the Create World screen, shown with the Game Mode button (hidden on the More World Options page).
 * It places itself in the first free spot: under Game Mode's description, else beside Game Mode, else any gap further down,
 * checked against every other button on the screen (mods add their own) each time the screen is laid out or resized.
 */
@Mod.EventBusSubscriber(modid = BetaSurvival.MOD_ID, value = Side.CLIENT)
public final class CreateWorldButton {
    private CreateWorldButton() {}
    private static final int ID = 7317;
    private static GuiButton button, gameMode;

    /** One button for both: Beta survival + combat, survival only, combat only, off. */
    private static String text() {
        boolean sv = Rules.nextWorld != null ? Rules.nextWorld : BetaSurvival.Settings.enabledByDefault;
        boolean cb = Rules.nextCombat != null ? Rules.nextCombat : com.mrmcclean.betasurvival.Combat.Settings.combatByDefault;
        return "Beta rules: " + (sv && cb ? "ALL" : sv ? "SURVIVAL" : cb ? "COMBAT" : "OFF");
    }

    @SubscribeEvent
    public static void init(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiCreateWorld)) return;
        if (Rules.nextWorld == null) Rules.nextWorld = BetaSurvival.Settings.enabledByDefault;
        if (Rules.nextCombat == null) Rules.nextCombat = com.mrmcclean.betasurvival.Combat.Settings.combatByDefault;
        gameMode = null;
        for (GuiButton b : e.getButtonList()) if (b.id == 2) gameMode = b;
        button = new GuiButton(ID, 0, 0, 150, 20, text());
        e.getButtonList().add(button);
        place(e.getGui().width, e.getGui().height, e.getButtonList());
    }

    @SubscribeEvent
    public static void click(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (!(e.getGui() instanceof GuiCreateWorld) || e.getButton().id != ID) return;
        boolean sv = Boolean.TRUE.equals(Rules.nextWorld), cb = Boolean.TRUE.equals(Rules.nextCombat);
        // ALL -> SURVIVAL -> COMBAT -> OFF -> ALL
        if (sv && cb) { cb = false; } else if (sv) { sv = false; cb = true; } else if (cb) { cb = false; } else { sv = true; cb = true; }
        Rules.nextWorld = sv; Rules.nextCombat = cb;
        e.getButton().displayString = text();
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void draw(GuiScreenEvent.DrawScreenEvent.Pre e) {
        if (!(e.getGui() instanceof GuiCreateWorld) || button == null || gameMode == null) return;
        boolean was = button.visible;
        button.visible = gameMode.visible;
        if (button.visible && !was) place(e.getGui().width, e.getGui().height, buttons(e.getGui()));
    }

    @SuppressWarnings("unchecked")
    static java.util.List<GuiButton> buttons(net.minecraft.client.gui.GuiScreen g) {
        return net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(net.minecraft.client.gui.GuiScreen.class, g, "field_146292_n");
    }

    /** Game Mode's two description lines sit 22 and 34 px below its top, about 10 px tall each. */
    static void place(int w, int h, java.util.List<GuiButton> all) {
        if (gameMode == null) { button.x = w / 2 - 75; button.y = h / 4 + 10; return; }
        int gx = gameMode.x, gy = gameMode.y, gw = gameMode.width;
        int[][] spots = {
            {w / 2 - 75, gy + 46}, {w / 2 - 75, gy + 48}, {w / 2 - 75, gy + 50},
            {gx + gw + 4, gy}, {gx - 154, gy},
        };
        for (int[] s : spots) if (free(s[0], s[1], w, h, all)) { button.x = s[0]; button.y = s[1]; return; }
        // Nothing free: scan down the middle of the screen for any gap.
        for (int y = gy + 22; y + 20 <= h - 4; y += 2) if (free(w / 2 - 75, y, w, h, all)) { button.x = w / 2 - 75; button.y = y; return; }
        button.x = gx + gw + 4; button.y = gy;
    }

    static boolean free(int x, int y, int w, int h, java.util.List<GuiButton> all) {
        if (x < 2 || y < 2 || x + 150 > w - 2 || y + 20 > h - 2) return false;
        int gy = gameMode.y;
        // Game Mode's description text, centered under it.
        if (x < w / 2 + 120 && x + 150 > w / 2 - 120 && y < gy + 46 && y + 20 > gy + 20) return false;
        for (GuiButton b : all) {
            if (b == button || !b.visible) continue;
            if (x < b.x + b.width + 2 && x + 150 > b.x - 2 && y < b.y + b.height + 2 && y + 20 > b.y - 2) return false;
        }
        return true;
    }
}
