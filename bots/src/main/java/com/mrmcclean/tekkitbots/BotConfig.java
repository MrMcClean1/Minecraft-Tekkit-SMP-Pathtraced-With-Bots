package com.mrmcclean.tekkitbots;

import net.minecraftforge.common.config.Configuration;

import java.io.File;

/**
 * config/tekkitbots.cfg. Defaults suit single player on a PC; the "scaling" section is what a server (or a
 * Raspberry Pi) turns down: how many bots, how often they think, how far they look, how many chunks each keeps loaded.
 */
public final class BotConfig {
    private BotConfig() {}

    public static Configuration cfg;

    // general
    public static boolean enabled = true;
    public static int autoSpawn = 3;            // bots that join a world on their own (single player and servers)
    public static int maxBots = 8;
    public static String[] names = {"Ash", "Bea", "Cody", "Dana", "Eli", "Fern", "Gus", "Hana", "Ivo", "June", "Kip", "Lena"};
    public static boolean announceJoin = true;

    // scaling
    public static int thinkInterval = 5;        // ticks between a bot's decisions (its moves still run every tick)
    public static int tickBudgetMicros = 4000;  // all bots' thinking per server tick; the rest waits for the next tick
    public static int pathNodes = 6000;         // most nodes one path search may look at
    public static int scanRadius = 16;          // blocks around a bot it looks at for ores, trees and the like
    public static int scanInterval = 40;
    public static int chunkRadius = 2;          // chunks each bot keeps loaded around itself (0: load like a real player)
    public static boolean idleWhenAlone = false; // bots with no real player in their dimension wait (servers)

    // behaviour
    public static java.util.List<String> visionBots = java.util.Collections.emptyList();
    public static int sightMemoryTicks = 20;
    public static boolean fairVision = true;    // bots only "see" ores that touch air (no x-ray)
    public static boolean allowBreak = true;
    public static boolean allowPlace = true;
    public static boolean sounds = true;        // bots make a player's sounds (steps, blocks, getting hurt)
    public static boolean useContainers = true;
    public static boolean pvp = false;          // bots may fight players of enemy factions
    public static String pvpMode = "off";       // off (default), bots (Bot vs Bot), all (Bot vs Bot vs Player FFA)
    public static boolean selfDefense = true;   // bots hit back at a player who attacks them (needs pvp for players)
    public static boolean skipNightWithoutBots = true; // the night passes when every real player sleeps
    public static boolean shareQuestsInTeam = true;

    // chat
    public static int hearingRadius = 32;       // bots hear chat this close (and anything with their name in it)
    public static boolean proximityChat = false; // real players' chat only reaches players this close too (servers)
    public static int proximityRadius = 64;
    public static int chattiness = 50;          // 0 quiet, 100 talks a lot
    public static boolean botProximity = true;  // what a bot says only reaches players and bots within botChatRadius
    public static int botChatRadius = 48;
    public static boolean botsTalkToBots = true; // bots hear each other: questions, requests and orders between them

    // optional local language model (chat wording only; everything else stays scripted)
    public static String llmMode = "auto";       // auto: on in single player, off on a dedicated server; on; off
    public static boolean llmAutoPull = true;    // ask Ollama to download the model if it's missing
    public static String llmApi = envStr("BOT_MODEL_API", "ollama");     // "ollama" (/api/chat) or "openai" (LM Studio, llama.cpp server: /v1/chat/completions)
    public static String llmUrl = envUrl("BOT_MODEL_URL", envUrl("OLLAMA_HOST", "http://localhost:11434"));
    public static String llmModel = envStr("BOT_MODEL", "qwen3.5:4b");
    public static int llmTimeoutMs = 8000;
    public static int llmMaxPerMinute = 20;
    public static boolean pureAiMode = false;
    public static boolean selectiveMicroAi = true;
    public static double microAiCombatRange = 8.0;
    public static double microAiRangedRange = 16.0;
    public static double microAiBossRange = 32.0;
    public static double microAiLongRange = 64.0;
    public static boolean allowNonOpSpectate = false;
    public static String pureAiModel = envStr("BOT_PURE_AI_MODEL", "minecraft-qwen:0.8b");
    public static int pureAiIntervalTicks = 12;

