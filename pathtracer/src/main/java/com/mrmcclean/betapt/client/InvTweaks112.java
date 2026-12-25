package com.mrmcclean.betapt.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Toggleable Inventory Tweaks QoL for 1.12.2 (enabled by default; toggle in Path Tracer > Effects...
 * or config/inventorycontrols.properties). Uses official server-synced windowClick packets (100% SMP safe),
 * and cleanly cooperates with bundled InventoryTweaks / MouseTweaks mods when present.
 */
public final class InvTweaks112 {
    public static final InvTweaks112 INSTANCE = new InvTweaks112();
    private InvTweaks112() {}

    public static boolean enabled = true;
    public static int maxCraftClicks = 64;
    public static String deferInvTweaksMods = "inventorytweaks,invtweaks";
    public static String deferMouseTweaksMods = "mousetweaks";
    private static boolean loaded = false;
    private static Boolean hasInvTweaksMod = null;
    private static Boolean hasMouseTweaksMod = null;

    private static File cfgDir() {
        Minecraft mc = Minecraft.getMinecraft();
        return new File(mc != null && mc.gameDir != null ? mc.gameDir : new File("."), "config");
    }

    public static boolean isEnabled() {
        if (!loaded) load();
        return enabled;
    }

    public static void load() {
        loaded = true;
        File f = new File(cfgDir(), "inventorycontrols.properties");
        Properties p = new Properties();
        if (f.isFile()) {
            try (FileInputStream in = new FileInputStream(f)) { p.load(in); } catch (Exception ignored) {}
        }
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
        try { maxCraftClicks = Math.max(1, Math.min(256, Integer.parseInt(p.getProperty("maxCraftClicks", "64").trim()))); } catch (Exception ignored) {}
        deferInvTweaksMods = p.getProperty("deferInvTweaksMods", deferInvTweaksMods).trim();
        deferMouseTweaksMods = p.getProperty("deferMouseTweaksMods", deferMouseTweaksMods).trim();
        hasInvTweaksMod = null;
        hasMouseTweaksMod = null;
        save();
    }

