package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

/**
 * Pack Music: a music player for the pack (client only). It takes over from Minecraft's own music: each screen and
 * dimension (title screen, overworld, creative, Nether, End, Aether, Twilight Forest...) has its own playlist of
 * tracks you can switch on and off, with classic Minecraft and Aether music mixed in by default. Play, pause,
 * skip, volume, shuffle and the gap between tracks are on the music screen (Y, or the Music button on the title and
 * pause screens). Records in jukeboxes play as normal.
 */
@Mod(modid = PackMusic.MOD_ID, name = "Pack Music", version = "2.0.0", clientSideOnly = true, acceptableRemoteVersions = "*")
public class PackMusic {
    public static final String MOD_ID = "packmusic";
    public static final Logger LOG = LogManager.getLogger("Pack Music");
    static KeyBinding key;
    static final int BUTTON_ID = 7391;

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        key = new KeyBinding("Music player", Keyboard.KEY_Y, "Pack Music");
        ClientRegistry.registerKeyBinding(key);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent e) {
        Settings.load();
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (!SelfTest.done && mc.currentScreen != null && (mc.currentScreen.getClass().getSimpleName().contains("MainMenu") || mc.currentScreen.getClass().getName().contains("custommainmenu")) && SelfTest.wanted(mc)) SelfTest.run(mc);
        Player.INSTANCE.tick(mc);
    }

    @SubscribeEvent
    public void keys(InputEvent.KeyInputEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (key.isPressed() && mc.currentScreen == null) mc.displayGuiScreen(new GuiMusic(null));
    }

    /** Minecraft's (and mods') own music is held back while the player runs; records still play. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void sound(PlaySoundEvent e) {
        if (!Settings.s.enabled || e.getSound() == null || e.getSound() instanceof Track.Sound) return;
        if (e.getSound().getCategory() != net.minecraft.util.SoundCategory.MUSIC) return;
        String id = e.getSound().getSoundLocation().getPath();
        if (id.startsWith("records.") || id.startsWith("record.")) return;
        e.setResultSound(null);
    }

    @SubscribeEvent
    public void guiInit(GuiScreenEvent.InitGuiEvent.Post e) {
        // the self test runs as the title screen opens, before another test can leave it on the next tick
        Minecraft mc = Minecraft.getMinecraft();
        if (!SelfTest.done && (e.getGui().getClass().getSimpleName().contains("MainMenu") || e.getGui().getClass().getName().contains("custommainmenu")) && SelfTest.wanted(mc)) SelfTest.run(mc);
        if (e.getGui() instanceof GuiMainMenu) e.getButtonList().add(new GuiButton(BUTTON_ID, 2, 2, 60, 20, "Music"));
        else if (e.getGui() instanceof GuiIngameMenu) e.getButtonList().add(new GuiButton(BUTTON_ID, e.getGui().width - 62, 2, 60, 20, "Music"));
    }

    @SubscribeEvent
    public void guiClick(GuiScreenEvent.ActionPerformedEvent.Pre e) {
        if (e.getButton().id == BUTTON_ID && (e.getGui() instanceof GuiMainMenu || e.getGui() instanceof GuiIngameMenu)) {
            Minecraft.getMinecraft().displayGuiScreen(new GuiMusic(e.getGui()));
            e.setCanceled(true);
        }
    }
}
