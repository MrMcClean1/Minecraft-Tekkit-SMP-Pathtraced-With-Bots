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

    /**
     * Swap the model (any Ollama or OpenAI-style server, any model) while the game runs, and save it to the config:
     * the server profile on a dedicated server, the local one otherwise. url and api stay as they were when null.
     */
    public static void use(String model, String url, String api) {
        String cat = onServer() ? "servermodel" : "localmodel";
        if (onServer()) { BotConfig.serverLlmModel = model; if (url != null) BotConfig.serverLlmUrl = url; if (api != null) BotConfig.serverLlmApi = api; }
        else { BotConfig.llmModel = model; if (url != null) BotConfig.llmUrl = url; if (api != null) BotConfig.llmApi = api; }
        if (BotConfig.cfg != null) {
            BotConfig.cfg.get(cat, "model", model).set(model);
            if (url != null) BotConfig.cfg.get(cat, "url", url).set(url);
            if (api != null) BotConfig.cfg.get(cat, "api", api).set(api);
            BotConfig.cfg.save();
        }
        start();
    }

    /**
     * The model off or on while the game runs (/bot model off|on, the bot menu), saved to the config. Off, bots use
     * their scripted chat and fixed priorities, and Ollama is told to unload the model at once, which gives its graphics
     * memory back to the path tracer. On is the config's "auto" (on in single player).
     */
    public static void setOn(boolean on) {
        String was = model(), at = url();
        boolean ollama = !"openai".equalsIgnoreCase(api());
        BotConfig.llmMode = on ? "auto" : "off";
        if (BotConfig.cfg != null) { BotConfig.cfg.get("localmodel", "mode", BotConfig.llmMode).set(BotConfig.llmMode); BotConfig.cfg.save(); }
        if (!on) {
            queue.clear();
            if (ollama) {
                JsonObject req = new JsonObject(); req.addProperty("model", was); req.addProperty("keep_alive", 0);
                Thread t = new Thread(() -> post(at + "/api/generate", req.toString(), 10000), "tekkitbots model unload");
                t.setDaemon(true); t.start();
            }
        }
        start();
    }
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
            // JSON answers (the planner's) come back as they are; chat lines are cleaned for saying
            boolean json = j.system.contains("JSON only");
            String a = json ? (out == null ? null : out.replaceAll("(?s)<think>.*?</think>", "").trim()) : clean(out);
            if (BotConfig.logPrompts) logPrompt(j.system, j.user, out);
            if (a == null || a.isEmpty()) j.onFail.run(); else j.onAnswer.accept(a);
        }
    }

    private static synchronized void logPrompt(String system, String user, String reply) {
        try {
            java.io.File f = new java.io.File("logs/tekkitbots-prompts.log");
            f.getParentFile().mkdirs();
            try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f, true), java.nio.charset.StandardCharsets.UTF_8)) {
                w.write("=== " + new java.util.Date() + " " + model() + "\nSYSTEM: " + system + "\nUSER: " + user + "\nREPLY: " + reply + "\n\n");
            }
        } catch (Exception ignored) {}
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
        // Qwen 3.x: answer straight away. Models that always think (gpt-oss, DeepSeek-R1) ignore that and spend the
        // whole budget thinking, so their answer comes back empty: those get asked again with room to think (below)
        if (system.contains("JSON only")) req.addProperty("format", "json");
        boolean thinks = THINKERS.contains(model());
        if (thinks && model().contains("gpt-oss")) req.addProperty("think", "low"); else req.addProperty("think", thinks);
        if (server) req.addProperty("keep_alive", -1); // Ollama accepts a number or a duration with units.
        else req.addProperty("keep_alive", "30m");
        JsonObject opt = new JsonObject();
        opt.addProperty("num_predict", thinks ? maxTokens * 10 : maxTokens);
        opt.addProperty("temperature", 0.8);
        if (server) {
            opt.addProperty("num_thread", BotConfig.serverLlmThreads);
            opt.addProperty("num_ctx", BotConfig.serverLlmContext);
        }
        req.add("options", opt);
        String r = post(url() + "/api/chat", req.toString(), timeoutMs);
        if (r == null) return null;
        JsonObject m = new JsonParser().parse(r).getAsJsonObject().getAsJsonObject("message");
        String content = m.has("content") ? m.get("content").getAsString() : "";
        if (!thinks && content.trim().isEmpty() && m.has("thinking") && !m.get("thinking").getAsString().isEmpty()) {
            THINKERS.add(model()); // it only thought: from now on this model gets a thinking budget
            return chat(system, user, maxTokens, timeoutMs);
        }
        return content;
    }

    /** Models seen to think whatever they're told (their answers need a thinking budget). */
    private static final java.util.Set<String> THINKERS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Mild swearing: allowed only when the server turns allowProfanity on. */
    private static final java.util.regex.Pattern ROUGH = java.util.regex.Pattern.compile("\\b(shit\\w*|fuck\\w*|bitch\\w*|bastard|asshole|dick|piss\\w*|damn\\w*|crap\\w*|hell)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** Never said, whatever the settings: slurs, sexual words, threats and self-harm talk. */
    private static final java.util.regex.Pattern NEVER = java.util.regex.Pattern.compile("\\b(nigg\\w*|fag\\w*|retard\\w*|tranny\\w*|kike\\w*|spic\\w*|chink\\w*|cunt\\w*|slut\\w*|whore\\w*|rape\\w*|kill yourself|kys|suicide|porn\\w*|sex\\w*|nude\\w*)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Last check on anything a bot says: never the NEVER words; swearing only if the server allows it and nobody
     * near who asked for no swearing (then it's starred out).
     */
    public static String tame(String msg, com.mrmcclean.tekkitbots.Bot b) {
        if (NEVER.matcher(msg).find()) return null;
        if (!ROUGH.matcher(msg).find()) return msg;
        boolean ok = BotConfig.allowProfanity;
        if (ok && b != null && b.entity != null)
            for (net.minecraft.entity.player.EntityPlayer p : b.entity.world.playerEntities)
                if (Talk.noSwearing.contains(p.getUniqueID()) && p.getDistanceSq(b.entity) < 48 * 48) { ok = false; break; }
        return ok ? msg : ROUGH.matcher(msg).replaceAll("***");
    }

    /** May this line be said here? (the swearing rules, a player's "no swearing around me") */
    public static boolean sayable(String s, java.util.UUID near) {
        if (s == null) return false;
        if (NEVER.matcher(s).find()) return false;
        if (!ROUGH.matcher(s).find()) return true;
        if (!BotConfig.allowProfanity || BotConfig.cleanLanguage && !BotConfig.allowProfanity) return false;
        return near == null || !Talk.noSwearing.contains(near);
    }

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
        if (NEVER.matcher(s).find()) return null; // never, whatever the settings
        if (ROUGH.matcher(s).find() && (BotConfig.cleanLanguage && !BotConfig.allowProfanity)) return null; // a scripted line instead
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

    /** Called only from the client vision worker. Only the supported observation fields enter the planner. */
    public static String describeImage(String png) {
        JsonObject request = new JsonObject(), message = new JsonObject(), options = new JsonObject();
        request.addProperty("model", BotConfig.llmModel);
        request.addProperty("stream", false);
        request.addProperty("think", false);
        request.addProperty("format", "json");
        options.addProperty("temperature", 0);
        options.addProperty("num_predict", 90);
        request.add("options", options);
        message.addProperty("role", "user");
        message.addProperty("content", "Inspect this first person Minecraft view. Return JSON only. player and creeper each must be visible, absent, or unknown. direction is the creeper's left, center, right, or unknown. Use unknown when unsure.");
        JsonArray images = new JsonArray(), messages = new JsonArray();
        images.add(png);
        message.add("images", images);
        messages.add(message);
        request.add("messages", messages);
        String endpoint = BotConfig.llmUrl;
        try {
            String host = new URL(endpoint).getHost();
            if (!("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host))) return null;
        } catch (java.net.MalformedURLException e) { return null; }
        String reply = post(endpoint + "/api/chat", request.toString(), BotConfig.llmTimeoutMs, false);
        if (reply == null) return null;
        try {
            JsonObject outer = new JsonParser().parse(reply).getAsJsonObject();
            JsonObject obs = new JsonParser().parse(outer.getAsJsonObject("message").get("content").getAsString()).getAsJsonObject();
            String p = obs.get("player").getAsString(), c = obs.get("creeper").getAsString(), d = obs.get("direction").getAsString();
            if (!p.matches("visible|absent|unknown") || !c.matches("visible|absent|unknown") || !d.matches("left|center|right|unknown")) return null;
            return "player=" + p + ", creeper=" + c + ", direction=" + (c.equals("visible") ? d : "unknown");
        } catch (RuntimeException ignored) { return null; }
    }

    private static String post(String url, String body, int timeout) {
        return post(url, body, timeout, true);
    }

    private static String post(String url, String body, int timeout, boolean followRedirects) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(2000);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(followRedirects);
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
