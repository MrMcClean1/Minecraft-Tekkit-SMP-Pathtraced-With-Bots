package com.mrmcclean.betapt.config;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * The path tracer's keys, in Options, Controls under "Path Tracer" (Forge saves them in options.txt and shows clashes
 * in red there). Defaults F6 on/off, F12 view, End denoiser, F10 look, F4 presets (Beta's F7 and Home belong to other
 * mods in Tekkit; MAtmos is moved from F4 to Insert automatically so F4 stays presets across all versions).
 */
public final class BetaPTKeys {
    private BetaPTKeys() {}
    private static final String CAT = "Path Tracer";

    public static final KeyBinding TOGGLE = new KeyBinding("Path tracer on/off", Keyboard.KEY_F6, CAT);
    public static final KeyBinding VIEW = new KeyBinding("Path tracer view", Keyboard.KEY_F12, CAT);
    public static final KeyBinding DENOISER = new KeyBinding("Path tracer denoiser", Keyboard.KEY_END, CAT);
    public static final KeyBinding LOOK = new KeyBinding("Path tracer look", Keyboard.KEY_F10, CAT);
    /** Steps through the presets: Off (Minecraft's renderer), Beta, Faithful, Realistic, Cinematic. */
    public static final KeyBinding PRESET = new KeyBinding("Path tracer preset", Keyboard.KEY_F4, CAT);
    /** Photo mode (when switched on in Path Tracer > Effects > Photo, time-lapse...): pause and add up a noise-free still. */
    public static final KeyBinding PHOTO = new KeyBinding("Path tracer photo mode", Keyboard.KEY_F9, CAT);
    /** Cycle F5 third-person camera style (Centered / Shoulder Right / Shoulder Left), rebindable in Options > Controls. */
    public static final KeyBinding F5_STYLE = new KeyBinding("F5 camera style", Keyboard.KEY_F8, CAT);
    /** Time-lapse (when switched on in Path Tracer > Effects > Photo, time-lapse...): a camera keyframe where you are. */
    public static final KeyBinding KEYFRAME = new KeyBinding("Path tracer time-lapse keyframe", Keyboard.KEY_NEXT, CAT);
    public static final KeyBinding[] ALL = {TOGGLE, VIEW, DENOISER, LOOK, PRESET, F5_STYLE, PHOTO, KEYFRAME};

    private static final int[] SPARE = {Keyboard.KEY_INSERT, Keyboard.KEY_F6, Keyboard.KEY_F12, Keyboard.KEY_END, Keyboard.KEY_PRIOR,
            Keyboard.KEY_NEXT, Keyboard.KEY_PAUSE, Keyboard.KEY_SCROLL, Keyboard.KEY_NUMPAD7, Keyboard.KEY_NUMPAD9};

    /**
     * Once, when the game starts:
     * 1. If MAtmos is still on F4 and Path tracer preset uses F4, move MAtmos to Insert (or the first free spare key)
     *    so F4 works for presets consistently across Classic, Indev, Alpha, Beta, and Tekkit.
     * 2. Any other tracer key still on its default that another mod also uses moves to a free key, saved in options.txt.
     * Keys you set yourself stay as they are. Returns what moved, for the chat.
     */
    public static java.util.List<String> resolveClashes(net.minecraft.client.settings.GameSettings gs) {
        java.util.List<String> moved = new java.util.ArrayList<>();
        if (PRESET.getKeyCode() == Keyboard.KEY_F4) {
            for (KeyBinding other : gs.keyBindings) {
                if (other == PRESET || other.getKeyCode() != Keyboard.KEY_F4) continue;
                String desc = other.getKeyDescription();
                if (desc == null || !desc.toLowerCase(java.util.Locale.ROOT).contains("matmos")) continue;
                for (int spare : SPARE) {
                    if (taken(gs, other, spare)) continue;
                    com.mrmcclean.betapt.BetaPT.LOGGER.info("Moving \"{}\" from F4 to {} so F4 cycles path tracer presets",
                            desc, Keyboard.getKeyName(spare));
                    moved.add(desc + ": " + Keyboard.getKeyName(spare));
                    other.setKeyModifierAndCode(net.minecraftforge.client.settings.KeyModifier.NONE, spare);
                    break;
                }
            }
        }
        for (KeyBinding mine : ALL) {
            if (!mine.isSetToDefaultValue() || !taken(gs, mine, mine.getKeyCode())) continue;
            for (int spare : SPARE) {
                if (taken(gs, mine, spare)) continue;
                com.mrmcclean.betapt.BetaPT.LOGGER.info("Key {} is used by another mod: \"{}\" moved to {}",
                        Keyboard.getKeyName(mine.getKeyCode()), mine.getKeyDescription(), Keyboard.getKeyName(spare));
                moved.add(mine.getKeyDescription() + ": " + Keyboard.getKeyName(spare));
                mine.setKeyModifierAndCode(net.minecraftforge.client.settings.KeyModifier.NONE, spare);
                break;
            }
        }
        if (!moved.isEmpty()) { KeyBinding.resetKeyBindingArrayAndHash(); gs.saveOptions(); }
        return moved;
    }

    private static boolean taken(net.minecraft.client.settings.GameSettings gs, KeyBinding mine, int code) {
        for (KeyBinding k : gs.keyBindings) if (k != mine && k.getKeyCode() == code && code != 0) return true;
        return false;
    }

    public static void register() {
        for (KeyBinding k : ALL) net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(k);
    }
}
