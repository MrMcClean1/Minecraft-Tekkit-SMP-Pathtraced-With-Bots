package com.mrmcclean.tekkitbots.voice;

import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.TekkitBots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.RayTraceResult;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Voice chat in the game (optional, BotConfig.voiceChat, read at start-up): hold the voice key (V) and speak; when
 * it's let go the words go into chat to the bot you look at ("Ash, follow me"), as if typed. Bots' chat lines that
 * reach you are spoken, each bot with its own voice, at the game's volume. Silent while a bot test runs. The speech
 * engines are in Voice (this PC only).
 */
public final class VoiceClient {
    private VoiceClient() {}

    static KeyBinding key;
    static final VoiceClient INSTANCE = new VoiceClient();
    static final ExecutorService HEAR = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Bot voice in"); t.setDaemon(true); return t; });
    static final ExecutorService SPEAK = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Bot voice out"); t.setDaemon(true); return t; });

    static volatile boolean recording;
    static volatile String target;
    static Thread recorder;
    static int clip;

    public static void install() {
        int code = Keyboard.getKeyIndex(BotConfig.voiceKey.trim().toUpperCase(Locale.ROOT));
        key = new KeyBinding("Talk to a bot (hold)", code == Keyboard.KEY_NONE ? Keyboard.KEY_V : code, "Tekkit Bots");
        ClientRegistry.registerKeyBinding(key);
        MinecraftForge.EVENT_BUS.register(INSTANCE);
        TekkitBots.LOG.info("Voice chat on: {}", Voice.describe(Minecraft.getMinecraft().gameDir));
    }

    static boolean testing() { return com.mrmcclean.tekkitbots.test.BotTest.running(); }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null) return;
        boolean down = key.isKeyDown() && mc.currentScreen == null && !testing();
        if (down && !recording) start(mc);
        else if (!down && recording) stop(mc);
    }

    /** The bot under the crosshair, or the one nearest to it within 32 blocks; null for none. */
    static String lookedAt(Minecraft mc) {
        Set<String> bots = botNames();
        RayTraceResult r = mc.objectMouseOver;
        if (r != null && r.typeOfHit == RayTraceResult.Type.ENTITY && r.entityHit != null && bots.contains(r.entityHit.getName().toLowerCase(Locale.ROOT))) return r.entityHit.getName();
        Entity best = null; double bd = 0.97;
        for (EntityPlayer p : mc.world.playerEntities) {
            if (p == mc.player || p.getDistance(mc.player) > 32 || !bots.contains(p.getName().toLowerCase(Locale.ROOT))) continue;
            double d = p.getPositionEyes(1).subtract(mc.player.getPositionEyes(1)).normalize().dotProduct(mc.player.getLook(1));
            if (d > bd) { bd = d; best = p; }
        }
        return best == null ? null : best.getName();
    }

    /** Bots' names, lower case: the ones running here (single player) and the config's list (a server's bots). */
    static Set<String> botNames() {
        Set<String> s = new HashSet<>();
        try { for (com.mrmcclean.tekkitbots.Bot b : BotManager.INSTANCE.all()) s.add(b.name.toLowerCase(Locale.ROOT)); } catch (Throwable ignored) {}
        for (String n : BotConfig.names) s.add(n.toLowerCase(Locale.ROOT));
        return s;
    }

    static void start(Minecraft mc) {
        target = lookedAt(mc);
        try {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, Voice.MIC);
            TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info);
            line.open(Voice.MIC);
            line.start();
            recording = true;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            recorder = new Thread(() -> {
                byte[] buf = new byte[3200];
                while (recording && pcm.size() < 16000 * 2 * 30) { int n = line.read(buf, 0, buf.length); if (n > 0) pcm.write(buf, 0, n); }
                line.stop(); line.close();
                byte[] audio = pcm.toByteArray();
                if (audio.length < 16000 * 2 / 3) return; // under a third of a second: a tap, not speech
                HEAR.submit(() -> hear(audio));
            }, "Bot voice mic");
            recorder.setDaemon(true);
            recorder.start();
            mc.ingameGUI.setOverlayMessage("Listening" + (target != null ? " (to " + target + ")" : "") + "...", false);
        } catch (Throwable t) {
            recording = false;
            mc.ingameGUI.setOverlayMessage("No microphone found for voice chat", false);
            TekkitBots.LOG.warn("Voice chat: no microphone ({})", t.toString());
        }
    }

    static void stop(Minecraft mc) { recording = false; mc.ingameGUI.setOverlayMessage("", false); }

    static void hear(byte[] audio) {
        Minecraft mc = Minecraft.getMinecraft();
        try {
            File d = Voice.dir(mc.gameDir), wav = new File(d, "heard.wav");
            Voice.writeWav(audio, wav);
            String text = Voice.transcribe(mc.gameDir, wav);
            String to = target;
            mc.addScheduledTask(() -> {
                if (mc.player == null) return;
                if (text.isEmpty()) { mc.ingameGUI.setOverlayMessage("Didn't catch that", false); return; }
                mc.player.sendChatMessage(to != null ? to + ", " + text : text);
            });
        } catch (Throwable t) { TekkitBots.LOG.warn("Voice chat: couldn't hear that", t); }
    }

    @SubscribeEvent
    public void chat(ClientChatReceivedEvent e) {
        if (testing()) return;
        String[] line = Voice.botLine(e.getMessage().getUnformattedText(), botNames());
        if (line == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        float volume = mc.gameSettings.getSoundLevel(SoundCategory.MASTER) * mc.gameSettings.getSoundLevel(SoundCategory.PLAYERS);
        if (volume <= 0.01f) return;
        String text = Voice.speakable(line[1]), who = line[0];
        File out = new File(Voice.dir(mc.gameDir), "said-" + (clip++ % 4) + ".wav");
        SPEAK.submit(() -> { if (Voice.synthesize(mc.gameDir, text, who, out)) Voice.play(out, volume); });
    }
}