    // dimensions
    public static boolean allowNether = true, allowEnd = true, allowAether = true, allowTwilightForest = true, allowOtherDimensions = true;
    public static boolean travelOnOwn = true;     // go to other dimensions by themselves (quests, materials)
    public static boolean buildPortals = true;
    public static boolean recoverDeaths = true;
    public static boolean keepMachinesLoaded = true;   // BuildCraft pumps, quarries... keep their chunks loaded
    public static String[] loadedMachines = {};
    public static boolean loadBuildCraft = true, loadIC2 = true, loadForestry = true;
    public static int machineChunkRadius = 0;
    public static int maxLoadedMachines = 64;
    public static int maxLoadedChunks = 96;
    public static boolean showOnMap = true;          // bots as waypoints on VoxelMap's map (M) and minimap
    public static boolean useDistantHorizons = true; // read Distant Horizons' far terrain to plan exploring and long trips
    public static boolean modelPlanning = true;     // the model picks what to do next (single player / PC model)
    public static boolean serverModelPlanning = true; // ...and on a dedicated server (low priority in the queue)
    public static int planSeconds = 30;
    public static boolean learnPlayers = true;      // learn each player's shorthand from rephrasings and corrections
    public static int maxLessons = 30;
    public static boolean houseBed = true, houseChest = true, houseFurnace = true; // what a bot puts in its home (as the Classic bots' house.* options)
    public static boolean playerAutoCraft = true;  // /craft: players craft with the parts made first    // go back for its things after dying
    public static boolean autoUnstuck = true;      // notice when it hasn't moved and get itself out
    public static boolean unstuckTeleport = true;  // last resort: move to the nearest safe spot    // build and light portals when there isn't one
    public static boolean returnHome = true;      // head back to the Overworld when done somewhere else

    // bosses
    public static String bossMode = "group";      // never, group, solo
    public static int bossGroupSize = 2;          // fighters needed for "group" (counting the bot)
    public static int bossMinArmour = 12;         // armour points before a bot takes on a boss
    public static float bossRetreatHealth = 8;    // falls back below this, eats, and goes again

    // machines
    public static boolean useMachines = true;     // IC2 macerator, extractor, compressor... for recipes that need them
    public static boolean powerMachines = true;   // put a generator next to a machine and fuel it

    // the model on a dedicated server (a Raspberry Pi, say)
    public static boolean serverLlm = false;
    public static String serverLlmApi = envStr("BOT_SERVER_MODEL_API", "ollama");
    public static String serverLlmUrl = envUrl("BOT_SERVER_MODEL_URL", envUrl("OLLAMA_HOST", "http://localhost:11434"));
    public static String serverLlmModel = envStr("BOT_SERVER_MODEL", "granite4.2:3b");

    private static String envStr(String key, String def) {
        String v = System.getProperty(key);
        if (v == null || v.trim().isEmpty()) v = System.getenv(key);
        return (v != null && !v.trim().isEmpty()) ? v.trim() : def;
    }

    private static String envUrl(String key, String def) {
        String v = envStr(key, "");
        if (v.isEmpty()) return def;
        return (v.startsWith("http://") || v.startsWith("https://")) ? v : ("http://" + v);
    }
    public static int serverLlmTimeoutMs = 45000;
    public static int serverLlmMaxPerMinute = 8;
    public static int serverLlmPerPlayerPerMinute = 3;
    public static int serverLlmQueue = 4;
    public static int serverLlmThreads = 4;
    public static int serverLlmContext = 1024;
    public static boolean serverLlmThinkingNotice = true;
    public static boolean serverLlmBotToBot = false; // bots asking bots through the model (more load)
    public static boolean serverLlmEvents = false;   // bots put what happens to them in their own words (more load)
    // what the model gets to work with
    public static String modelWordsFacts = "auto"; // the model words recipe and quest answers (auto: models over ~4B)
    public static boolean cleanLanguage = true;
    public static boolean allowProfanity = false;  // bots may swear mildly (slurs and the like are never allowed)
    public static boolean smallTalk = false;       // bots chat casually now and then
    public static int smallTalkMinutes = 6;
    public static boolean logPrompts = false;      // every prompt and reply to logs/tekkitbots-prompts.log    // a model line with swearing or slurs is replaced by a scripted one
    public static boolean modelMemory = true;        // the last lines with each player, and what it remembers of them
    public static int modelMemoryLines = 8;
    public static boolean modelEvents = true;        // bots react to what happens in their own words
    public static int modelEventMinutes = 4;         // at most once this often, per bot

    // protection
    public static boolean protectClaims = true;
    public static boolean protectPlayerBuilds = true; // bots never break or take from what someone else placed
    public static boolean learnChores = true;          // offer to keep a stack ready of what a player keeps asking for
    public static boolean allowGrief = false;          // true: nothing outside claims is protected (bots and players)
    public static boolean playerGriefProtection = false; // true: players can't break blocks a non-teammate placed, even outside claims
    public static String othersChests = "team", othersMachines = "team"; // never | team | anyone: bots using chests and machines other players placed
    public static int rollbackEntries = 50000;
    public static int claimsPerMember = 16;