    public static void save() {
        File f = new File(cfgDir(), "inventorycontrols.properties");
        Properties p = new Properties();
        p.setProperty("enabled", "" + enabled);
        p.setProperty("maxCraftClicks", "" + maxCraftClicks);
        p.setProperty("deferInvTweaksMods", deferInvTweaksMods);
        p.setProperty("deferMouseTweaksMods", deferMouseTweaksMods);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            p.store(out, "Inventory Tweaks QoL controls (enabled by default; toggle in Path Tracer > Effects)");
        } catch (Exception ignored) {}
    }

    public static boolean toggle() {
        if (!loaded) load();
        enabled = !enabled;
        save();
        syncBundledInvTweaksCfg(enabled);
        return enabled;
    }

    private static void syncBundledInvTweaksCfg(boolean on) {
        try {
            File cfg = new File(cfgDir(), "InvTweaks.cfg");
            if (!cfg.isFile()) return;
            Properties p = new Properties();
            try (FileInputStream in = new FileInputStream(cfg)) { p.load(in); }
            p.setProperty("enableMiddleClick", "" + on);
            p.setProperty("enableShortcuts", "" + on);
            p.setProperty("showChestButtons", "" + on);
            p.setProperty("enableAutoRefill", "" + on);
            try (FileOutputStream out = new FileOutputStream(cfg)) { p.store(out, "Inventory Tweaks Configuration"); }
        } catch (Throwable ignored) {}
    }

    private static boolean anyModLoaded(String csv) {
        if (csv == null || csv.isEmpty()) return false;
        for (String id : csv.split(",")) {
            String t = id.trim();
            if (!t.isEmpty() && Loader.isModLoaded(t)) return true;
        }
        return false;
    }

    private static boolean invTweaksModLoaded() {
        if (hasInvTweaksMod == null) hasInvTweaksMod = anyModLoaded(deferInvTweaksMods);
        return hasInvTweaksMod;
    }

    private static boolean mouseTweaksModLoaded() {
        if (hasMouseTweaksMod == null) hasMouseTweaksMod = anyModLoaded(deferMouseTweaksMods);
        return hasMouseTweaksMod;
    }

    @SubscribeEvent
    public void onMouseInput(GuiScreenEvent.MouseInputEvent.Pre event) {
        if (!isEnabled()) return;
        GuiScreen scr = event.getGui();
        if (!(scr instanceof GuiContainer) || scr instanceof GuiContainerCreative) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null || mc.playerController == null) return;
        GuiContainer gc = (GuiContainer) scr;
        Slot hovered = gc.getSlotUnderMouse();
        if (hovered == null) return;

        int btn = Mouse.getEventButton();
        boolean pressed = Mouse.getEventButtonState();
        int wheel = Mouse.getEventDWheel();

        // Mouse wheel move (fallback when MouseTweaks mod is not loaded)
        if (wheel != 0 && !mouseTweaksModLoaded() && hovered.getHasStack() && !(hovered instanceof SlotCrafting)) {
            mc.playerController.windowClick(gc.inventorySlots.windowId, hovered.slotNumber, 0, ClickType.QUICK_MOVE, mc.player);
            event.setCanceled(true);
            return;
        }

        if (!pressed) return;

        // Defer click shortcuts to bundled InventoryTweaks-1.63 when installed so there is zero double-click conflict
        if (invTweaksModLoaded()) return;

        // Ctrl+Shift+Click: move ALL matching stacks from the clicked side across (100% SMP safe!)
        if (btn == 0 && GuiScreen.isShiftKeyDown() && GuiScreen.isCtrlKeyDown() && hovered.getHasStack() && !(hovered instanceof SlotCrafting)) {
            moveAllMatching(mc, gc.inventorySlots, hovered);
            event.setCanceled(true);
            return;
        }

        // Ctrl+Click on Crafting Result: craft up to 1 full stack cleanly
        if (btn == 0 && GuiScreen.isCtrlKeyDown() && !GuiScreen.isShiftKeyDown() && hovered instanceof SlotCrafting && hovered.getHasStack()) {
            craftOneStack(mc, gc.inventorySlots, hovered);
            event.setCanceled(true);
        }
    }

    private static void moveAllMatching(Minecraft mc, Container container, Slot hovered) {
        ItemStack ref = hovered.getStack().copy();
        boolean fromPlayer = hovered.inventory instanceof InventoryPlayer;
        List<Slot> targets = new ArrayList<>();
        for (Slot s : container.inventorySlots) {
            if (s instanceof SlotCrafting || !s.getHasStack()) continue;
            boolean isPlayer = s.inventory instanceof InventoryPlayer;
            if (isPlayer != fromPlayer) continue;
            if (fromPlayer && s.getSlotIndex() >= 36) continue;
            ItemStack st = s.getStack();
            if (st.getItem() == ref.getItem() && st.getMetadata() == ref.getMetadata() && ItemStack.areItemStackTagsEqual(st, ref)) {
                targets.add(s);
            }
        }
        for (Slot s : targets) {
            if (s.getHasStack()) {
                mc.playerController.windowClick(container.windowId, s.slotNumber, 0, ClickType.QUICK_MOVE, mc.player);
            }
        }
    }

    private static void craftOneStack(Minecraft mc, Container container, Slot resultSlot) {
        ItemStack first = resultSlot.getStack();
        if (first.isEmpty()) return;
        int maxStack = first.getMaxStackSize();
        int crafted = 0;
        for (int i = 0; i < maxCraftClicks && crafted < maxStack; i++) {
            ItemStack cur = resultSlot.getStack();
            if (cur.isEmpty() || cur.getItem() != first.getItem() || cur.getMetadata() != first.getMetadata()) break;
            if (crafted > 0 && crafted + cur.getCount() > maxStack) break;
            crafted += cur.getCount();
            mc.playerController.windowClick(container.windowId, resultSlot.slotNumber, 0, ClickType.QUICK_MOVE, mc.player);
        }
    }
}
