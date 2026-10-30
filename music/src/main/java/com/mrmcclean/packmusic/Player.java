package com.mrmcclean.packmusic;

import net.minecraft.client.Minecraft;
import net.minecraft.util.SoundCategory;

import java.util.*;

/**
 * Plays the current place's playlist: a track, a gap (minGap to maxGap seconds), the next. Moving somewhere with
 * a different playlist fades to that one's music once the current track ends (or at once if the track doesn't
 * belong there). Pause, play, skip and previous come from the music screen.
 */
public final class Player {
    public static final Player INSTANCE = new Player();

    Track.Sound playing;
    public boolean paused;
    long gapUntil;
    Place place;
    final Deque<Track> history = new ArrayDeque<>();
    private final Random rand = new Random();
    private int order;

    public Track current() { return playing == null ? null : playing.track; }
    public Place place() { return place; }

    void tick(Minecraft mc) {
        if (mc.getSoundHandler() == null) return;
        Place now = Place.now(mc);
        Settings s = Settings.s;
        if (!s.enabled) { stop(mc); return; }
        if (playing != null) playing.vol = s.volume;
        if (now != place) {
            place = now;
            // the track playing doesn't belong here: stop it, start this place's music after a short gap
            if (playing != null && !s.plays(now, playing.track)) { stop(mc); gapUntil = System.currentTimeMillis() + 2000; }
        }
        if (paused) return;
        long t = System.currentTimeMillis();
        if (playing != null) {
            if (mc.getSoundHandler().isSoundPlaying(playing)) return;
            playing = null;
            gapUntil = t + 1000L * (s.minGapSeconds + rand.nextInt(Math.max(1, s.maxGapSeconds - s.minGapSeconds + 1)));
        }
        if (t < gapUntil) return;
        Track next = pick(now);
        if (next != null) play(mc, next);
        else gapUntil = t + 10000;
    }

    Track pick(Place p) {
        List<Track> list = new ArrayList<>();
        for (Track tr : Track.all()) if (Settings.s.plays(p, tr)) list.add(tr);
        if (list.isEmpty()) return null;
        if (!Settings.s.shuffle) return list.get(order++ % list.size());
        // not one of the last few played
        for (int i = 0; i < 6; i++) {
            Track c = list.get(rand.nextInt(list.size()));
            if (!history.contains(c) || list.size() <= history.size()) return c;
        }
        return list.get(rand.nextInt(list.size()));
    }

    public void play(Minecraft mc, Track t) {
        stop(mc);
        paused = false;
        playing = new Track.Sound(t, Settings.s.volume);
        mc.getSoundHandler().playSound(playing);
        history.addFirst(t);
        while (history.size() > 5) history.removeLast();
    }

    public void stop(Minecraft mc) {
        if (playing != null) { mc.getSoundHandler().stopSound(playing); playing = null; }
    }

    public void skip(Minecraft mc) {
        Track next = pick(place != null ? place : Place.now(mc));
        if (next != null) play(mc, next); else stop(mc);
    }

    public void previous(Minecraft mc) {
        if (history.size() >= 2) { history.removeFirst(); Track prev = history.removeFirst(); play(mc, prev); }
    }

    Track pausedTrack;

    /**
     * Pause stops the track and holds it; play starts that track again (Minecraft's sound system drops a source
     * that's paused, so it can't carry on mid-track).
     */
    public void togglePause(Minecraft mc) {
        if (!paused) {
            pausedTrack = current();
            stop(mc);
            paused = true;
        } else {
            paused = false;
            if (pausedTrack != null) play(mc, pausedTrack); else skip(mc);
            pausedTrack = null;
        }
    }

    public static float musicSlider(Minecraft mc) { return mc.gameSettings.getSoundLevel(SoundCategory.MUSIC); }
}