    // optional features, each off until switched on (config, /bot <feature> on, or the bot menu)
    public static boolean progressionGuide = true;
    public static boolean nametags = true;
    /** The player takes no harm of any kind (off by default, for testing): in single player (and a LAN game's host) you, on a dedicated server the names in invulnerablePlayers. /bot invulnerable on to turn it on. */
    public static boolean invulnerable = false;
    public static String invulnerablePlayers = "";
    public static String botChat = "replies";       // replies (default): only when spoken to or about your order; all: updates and small talk too; off: silent (/bot chat)          // names over the bots (they're players: the game's own tags); /bot nametags off // bots follow the quest book and say what to do next ("what next?", /bot next)
    public static boolean towns = false;           // bots with jobs grow a village (off by default so bots act as independent players; /bot town on or /bot town start to form a town)
    public static int townDaysPerHouse = 1;        // in-game days between new plots
    public static boolean timber = true;           // bots fell whole verified trees when Timber/TreeCapitator is enabled (/bot timber off to disable)
    public static boolean progressRun = false;     // one bot plays the quest book on its own and logs a speedrun
    public static boolean machineDoctor = false;   // "why isn't my machine working?": a bot checks the machine you look at
    public static boolean voiceChat = false;       // talk to the bot you look at (speech in, a voice out)
    public static String voiceStt = "auto", voiceWhisper = "whisper-cli.exe", voiceWhisperModel = "ggml-base.en.bin";
    public static String voiceTts = "auto", voicePiper = "piper.exe", voiceTtsModel = "en_US-libritts_r-medium.onnx";
    public static int voicePiperSpeakers = 1;
    public static String voiceKey = "V";

    /** Whether invulnerable covers this player: never a bot; in single player (or a LAN game) its host; on a dedicated server the names listed. */
    public static boolean invulnerableFor(net.minecraft.entity.player.EntityPlayerMP p) {
        if (!invulnerable || p == null || BotManager.INSTANCE.isBot(p)) return false;
        net.minecraft.server.MinecraftServer s = p.getServer();
        if (s == null) return false;
        if (!s.isDedicatedServer()) return p.getName().equals(s.getServerOwner());
        for (String n : invulnerablePlayers.split(",")) if (n.trim().equalsIgnoreCase(p.getName())) return true;
        return false;
    }

    /** Saves a feature switch to the config file (the /bot command and the bot menu use it). */
    public static void setFeature(String key, boolean on) {
        switch (key) {
            case "towns": towns = on; break;
            case "timber": timber = on; break;
            case "progressionGuide": progressionGuide = on; break;
            case "nametags": nametags = on; break;
            case "invulnerable": invulnerable = on; break;
            case "progressRun": progressRun = on; break;
            case "machineDoctor": machineDoctor = on; break;
            case "voiceChat": voiceChat = on; break;
            default: return;
        }
        if (cfg != null) { cfg.get("features", key, on).set(on); cfg.save(); }
    }

    /** /bot chat all|replies|off, saved. */
    public static void setChat(String level) {
        botChat = level;
        if (cfg != null) { cfg.get("features", "botChat", level).set(level); cfg.save(); }
    }

    /** /bot pvp off|bots|all, saved. */
    public static void setPvpMode(String mode) {
        String m = "bots".equalsIgnoreCase(mode) ? "bots" : "all".equalsIgnoreCase(mode) ? "all" : "off";
        pvpMode = m;
        pvp = !"off".equals(m);
        if (cfg != null) {
            cfg.get("behaviour", "pvpMode", m).set(m);
            cfg.get("behaviour", "pvp", pvp).set(pvp);
            cfg.save();
        }
    }

