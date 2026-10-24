package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.google.gson.*;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * An optional language model on this computer (Ollama, or anything with an OpenAI-style chat endpoint such as LM
 * Studio or llama.cpp's server). It only words what bots say and reads requests the scripted parser doesn't
 * understand; it never decides what bots do with the world. Calls run on a background thread and come back on
 * the server thread; if the model is off, missing, slow or busy, the caller's scripted fallback is used.
 */
public final class LocalModel {
    private LocalModel() {}

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "TekkitBots model"); t.setDaemon(true); return t; });
    private static final ArrayDeque<Long> recent = new ArrayDeque<>();
    private static volatile boolean available, checked, pulling;
    public static volatile String status = "off";
    private static int pending;

    /** On for this server? (auto: single player yes, dedicated server no) */
    public static boolean wanted() {
        String m = BotConfig.llmMode;
        if ("off".equalsIgnoreCase(m)) return false;
        if ("on".equalsIgnoreCase(m)) return true;
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        return s != null && !s.isDedicatedServer();
    }

    public static boolean ready() { return wanted() && available; }

    /** Checks the server is there and has the model (and asks Ollama to fetch it if allowed). Off the game thread. */
    public static void start() {
        available = false; checked = false;
        if (!wanted()) { status = "off"; return; }
        status = "checking " + BotConfig.llmUrl;
        POOL.submit(LocalModel::check);
    }

    private static void check() {
        try {
            if ("openai".equalsIgnoreCase(BotConfig.llmApi)) {
                String body = get(BotConfig.llmUrl + "/v1/models", 3000);
                available = body != null;
                status = available ? "using " + BotConfig.llmModel + " at " + BotConfig.llmUrl : "no model server at " + BotConfig.llmUrl;
            } else {
                String tags = get(BotConfig.llmUrl + "/api/tags", 3000);
                if (tags == null) { status = "Ollama isn't running at " + BotConfig.llmUrl + " (bots use scripted chat)"; return; }
                boolean has = false;
                JsonObject o = new JsonParser().parse(tags).getAsJsonObject();
                for (JsonElement m : o.getAsJsonArray("models")) {
                    String n = m.getAsJsonObject().get("name").getAsString();
                    if (n.equals(BotConfig.llmModel) || n.equals(BotConfig.llmModel + ":latest") || n.startsWith(BotConfig.llmModel + ":") && !BotConfig.llmModel.contains(":")) has = true;
                }
                if (!has && BotConfig.llmAutoPull) {
                    pulling = true;
                    status = "downloading " + BotConfig.llmModel + " through Ollama (one time; bots use scripted chat until it's done)";
                    TekkitBots.LOG.info("Asking Ollama to pull {}", BotConfig.llmModel);
                    JsonObject req = new JsonObject();
                    req.addProperty("model", BotConfig.llmModel);
                    req.addProperty("stream", false);
                    String r = post(BotConfig.llmUrl + "/api/pull", req.toString(), 60 * 60 * 1000);
                    pulling = false;
                    has = r != null && r.contains("success");
                }
                available = has;
                status = has ? "using " + BotConfig.llmModel + " through Ollama" : "Ollama is running but doesn't have " + BotConfig.llmModel + " (ollama pull " + BotConfig.llmModel + ")";
                if (has) {
                    // load it now so the first reply isn't slow
                    ask("You are a test.", "Say ok.", 60, r -> {}, () -> {});
                }
            }
        } catch (Throwable e) {
            status = "model check failed: " + e;
        } finally {
            checked = true;
            TekkitBots.LOG.info("Local model: {}", status);
        }
    }

    /**
     * Asks the model; the answer (trimmed) goes to onAnswer on the server thread, or onFail runs (also on the
     * server thread) if it can't answer in time.
     */
    public static void ask(String system, String user, int maxTokens, Consumer<String> onAnswer, Runnable onFail) {
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (!ready() || s == null) { onFail.run(); return; }
        long now = System.currentTimeMillis();
        synchronized (recent) {
            while (!recent.isEmpty() && now - recent.peekFirst() > 60000) recent.pollFirst();
            if (recent.size() >= BotConfig.llmMaxPerMinute || pending > 2) { onFail.run(); return; }
            recent.addLast(now);
            pending++;
        }
        Future<String> f = POOL.submit(() -> chat(system, user, maxTokens));
        Thread waiter = new Thread(() -> {
            String out = null;
            try { out = f.get(BotConfig.llmTimeoutMs, TimeUnit.MILLISECONDS); }
            catch (Throwable e) { f.cancel(true); }
            synchronized (recent) { pending--; }
            final String answer = clean(out);
            s.addScheduledTask(() -> { if (answer == null || answer.isEmpty()) onFail.run(); else onAnswer.accept(answer); });
        }, "TekkitBots model wait");
        waiter.setDaemon(true);
        waiter.start();
    }

    static String chat(String system, String user, int maxTokens) throws Exception {
        JsonArray msgs = new JsonArray();
        JsonObject sys = new JsonObject(); sys.addProperty("role", "system"); sys.addProperty("content", system); msgs.add(sys);
        JsonObject usr = new JsonObject(); usr.addProperty("role", "user"); usr.addProperty("content", user); msgs.add(usr);
        JsonObject req = new JsonObject();
        req.addProperty("model", BotConfig.llmModel);
        req.add("messages", msgs);
        req.addProperty("stream", false);
        if ("openai".equalsIgnoreCase(BotConfig.llmApi)) {
            req.addProperty("max_tokens", maxTokens);
            req.addProperty("temperature", 0.8);
            String r = post(BotConfig.llmUrl + "/v1/chat/completions", req.toString(), BotConfig.llmTimeoutMs);
            if (r == null) return null;
            JsonObject o = new JsonParser().parse(r).getAsJsonObject();
            return o.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
        }
        req.addProperty("think", false); // Qwen 3.x: answer straight away
        req.addProperty("keep_alive", "30m");
        JsonObject opt = new JsonObject();
        opt.addProperty("num_predict", maxTokens);
        opt.addProperty("temperature", 0.8);
        req.add("options", opt);
        String r = post(BotConfig.llmUrl + "/api/chat", req.toString(), BotConfig.llmTimeoutMs);
        if (r == null) return null;
        JsonObject o = new JsonParser().parse(r).getAsJsonObject();
        return o.getAsJsonObject("message").get("content").getAsString();
    }

    /** One line of chat: no thinking tags, quotes, markdown, or a name in front. */
    public static String clean(String s) {
        if (s == null) return null;
        s = s.replaceAll("(?s)<think>.*?</think>", "").trim();
        s = s.replace("*", "").replace("\"", "").trim();
        // Minecraft's font has no emoji: keep letters, digits, punctuation and spaces
        StringBuilder out = new StringBuilder();
        s.codePoints().forEach(cp -> {
            if (cp == '\n' || cp >= 32 && cp < 0x2000 || cp >= 0x2010 && cp <= 0x2027) out.appendCodePoint(cp);
        });
        return out.toString().replaceAll(" {2,}", " ").trim();
    }

    private static String get(String url, int timeout) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(Math.min(timeout, 2000));
            c.setReadTimeout(timeout);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) { return read(in); }
        } catch (Throwable e) { return null; }
    }

    private static String post(String url, String body, int timeout) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(2000);
            c.setReadTimeout(timeout);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) { return read(in); }
        } catch (Throwable e) { return null; }
    }

    private static String read(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    public static boolean checked() { return checked; }
    public static boolean pulling() { return pulling; }
}
