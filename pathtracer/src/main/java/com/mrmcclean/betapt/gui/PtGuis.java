package com.mrmcclean.betapt.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.client.IModGuiFactory;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Set;

/**
 * Where the settings page opens from: a "Path Tracer..." button beside Done in Video Settings (Done moves left to
 * make room), and Mods > Tekkit Path Tracer > Config.
 */
public final class PtGuis implements IModGuiFactory {
    public static final PtGuis EVENTS = new PtGuis();
    private static final int BUTTON_ID = 7301;

    @SubscribeEvent
    public void init(GuiScreenEvent.InitGuiEvent.Post e) {
        if (!(e.getGui() instanceof GuiVideoSettings)) return;
        GuiScreen g = e.getGui();
        GuiButton done = null;
        for (GuiButton b : e.getButtonList()) if (b.id == 200) done = b;
        int y = done != null ? done.y : g.height - 27;
        if (done != null) { done.x = g.width / 2 - 155; done.width = 150; }
        e.getButtonList().add(new GuiButton(BUTTON_ID, g.width / 2 + 5, y, 150, 20, "Path Tracer..."));
    }

    @SubscribeEvent
    public void click(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (e.getGui() instanceof GuiVideoSettings && e.getButton().id == BUTTON_ID) {
            Minecraft.getMinecraft().displayGuiScreen(new PathTracerOptionsScreen(e.getGui()));
            e.setCanceled(true);
        }
    }

    // ---- Mods list "Config" button
    @Override public void initialize(Minecraft mc) {}
    @Override public boolean hasConfigGui() { return true; }
    @Override public GuiScreen createConfigGui(GuiScreen parent) { return new PathTracerOptionsScreen(parent); }
    @Override public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() { return null; }
}
