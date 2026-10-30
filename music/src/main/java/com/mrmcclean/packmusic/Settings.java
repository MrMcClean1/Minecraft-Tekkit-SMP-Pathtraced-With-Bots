package com.mrmcclean.packmusic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** config/packmusic.json: on or off, volume, shuffle, the gap between tracks, and each place's playlist. */
public final class Settings {
    public boolean enabled = true;
    public float volume = 1f;          // times Minecraft's own Music slider
    public boolean shuffle = true;
    public int minGapSeconds = 20, maxGapSeconds = 120;
    /** Track ids switched off in a place (place name -> ids). Everything else that suits the place plays. */
    public Map<String, List<String>> off = new HashMap<>();
    /** Tracks added to a place beyond its defaults (place name -> ids). */
    public Map<String, List<String>> on = new HashMap<>();

    public static Settings s = new Settings();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    static File file() { return new File(Minecraft.getMinecraft().gameDir, "config/packmusic.json"); }

    public static void load() {
        File f = file();
        if (f.exists()) try (Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
            Settings x = GSON.fromJson(r, Settings.class);
            if (x != null) s = x;
        } catch (Exception e) { PackMusic.LOG.warn("Couldn't read {}: {}", f, e.toString()); }
        if (s.off == null) s.off = new HashMap<>();
        if (s.on == null) s.on = new HashMap<>();
        save();
    }

    public static void save() {
        File f = file();
        f.getParentFile().mkdirs();
        try (Writer w = Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8)) { GSON.toJson(s, w); }
        catch (Exception e) { PackMusic.LOG.warn("Couldn't save {}: {}", f, e.toString()); }
    }

    public boolean plays(Place p, Track t) {
        List<String> o = off.get(p.name());
        if (o != null && o.contains(t.id)) return false;
        List<String> a = on.get(p.name());
        return p.suits(t) || a != null && a.contains(t.id);
    }

    public void set(Place p, Track t, boolean play) {
        List<String> o = off.computeIfAbsent(p.name(), k -> new ArrayList<>());
        List<String> a = on.computeIfAbsent(p.name(), k -> new ArrayList<>());
        o.remove(t.id); a.remove(t.id);
        if (play && !p.suits(t)) a.add(t.id);
        if (!play && p.suits(t)) o.add(t.id);
        save();
    }
}
