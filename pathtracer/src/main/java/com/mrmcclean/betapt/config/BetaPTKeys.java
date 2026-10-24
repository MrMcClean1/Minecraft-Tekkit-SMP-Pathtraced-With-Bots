package com.mrmcclean.betapt.config;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * The path tracer's keys, in Options, Controls under "Path Tracer" (Forge saves them in options.txt and shows clashes
 * in red there). Defaults F7 on/off, Home view, F9 denoiser, F10 look, F4 presets, as on Beta.
 */
public final class BetaPTKeys {
    private BetaPTKeys() {}
    private static final String CAT = "Path Tracer";

    public static final KeyBinding TOGGLE = new KeyBinding("Path tracer on/off", Keyboard.KEY_F7, CAT);
    public static final KeyBinding VIEW = new KeyBinding("Path tracer view", Keyboard.KEY_HOME, CAT);
    public static final KeyBinding DENOISER = new KeyBinding("Path tracer denoiser", Keyboard.KEY_F9, CAT);
    public static final KeyBinding LOOK = new KeyBinding("Path tracer look", Keyboard.KEY_F10, CAT);
    /** Steps through the presets: Off (Minecraft's renderer), Beta, Faithful, Realistic. */
    public static final KeyBinding PRESET = new KeyBinding("Path tracer preset", Keyboard.KEY_F4, CAT);
    public static final KeyBinding[] ALL = {TOGGLE, VIEW, DENOISER, LOOK, PRESET};

    public static void register() {
        for (KeyBinding k : ALL) net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(k);
    }
}