    public static void load(File file) {
        cfg = new Configuration(file);
        cfg.load();
        String g = "general", s = "scaling", b = "behaviour", c = "chat", p = "protection";
        enabled = cfg.getBoolean("enabled", g, enabled, "Bots at all.");
        autoSpawn = cfg.getInt("autoSpawn", g, autoSpawn, 0, 64, "Bots that join each world by themselves.");
        maxBots = cfg.getInt("maxBots", g, maxBots, 0, 64, "Most bots at once (/bot spawn stops there).");
        names = cfg.getStringList("names", g, names, "Names new bots take, in order.");
        announceJoin = cfg.getBoolean("announceJoin", g, announceJoin, "Bots say hello when they join.");

        thinkInterval = cfg.getInt("thinkInterval", s, thinkInterval, 1, 100, "Ticks between a bot's decisions.");
        tickBudgetMicros = cfg.getInt("tickBudgetMicros", s, tickBudgetMicros, 200, 50000, "Microseconds of bot thinking per server tick (all bots).");
        pathNodes = cfg.getInt("pathNodes", s, pathNodes, 200, 100000, "Most blocks one path search looks at.");
        scanRadius = cfg.getInt("scanRadius", s, scanRadius, 4, 48, "How far bots look around (blocks).");
        scanInterval = cfg.getInt("scanInterval", s, scanInterval, 5, 400, "Ticks between looks around.");
        chunkRadius = cfg.getInt("chunkRadius", s, chunkRadius, 0, 8, "Chunks loaded around each bot; 0 = like a real player (the whole view distance).");
        idleWhenAlone = cfg.getBoolean("idleWhenAlone", s, idleWhenAlone, "Bots wait while no real player is in their dimension.");

        visionBots = java.util.Arrays.asList(cfg.getStringList("visionBots", b, new String[0], "Bot names for optional integrated-client Ollama image observations."));
        sightMemoryTicks = cfg.getInt("sightMemoryTicks", b, 20, 0, 60, "Ticks to remember a last-seen creeper direction or follow target location.");
        fairVision = cfg.getBoolean("fairVision", b, fairVision, "Bots only notice ores and blocks that touch air.");
        allowBreak = cfg.getBoolean("allowBreak", b, allowBreak, "Bots may break blocks.");
        allowPlace = cfg.getBoolean("allowPlace", b, allowPlace, "Bots may place blocks.");
        sounds = cfg.getBoolean("sounds", b, sounds, "Bots make the sounds a player makes: footsteps, placing blocks, getting hurt (false: silent bots).");
        useContainers = cfg.getBoolean("useContainers", b, useContainers, "Bots may use chests, furnaces and machines.");
        pvp = cfg.getBoolean("pvp", b, pvp, "Bots may fight players of enemy factions.");
        pvpMode = cfg.getString("pvpMode", b, pvpMode, "Optional PvP mode: off (default, peaceful), bots (Bot vs Bot), all (Bot vs Bot vs Player FFA).", new String[]{"off", "bots", "all"});
        if (!"off".equals(pvpMode)) pvp = true;
        selfDefense = cfg.getBoolean("selfDefense", b, selfDefense, "Bots hit back at players who attack them (only with pvp on).");
        skipNightWithoutBots = cfg.getBoolean("skipNightWithoutBots", b, skipNightWithoutBots, "Night passes once every real player sleeps.");
        shareQuestsInTeam = cfg.getBoolean("shareQuestsInTeam", b, shareQuestsInTeam, "A quest done by one member counts for the whole faction.");

        hearingRadius = cfg.getInt("hearingRadius", c, hearingRadius, 4, 1000, "Bots hear chat this close (and anything that names them).");
        proximityChat = cfg.getBoolean("proximityChat", c, proximityChat, "Players' chat only reaches players within proximityRadius.");
        proximityRadius = cfg.getInt("proximityRadius", c, proximityRadius, 8, 10000, "Proximity chat range in blocks.");
        chattiness = cfg.getInt("chattiness", c, chattiness, 0, 100, "How much bots talk.");
        botProximity = cfg.getBoolean("botProximity", c, botProximity, "Proximity chat for bots: what they say only reaches players and bots within botChatRadius.");
        botChatRadius = cfg.getInt("botChatRadius", c, botChatRadius, 4, 10000, "How far a bot's voice carries (blocks).");
        botsTalkToBots = cfg.getBoolean("botsTalkToBots", c, botsTalkToBots, "Bots hear each other and answer questions, requests and orders from other bots.");

        String l = "localmodel";
        cfg.setCategoryComment(l, "Optional: a model running on this computer (Ollama or LM Studio) words the bots' chat and reads requests the script doesn't understand. No internet service, no tokens. If it isn't running the bots use their scripted chat.");
        llmMode = cfg.getString("mode", l, llmMode, "auto (on in single player, off on servers), on, or off.", new String[]{"auto", "on", "off"});
        llmAutoPull = cfg.getBoolean("autoPull", l, llmAutoPull, "Ask Ollama to download the model the first time if it isn't there (about 3.4 GB for qwen3.5:4b).");
        llmApi = cfg.getString("api", l, llmApi, "ollama or openai (LM Studio, llama.cpp server).");
        llmUrl = cfg.getString("url", l, llmUrl, "Where the model server is (Ollama 11434, LM Studio 1234).");
        llmModel = cfg.getString("model", l, llmModel, "The model's name on that server. qwen3.5:4b (3.1 GB in graphics memory, leaves the most to the path tracer), huihui_ai/gemma-4-abliterated:12b (7.5 GB, best at loose wording), qwen3.5:9b (5.9 GB). Any model works: /bot model use <name>.");
        llmTimeoutMs = cfg.getInt("timeoutMs", l, llmTimeoutMs, 500, 60000, "Longer than this and the bot answers from its script.");
        llmMaxPerMinute = cfg.getInt("maxPerMinute", l, llmMaxPerMinute, 1, 600, "Most model calls a minute (all bots).");
        pureAiMode = cfg.getBoolean("pureAiMode", l, pureAiMode, "Full Pure-AI raw motor control replacing scripted tasks (default false: Hybrid + selectiveMicroAi is recommended; toggle via /bot pureai on|off).");
        selectiveMicroAi = cfg.getBoolean("selectiveMicroAi", l, selectiveMicroAi, "Chain-of-Action Hybrid: use minecraft-qwen:0.8b for dynamic-range combat and idle foraging while ModelPlanner + Task/Nav handle quests, rockets, and machines.");
        microAiCombatRange = cfg.getFloat("microAiCombatRange", l, (float) microAiCombatRange, 4f, 32f, "Engagement range (blocks) for standard melee hostiles.");
        microAiRangedRange = cfg.getFloat("microAiRangedRange", l, (float) microAiRangedRange, 6f, 48f, "Engagement range (blocks) for mid-range ranged/explosive hostiles (skeletons, creepers, witches, shulkers).");
        microAiBossRange = cfg.getFloat("microAiBossRange", l, (float) microAiBossRange, 12f, 64f, "Engagement range (blocks) for bosses and high-HP threats (maxHealth >= 60).");
        microAiLongRange = cfg.getFloat("microAiLongRange", l, (float) microAiLongRange, 24f, 100f, "Max variable combat range (blocks) for long-range flyers/artillery (Ghasts, Blazes, Dragons, Withers) and active attackers with line of sight.");
        allowNonOpSpectate = cfg.getBoolean("allowNonOpSpectate", g, allowNonOpSpectate, "Allow non-OP players on dedicated servers to use /bot spectate (Singleplayer is always open to all).");
        pureAiModel = cfg.getString("pureAiModel", l, pureAiModel, "Fast lightweight Ollama model for Pure-AI raw motor controls.");
        pureAiIntervalTicks = cfg.getInt("pureAiIntervalTicks", l, pureAiIntervalTicks, 4, 40, "Server ticks between Pure-AI motor decisions.");

        String mc = "machines";
        cfg.setCategoryComment(mc, "Machines that keep working when nobody is near them (single player and servers): their chunks stay loaded, in any dimension. BuildCraft's own chunk loading only covers the quarry.");
        keepMachinesLoaded = cfg.getBoolean("keepMachinesLoaded", mc, keepMachinesLoaded, "Keep the chunks of the machines below loaded, so a Nether lava pump keeps pumping while you're in the Overworld.");
        loadBuildCraft = cfg.getBoolean("buildcraft", mc, loadBuildCraft, "BuildCraft pumps (3 x 3 chunks, they reach across lava lakes), quarries (5 x 5), mining wells, flood gates, fillers, builders.");
        loadIC2 = cfg.getBoolean("ic2", mc, loadIC2, "IndustrialCraft machines and generators (their own chunk; miners and pumps 3 x 3). Cables don't count.");
        loadForestry = cfg.getBoolean("forestry", mc, loadForestry, "Forestry engines, farms (3 x 3), apiaries and alvearies.");
        loadedMachines = cfg.getStringList("extraMachines", mc, loadedMachines, "More tile entity ids to keep loaded, as id=radius (radius in chunks, 0 = its own chunk), * wildcards allowed, ! in front to leave one out, e.g. railcraft:*boiler*=0 or !ic2:luminator. Checked before the lists above. /bot machines shows what's kept.");
        machineChunkRadius = cfg.getInt("chunkRadius", mc, machineChunkRadius, 0, 3, "Radius for extraMachines entries without one.");
        maxLoadedMachines = cfg.getInt("maxMachines", mc, maxLoadedMachines, 1, 1024, "Most machines remembered.");
        maxLoadedChunks = cfg.getInt("maxChunks", mc, maxLoadedChunks, 1, 4096, "Most chunks kept loaded for machines, all dimensions together: every machine's own chunk first, then the squares around pumps and quarries. Chunks shared by several machines count once.");
        String d = "dimensions";
        cfg.setCategoryComment(d, "Where bots may go. A bot following you through a portal only goes if that dimension is allowed here.");
        allowNether = cfg.getBoolean("allowNether", d, allowNether, "The Nether.");
        allowEnd = cfg.getBoolean("allowEnd", d, allowEnd, "The End (bots use an End portal someone found; they don't hunt strongholds).");
        allowAether = cfg.getBoolean("allowAether", d, allowAether, "The Aether.");
        allowTwilightForest = cfg.getBoolean("allowTwilightForest", d, allowTwilightForest, "The Twilight Forest.");
        allowOtherDimensions = cfg.getBoolean("allowOtherDimensions", d, allowOtherDimensions, "Anything else (Galacticraft planets...): only behind a player.");
        travelOnOwn = cfg.getBoolean("travelOnOwn", d, travelOnOwn, "Bots go to allowed dimensions by themselves for quests and materials.");
        houseBed = cfg.getBoolean("houseBed", b, houseBed, "A bot puts a bed in its home.");
        houseChest = cfg.getBoolean("houseChest", b, houseChest, "A bot puts a chest in its home.");
        houseFurnace = cfg.getBoolean("houseFurnace", b, houseFurnace, "A bot puts a furnace in its home.");
        playerAutoCraft = cfg.getBoolean("playerAutoCraft", b, playerAutoCraft, "Players may use /craft to make an item and every part it needs from their inventory (3 x 3 recipes need a crafting table close by).");
        modelPlanning = cfg.getBoolean("modelPlanning", b, modelPlanning, "With a model on, it picks what each bot does next from the things it really can do (the scripted checks still decide what's allowed).");
        serverModelPlanning = cfg.getBoolean("serverModelPlanning", b, serverModelPlanning, "The same on a dedicated server (at the lowest priority in the model queue, at most once a minute a bot).");
        planSeconds = cfg.getInt("planSeconds", b, planSeconds, 5, 600, "How often a bot asks the model what to do next (and after something happens).");
        learnPlayers = cfg.getBoolean("learnPlayers", b, learnPlayers, "Learn each player's shorthand: words a bot didn't get, followed by a rephrase it did, or \"no, I meant ...\". \"forget how I talk\" clears it.");
        maxLessons = cfg.getInt("maxLessons", b, maxLessons, 0, 500, "Lessons a bot keeps (from deaths and failures), most recent first.");
        showOnMap = cfg.getBoolean("showOnMap", b, showOnMap, "Bots show on VoxelMap's world map (M) and minimap as waypoints named [Bot] <name>, following them. Off: none.");
        useDistantHorizons = cfg.getBoolean("useDistantHorizons", b, useDistantHorizons, "With Distant Horizons installed, bots read its far terrain to plan exploring and long trips (keep out of the sea, find new biomes).");
        recoverDeaths = cfg.getBoolean("recoverDeaths", b, recoverDeaths, "After dying, bots go back for their things (from a Corail Tombstone grave, or off the ground) before anything else but staying alive and players' orders.");
        autoUnstuck = cfg.getBoolean("autoUnstuck", b, autoUnstuck, "Bots that haven't moved for a minute while trying to get somewhere get themselves unstuck.");
        unstuckTeleport = cfg.getBoolean("unstuckTeleport", b, unstuckTeleport, "As a last resort, a stuck bot moves itself to the nearest safe spot (within 16 blocks).");
        buildPortals = cfg.getBoolean("buildPortals", d, buildPortals, "Bots build and light Nether, Aether and Twilight Forest portals when they need one.");
        returnHome = cfg.getBoolean("returnHome", d, returnHome, "Bots come back to the Overworld when they're done elsewhere.");

        String bo = "bosses";
        cfg.setCategoryComment(bo, "Wither, Ender Dragon, Twilight Forest and Aether bosses.");
        bossMode = cfg.getString("bossMode", bo, bossMode, "never: bots stay away from bosses. group: only with enough fighters together. solo: a geared bot goes alone.", new String[]{"never", "group", "solo"});
        bossGroupSize = cfg.getInt("bossGroupSize", bo, bossGroupSize, 2, 16, "Fighters (players and bots, counting the bot) a group fight needs.");
        bossMinArmour = cfg.getInt("bossMinArmour", bo, bossMinArmour, 0, 20, "Armour points a bot needs first (iron is 15, diamond 20).");
        bossRetreatHealth = cfg.getFloat("bossRetreatHealth", bo, bossRetreatHealth, 1, 19, "Below this health a bot falls back, eats, and goes again.");

        String m = "machines";
        cfg.setCategoryComment(m, "Machines from IndustrialCraft (Classic or 2): macerator, extractor, compressor.");
        useMachines = cfg.getBoolean("useMachines", m, useMachines, "Bots use machines when a recipe needs one.");
        powerMachines = cfg.getBoolean("powerMachines", m, powerMachines, "Bots put a generator next to their machines and keep it fuelled.");

        String sm = "servermodel";
        cfg.setCategoryComment(sm, "A model for bot chat on a dedicated server, sized for a Raspberry Pi 4 (about 2-2.5 GB of RAM with the default). "
                + "One request at a time, shared fairly between players; bots fall back to scripted chat when it's busy. See docs/PI-MODEL.md.");
        serverLlm = cfg.getBoolean("enabled", sm, serverLlm, "Use a model for bot chat on this dedicated server.");
        serverLlmApi = cfg.getString("api", sm, serverLlmApi, "ollama or openai (llama.cpp's llama-server).");
        serverLlmUrl = cfg.getString("url", sm, serverLlmUrl, "Where the model server is.");
        serverLlmModel = cfg.getString("model", sm, serverLlmModel, "granite4.2:3b (2.2 GB: the most accurate small one in tests), qwen3.5:2b-q4_K_M (1.9 GB), bonsai-2:2b (0.9 GB, lightest), qwen3.5:0.8b (1 GB, plainer). Any model works: /bot model use <name>.");
        serverLlmTimeoutMs = cfg.getInt("timeoutMs", sm, serverLlmTimeoutMs, 1000, 120000, "A Pi 4 may need 15-40 seconds a reply with the 2B model.");
        serverLlmMaxPerMinute = cfg.getInt("maxPerMinute", sm, serverLlmMaxPerMinute, 1, 120, "Most model replies a minute, all players together.");
        serverLlmPerPlayerPerMinute = cfg.getInt("perPlayerPerMinute", sm, serverLlmPerPlayerPerMinute, 1, 60, "Most a minute for one player (so nobody hogs it).");
        serverLlmQueue = cfg.getInt("queue", sm, serverLlmQueue, 1, 64, "Requests waiting at most; more than that get scripted answers.");
        serverLlmThreads = cfg.getInt("threads", sm, serverLlmThreads, 1, 64, "CPU threads for the model (a Pi 4 has 4).");
        serverLlmContext = cfg.getInt("context", sm, serverLlmContext, 512, 32768, "Context window (smaller is less RAM and faster).");
        serverLlmThinkingNotice = cfg.getBoolean("thinkingNotice", sm, serverLlmThinkingNotice, "A bot says \"hmm\" when a reply will take a while.");
        serverLlmBotToBot = cfg.getBoolean("botToBot", sm, serverLlmBotToBot, "Bots talking to bots go through the model too (more load).");
        serverLlmEvents = cfg.getBoolean("events", sm, serverLlmEvents, "Bots put what happens to them (finds, quests, bosses) in their own words through the model (more load).");
        modelWordsFacts = cfg.getString("wordsFacts", l, modelWordsFacts, "The model words answers from game facts (recipes, your next quest, a bot's day). auto: only models bigger than about 4B, since small ones add made-up steps; the facts are said plainly otherwise.", new String[]{"auto", "on", "off"});
        allowProfanity = cfg.getBoolean("allowProfanity", l, allowProfanity, "Bots may swear now and then, more if grumpy or brave. Slurs, sexual talk, threats and the like are never said whatever this is. A player can say \"no swearing around me\".");
        smallTalk = cfg.getBoolean("smallTalk", l, smallTalk, "Bots make small talk with each other and nearby players now and then (scripted lines without a model).");
        smallTalkMinutes = cfg.getInt("smallTalkMinutes", l, smallTalkMinutes, 1, 120, "About how often a bot makes small talk, in minutes.");
        logPrompts = cfg.getBoolean("logPrompts", l, logPrompts, "Write every prompt and reply to logs/tekkitbots-prompts.log (to see why a bot said something).");
        cleanLanguage = cfg.getBoolean("cleanLanguage", l, cleanLanguage, "A model reply with swearing or slurs is dropped and the bot says a scripted line instead.");
        modelMemory = cfg.getBoolean("memory", l, modelMemory, "Give the model the last lines with each player and what the bot remembers of them.");
        modelMemoryLines = cfg.getInt("memoryLines", l, modelMemoryLines, 2, 30, "Lines of conversation kept per player.");
        modelEvents = cfg.getBoolean("events", l, modelEvents, "Bots react to what happens to them (finds, quests, bosses, trips) in their own words.");
        modelEventMinutes = cfg.getInt("eventMinutes", l, modelEventMinutes, 1, 120, "At most one such line per bot this often, and only when a player is in earshot.");

        protectClaims = cfg.getBoolean("protectClaims", p, protectClaims, "Only a faction (and its allies) builds in its claims.");
        protectPlayerBuilds = cfg.getBoolean("protectPlayerBuilds", p, protectPlayerBuilds, "Bots never break or take from blocks other players placed.");
        learnChores = cfg.getBoolean("learnChores", "behaviour", learnChores, "Bots notice what a player keeps asking for (3 times) and offer to keep a stack ready (\"keep me stocked\").");
        allowGrief = cfg.getBoolean("allowGrief", p, allowGrief, "Grief allowed: outside claims, bots may break and take what other players placed (protectPlayerBuilds and playerGriefProtection are ignored). Claims still hold.");
        playerGriefProtection = cfg.getBoolean("playerGriefProtection", p, playerGriefProtection, "Players can't break blocks someone outside their faction placed, even outside claims (operators in creative can).");
        othersChests = cfg.getString("othersChests", p, othersChests, "Bots open chests other players placed: never, team (their faction and allies' placements) or anyone.", new String[]{"never", "team", "anyone"});
        othersMachines = cfg.getString("othersMachines", p, othersMachines, "Bots use furnaces and machines other players placed: never, team or anyone.", new String[]{"never", "team", "anyone"});
        rollbackEntries = cfg.getInt("rollbackEntries", p, rollbackEntries, 1000, 1000000, "Bot block changes kept for /bot rollback.");
        claimsPerMember = cfg.getInt("claimsPerMember", p, claimsPerMember, 1, 1000, "Chunks a faction may claim per member.");
        String f = "features";
        cfg.setCategoryComment(f, "Bot features. On by default: towns, the progression guide, name tags, bot chat (replies). Off until switched on here, with /bot <progress|doctor|voice|invulnerable> on, or in the bot menu (H): the progression run, machine help, voice chat, player invulnerability.");
        progressionGuide = cfg.getBoolean("progressionGuide", f, progressionGuide, "Progression guide (on by default): bots work through the quest book on their own and tell you what to do next (\"what next?\", /bot next, the bot menu). Off: no quests unless asked, and no hints.");
        botChat = cfg.getString("botChat", f, botChat, "What bots say in chat: replies (the default: only when a player speaks to them or about an order they were given: answers and acknowledgements), all (answers, plus updates on what they're doing, news, small talk), off (nothing; /bot commands still answer).", new String[]{"all", "replies", "off"});
        invulnerable = cfg.getBoolean("invulnerable", f, invulnerable, "The player takes no harm of any kind: mobs, bots, falls, lava and fire, drowning, the void, starving, explosions (off by default, for testing). In single player (and a LAN game's host) that is you; on a dedicated server, the players named in invulnerablePlayers.");
        invulnerablePlayers = cfg.getString("invulnerablePlayers", f, invulnerablePlayers, "On a dedicated server: the players who take no harm while invulnerable is on (names, comma separated). Empty: nobody there.");
        nametags = cfg.getBoolean("nametags", f, nametags, "Names over the bots (on by default). Bots are players, so these are the game's own name tags; off leaves the bots' out.");
        towns = cfg.getBoolean("towns", f, towns, "Bot towns (on by default): three or more bots in the Overworld found one by themselves (/bot town stop calls it off for good); /bot town start founds one where you stand. Bots get jobs (builder, farmer, miner, guard, trader) and grow a village over in-game days.");
        townDaysPerHouse = cfg.getInt("townDaysPerHouse", f, townDaysPerHouse, 1, 100, "In-game days between new building plots in a bot town.");
        timber = cfg.getBoolean("timber", f, timber, "Bots may fell whole verified trees when Timber/TreeCapitator is enabled (/bot timber off to disable).");
        progressRun = cfg.getBoolean("progressRun", f, progressRun, "Unattended progression: /bot progress start <name> plays the quest book from punching trees toward the rocket and logs each step with times (tekkitbots-speedrun.log); /bot progress shows the summary.");
        machineDoctor = cfg.getBoolean("machineDoctor", f, machineDoctor, "Ask a bot \"why isn't my machine working?\" while looking at a machine: it checks power, input, output, fuel and pipes and answers in plain words.");
        voiceChat = cfg.getBoolean("voiceChat", f, voiceChat, "Voice chat with the bot you look at: hold the voice key and speak; bots near you answer aloud. Everything runs on this PC (files in .minecraft/tekkitbots-voice). Takes effect at the next start (the key).");
        voiceStt = cfg.getString("voiceStt", f, voiceStt, "Speech to text: whisper (whisper.cpp, needs the two files below), windows (Windows speech recognition, nothing to download), or auto (whisper if its files are there).", new String[]{"auto", "whisper", "windows"});
        voiceWhisper = cfg.getString("voiceWhisper", f, voiceWhisper, "whisper.cpp's program in tekkitbots-voice (whisper-cli.exe from its Windows release, with its DLLs).");
        voiceWhisperModel = cfg.getString("voiceWhisperModel", f, voiceWhisperModel, "Whisper model file in tekkitbots-voice (ggml-base.en.bin; ggml-tiny.en.bin is faster, less accurate).");
        voiceTts = cfg.getString("voiceTts", f, voiceTts, "Text to speech: piper (needs the files below), windows (the voices built into Windows), or auto (piper if its files are there).", new String[]{"auto", "piper", "windows"});
        voicePiper = cfg.getString("voicePiper", f, voicePiper, "Piper's program in tekkitbots-voice (piper.exe from its Windows release, with its DLLs and espeak-ng-data).");
        voiceTtsModel = cfg.getString("voiceTtsModel", f, voiceTtsModel, "Piper voice file in tekkitbots-voice (its .onnx.json next to it).");
        voicePiperSpeakers = cfg.getInt("voicePiperSpeakers", f, voicePiperSpeakers, 1, 1000, "Speakers in that Piper voice (libritts_r-medium has 904): each bot gets its own.");
        voiceKey = cfg.getString("voiceKey", f, voiceKey, "Hold this key to talk (a key name like V).");
        if (cfg.hasChanged()) cfg.save();
    }

    public static boolean hasName(String n) {
        for (String s : names) if (s.equalsIgnoreCase(n)) return true;
        return false;
    }
}
