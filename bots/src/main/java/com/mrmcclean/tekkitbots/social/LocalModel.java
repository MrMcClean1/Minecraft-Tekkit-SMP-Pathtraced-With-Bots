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
import java.util.concurrent.PriorityBlockingQueue;
import java.util.function.Consumer;

/**
 * An optional language model on this computer (Ollama, or anything with an OpenAI-style chat endpoint such as LM
 * Studio or llama.cpp's server). It only words what bots say and reads requests the scripted parser doesn't
 * understand; it never decides what bots do with the world. Calls run on a background thread and come back on
 * the server thread; if the model is off, missing, slow or busy, the caller's scripted fallback is used.
 */
public final class LocalModel {
    private LocalModel() {}

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "TekkitBots model check"); t.setDaemon(true); return t; });
    private static final ArrayDeque<Long> recent = new ArrayDeque<>();
    private static final java.util.Map<java.util.UUID, ArrayDeque<Long>> recentBy = new java.util.HashMap<>();
    private static volatile boolean available, checked, pulling;
    public static volatile String status = "off";

    /** One question waiting for the model. Higher priority first (a player talking to a bot beats bots chatting). */
    private static final class Job implements Comparable<Job> {
        final int priority; final long seq, deadline; final String system, user; final int maxTokens;
        final Consumer<String> onAnswer; final Runnable onFail;
        Job(int priority, long seq, long deadline, String system, String user, int maxTokens, Consumer<String> onAnswer, Runnable onFail) {
            this.priority = priority; this.seq = seq; this.deadline = deadline; this.system = system; this.user = user; this.maxTokens = maxTokens; this.onAnswer = onAnswer; this.onFail = onFail;
        }
        @Override public int compareTo(Job o) { return priority != o.priority ? Integer.compare(o.priority, priority) : Long.compare(seq, o.seq); }
    }
    private static final PriorityBlockingQueue<Job> queue = new PriorityBlockingQueue<>();
    private static long seq;
    private static volatile boolean busy;
    private static Thread worker;

    /** A dedicated server (the "servermodel" settings) rather than single player (the "localmodel" ones)? */
    public static boolean onServer() {
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        return s != null && s.isDedicatedServer();
    }
    public static String url() { return onServer() ? BotConfig.serverLlmUrl : BotConfig.llmUrl; }
    public static String model() { return onServer() ? BotConfig.serverLlmModel : BotConfig.llmModel; }
    public static String api() { return onServer() ? BotConfig.serverLlmApi : BotConfig.llmApi; }
    static int timeout() { return onServer() ? BotConfig.serverLlmTimeoutMs : BotConfig.llmTimeoutMs; }
    static int perMinute() { return onServer() ? BotConfig.serverLlmMaxPerMinute : BotConfig.llmMaxPerMinute; }
    static int maxQueue() { return onServer() ? BotConfig.serverLlmQueue : 3; }

    /** On for this server? Single player: the localmodel mode (auto = on). Dedicated server: servermodel enabled. */
    public static boolean wanted() {
        if ("off".equalsIgnoreCase(BotConfig.llmMode)) return false;
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (s == null) return false;
        if (s.isDedicatedServer()) return BotConfig.serverLlm || "on".equalsIgnoreCase(BotConfig.llmMode);
        return true;
    }

    public static boolean ready() { return wanted() && available; }

    /** Requests waiting (and the one being answered). */
    public static int waiting() { return queue.size() + (busy ? 1 : 0); }

    /** Checks the server is there and has the model (and asks Ollama to fetch it if allowed). Off the game thread. */
    public static void start() {
        available = false; checked = false;
        if (!wanted()) { status = "off"; return; }
        status = "checking " + url();
        POOL.submit(LocalModel::check);
        synchronized (LocalModel.class) {
            if (worker == null) {
                worker = new Thread(LocalModel::work, "TekkitBots model");
                worker.setDaemon(true);
                worker.start();
            }
        }
    }

    private static void check() {
        String url = url(), model = model();
        try {
            if ("openai".equalsIgnoreCase(api())) {
                String body = get(url + "/v1/models", 3000);
                available = body != null;
                status = available ? "using " + model + " at " + url : "no model server at " + url;
            } else {
                String tags = get(url + "/api/tags", 3000);
                if (tags == null) { status = "Ollama isn't running at " + url + " (bots use scripted chat)"; return; }
                boolean has = false;
                JsonObject o = new JsonParser().parse(tags).getAsJsonObject();
                for (JsonElement m : o.getAsJsonArray("models")) {
                    String n = m.getAsJsonObject().get("name").getAsString();
                    if (n.equals(model) || n.equals(model + ":latest") || n.startsWith(model + ":") && !model.contains(":")) has = true;
                }
                if (!has && BotConfig.llmAutoPull) {
                    pulling = true;
                    status = "downloading " + model + " through Ollama (one time; bots use scripted chat until it's done)";
                    TekkitBots.LOG.info("Asking Ollama to pull {}", model);
                    JsonObject req = new JsonObject();
                    req.addProperty("model", model);
                    req.addProperty("stream", false);
                    String r = post(url + "/api/pull", req.toString(), 60 * 60 * 1000);
                    pulling = false;
                    has = r != null && r.contains("success");
                }
                available = has;
                status = has ? "using " + model + " through Ollama" + (onServer() ? " (server profile)" : "") : "Ollama is running but doesn't have " + model + " (ollama pull " + model + ")";
            }
            if (available) {
                // load it now so the first reply isn't slow
                try { chat(SYSTEM_WARMUP, "Say ok.", 4, timeout() * 4); } catch (Throwable ignored) {}
            }
        } catch (Throwable e) {
            status = "model check failed: " + e;
        } finally {
            checked = true;
            TekkitBots.LOG.info("Local model: {}", status);
        }
    }
    private static final String SYSTEM_WARMUP = "You are a test.";

    public static void ask(String system, String user, int maxTokens, Consumer<String> onAnswer, Runnable onFail) {
        ask(system, user, maxTokens, 1, null, onAnswer, onFail);
    }

    /**
     * Asks the model; the answer (cleaned) goes to onAnswer on the server thread, or onFail runs (also on the server
     * thread) when it's off, busy, over its limits, or too slow. who: the player this is for (fair shares on servers).
     */
    public static void ask(String system, String user, int maxTokens, int priority, java.util.UUID who, Consumer<String> onAnswer, Runnable onFail) {
        net.minecraft.server.MinecraftServer s = BotManager.INSTANCE.server();
        if (!ready() || s == null) { onFail.run(); return; }
        long now = System.currentTimeMillis();
        synchronized (recent) {
            while (!recent.isEmpty() && now - recent.peekFirst() > 60000) recent.pollFirst();
            if (recent.size() >= perMinute()) { onFail.run(); return; }
            if (who != null && onServer()) {
                ArrayDeque<Long> mine = recentBy.computeIfAbsent(who, k -> new ArrayDeque<>());
                while (!mine.isEmpty() && now - mine.peekFirst() > 60000) mine.pollFirst();
                if (mine.size() >= BotConfig.serverLlmPerPlayerPerMinute) { onFail.run(); return; }
                mine.addLast(now);
            }
            if (queue.size() >= maxQueue()) {
                // full: a more important question pushes out the least important one waiting
                Job worst = null;
                for (Job j : queue) if (worst == null || j.compareTo(worst) > 0) worst = j;
                if (worst == null || worst.priority >= priority || !queue.remove(worst)) { onFail.run(); return; }
                s.addScheduledTask(worst.onFail);
            }
            recent.addLast(now);
        }
        Consumer<String> back = a -> s.addScheduledTask(() -> onAnswer.accept(a));
        Runnable fail = () -> s.addScheduledTask(onFail);
        queue.add(new Job(priority, seq++, now + timeout(), system, user, maxTokens, back, fail));
    }

    private static void work() {
        while (true) {
            Job j;
            try { j = queue.take(); } catch (InterruptedException e) { return; }
            long left = j.deadline - System.currentTimeMillis();
            if (left < 500) { j.onFail.run(); continue; }
            busy = true;
            String out = null;
            try { out = chat(j.system, j.user, j.maxTokens, (int) left); } catch (Throwable ignored) {}
            busy = false;
            String a = clean(out);
            if (a == null || a.isEmpty()) j.onFail.run(); else j.onAnswer.accept(a);
        }
    }

    static String chat(String system, String user, int maxTokens) throws Exception { return chat(system, user, maxTokens, timeout()); }

    static String chat(String system, String user, int maxTokens, int timeoutMs) throws Exception {
        JsonArray msgs = new JsonArray();
        JsonObject sys = new JsonObject(); sys.addProperty("role", "system"); sys.addProperty("content", system); msgs.add(sys);
        JsonObject usr = new JsonObject(); usr.addProperty("role", "user"); usr.addProperty("content", user); msgs.add(usr);
        JsonObject req = new JsonObject();
        req.addProperty("model", model());
        req.add("messages", msgs);
        req.addProperty("stream", false);
        boolean server = onServer();
        if ("openai".equalsIgnoreCase(api())) {
            req.addProperty("max_tokens", maxTokens);
            req.addProperty("temperature", 0.8);
            if (server) req.addProperty("cache_prompt", true); // llama.cpp: reuse the shared system prompt
            String r = post(url() + "/v1/chat/completions", req.toString(), timeoutMs);
            if (r == null) return null;
            JsonObject o = new JsonParser().parse(r).getAsJsonObject();
            return o.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
        }
        req.addProperty("think", false); // Qwen 3.x: answer straight away
        req.addProperty("keep_alive", server ? "-1" : "30m"); // a server keeps it loaded for good
        JsonObject opt = new JsonObject();
        opt.addProperty("num_predict", maxTokens);
        opt.addProperty("temperature", 0.8);
        if (server) {
            opt.addProperty("num_thread", BotConfig.serverLlmThreads);
            opt.addProperty("num_ctx", BotConfig.serverLlmContext);
        }
        req.add("options", opt);
        String r = post(url() + "/api/chat", req.toString(), timeoutMs);
        if (r == null) return null;
        JsonObject o = new JsonParser().parse(r).getAsJsonObject();
        return o.getAsJsonObject("message").get("content").getAsString();
    }

    private static final java.util.regex.Pattern ROUGH = java.util.regex.Pattern.compile("\\b(shit\\w*|fuck\\w*|bitch\\w*|bastard|asshole|dick|cunt|piss\\w*|slut|whore|retard\\w*|nigg\\w*|fag\\w*)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** A model of a few billion parameters or less (the Pi's): it words chat, but facts are said plainly. */
    public static boolean small() {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)b").matcher(model().toLowerCase(java.util.Locale.ROOT));
        while (m.find()) { try { return Double.parseDouble(m.group(1)) <= 4.5; } catch (NumberFormatException ignored) {} }
        return false;
    }

    /** Should the model word answers built from game facts (recipes, quests)? auto: only models bigger than about 4B. */
    public static boolean wordsFacts() {
        String v = BotConfig.modelWordsFacts;
        if ("on".equalsIgnoreCase(v)) return true;
        if ("off".equalsIgnoreCase(v)) return false;
        return !small();
    }

    /** One line of chat: no thinking tags, quotes, markdown, or a name in front. Null if it's unfit to say. */
    public static String clean(String s) {
        if (s == null) return null;
        if (BotConfig.cleanLanguage && ROUGH.matcher(s).find()) return null; // a scripted line instead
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
