package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;

import java.util.*;

/**
 * One piece of music: a single sound file (minecraft:music/game/calm1, aether_legacy:music/aether2), found in the
 * game's sound events, so every track can be switched on or off by itself.
 */
public final class Track {
    public final String id;          // the sound file, e.g. minecraft:music/game/calm1
    public final ResourceLocation event;
    final net.minecraft.client.audio.Sound sound;
    public final String group;       // where Minecraft or the mod plays it: music.game, music.menu, music.nether...

    Track(ResourceLocation event, net.minecraft.client.audio.Sound s) {
        this.event = event; this.sound = s; this.id = s.getSoundLocation().toString(); this.group = event.toString();
    }

    /** "Calm 1 (Minecraft)", "Aether 2 (Aether)". */
    public String title() {
        String p = sound.getSoundLocation().getPath();
        String n = p.substring(p.lastIndexOf('/') + 1).replace('_', ' ');
        n = n.replaceAll("([a-z])([0-9])", "$1 $2");
        n = n.isEmpty() ? p : Character.toUpperCase(n.charAt(0)) + n.substring(1);
        String ns = sound.getSoundLocation().getNamespace();
        String from = ns.equals("minecraft") ? "Minecraft" : ns.startsWith("aether") ? "Aether" : ns;
        return n + " (" + from + ")";
    }

    // ---- every track the game knows ----
    private static List<Track> all;

    public static List<Track> all() {
        if (all != null) return all;
        List<Track> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        SoundHandler h = Minecraft.getMinecraft().getSoundHandler();
        for (SoundEvent ev : SoundEvent.REGISTRY) {
            ResourceLocation rl = ev.getSoundName();
            String path = rl.getPath();
            if (!(path.startsWith("music.") || path.startsWith("music_"))) continue;
            SoundEventAccessor acc = h.getAccessor(rl);
            if (acc == null) continue;
            for (net.minecraft.client.audio.Sound s : sounds(acc)) if (seen.add(s.getSoundLocation().toString())) out.add(new Track(rl, s));
        }
        // other mods' music that's only in sounds.json (no registered event): look it up by name
        Set<ResourceLocation> keys = Collections.emptySet();
        try { SoundRegistry reg = ObfuscationReflectionHelper.getPrivateValue(SoundHandler.class, h, "field_147697_e"); keys = reg.getKeys(); } catch (Throwable ignored) {}
        for (ResourceLocation rl : keys) {
            String path = rl.getPath();
            if (!path.startsWith("music.")) continue;
            SoundEventAccessor acc = h.getAccessor(rl);
            if (acc == null) continue;
            for (net.minecraft.client.audio.Sound s : sounds(acc)) if (seen.add(s.getSoundLocation().toString())) out.add(new Track(rl, s));
        }
        out.sort(Comparator.comparing(Track::title));
        all = out;
        StringBuilder ids = new StringBuilder();
        for (Track t : out) ids.append(ids.length() > 0 ? ", " : "").append(t.id);
        PackMusic.LOG.info("{} music tracks found: {}", out.size(), ids);
        return out;
    }

    public static void reset() { all = null; }
    private static boolean warned;

    @SuppressWarnings("unchecked")
    private static List<net.minecraft.client.audio.Sound> sounds(SoundEventAccessor acc) {
        List<net.minecraft.client.audio.Sound> out = new ArrayList<>();
        try {
            List<ISoundEventAccessor<net.minecraft.client.audio.Sound>> list = ObfuscationReflectionHelper.getPrivateValue(SoundEventAccessor.class, acc, "field_188716_a");
            for (ISoundEventAccessor<net.minecraft.client.audio.Sound> a : list) {
                if (a instanceof net.minecraft.client.audio.Sound) out.add((net.minecraft.client.audio.Sound) a);
                else if (a instanceof SoundEventAccessor) out.addAll(sounds((SoundEventAccessor) a));
                else { net.minecraft.client.audio.Sound s = a.cloneEntry(); if (s != null) out.add(s); }
            }
        } catch (Throwable e) {
            if (!warned) { warned = true; PackMusic.LOG.warn("Couldn't list the sounds in a music event ({}); one track per event", e.toString()); }
            net.minecraft.client.audio.Sound s = acc.cloneEntry();
            if (s != null) out.add(s);
        }
        return out;
    }

    public static Track byId(String id) {
        for (Track t : all()) if (t.id.equals(id)) return t;
        return null;
    }

    /** Plays exactly this track (not a random one from its group), at the player's volume. */
    public static final class Sound extends PositionedSound implements ITickableSound {
        final Track track; float vol;
        Sound(Track t, float volume) {
            super(t.event, SoundCategory.MUSIC);
            this.track = t; this.vol = volume;
            this.repeat = false; this.attenuationType = AttenuationType.NONE;
            this.volume = volume;
        }
        @Override public SoundEventAccessor createAccessor(SoundHandler handler) {
            SoundEventAccessor a = handler.getAccessor(positionedSoundLocation);
            this.sound = track.sound;
            return a;
        }
        @Override public float getVolume() { return vol * track.sound.getVolume(); }
        @Override public boolean isDonePlaying() { return false; }
        @Override public void update() {}
    }
}
