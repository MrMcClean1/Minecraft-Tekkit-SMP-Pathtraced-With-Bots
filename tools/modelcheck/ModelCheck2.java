package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.BotConfig;

/** Out-of-game checks of the new prompts: memory, facts, events, day summaries, roles. */
public class ModelCheck2 {
    static int pass, total;

    static int fellBack;
    static void check(String name, String raw, String... mustContain) {
        checkF(name, raw, null, mustContain);
    }
    /** plain: what the mod says instead when the model's line misses the facts (null: no fallback). */
    static void checkF(String name, String raw, String plain, String... mustContain) {
        String said = ModelChat.sentences(ModelChat.parse(LocalModel.clean(raw == null ? "" : raw), "Ash")[0], 2);
        if (plain != null && (said.isEmpty() || !ModelChat.mentions(said, mustContain))) { said = "(fell back) " + plain; fellBack++; }
        boolean ok = !said.isEmpty();
        for (String m : mustContain) if (!said.toLowerCase().contains(m.toLowerCase())) ok = false;
        total++; if (ok) pass++;
        System.out.printf("%s %s%n   %s%n", ok ? "PASS" : "FAIL", name, said);
    }

    public static void main(String[] a) throws Exception {
        BotConfig.llmModel = a.length > 0 ? a[0] : "qwen3.5:2b-q4_K_M";
        BotConfig.llmTimeoutMs = 120000;
        String me = "You are Ash. Personality: miner, brave. ";
        long t0 = System.nanoTime();

        // 1: conversation memory
        String mem = me + "Right now you are getting 16 Iron Ingot. Health 20/20. It is day. I've got 9 Iron Ingot, 12 Cobblestone.\n"
                + "How you feel about MrMcClean: friendly. You're teamed up with them. You remember: I brought them 32 Oak Wood; thanked me.\n"
                + "Recent chat:\nPlayer: Ash, bring me 16 iron\nAsh: Okay, 16 Iron Ingot coming up.\nPlayer: so how's it going with that?\n"
                + "MrMcClean says: so how's it going with that?";
        String r = LocalModel.chat(ModelChat.SHARED_SYSTEM, mem, 80);
        check("memory: knows what 'that' is", r, "iron");
        String[] act = ModelChat.parse(LocalModel.clean(r), "Ash");
        System.out.println("   action: " + act[1] + " -> " + (ModelChat.plausible(act[1], "so how's it going with that?") ? act[1] : "(dropped)"));

        // 2: recipe facts, worded without inventing
        r = LocalModel.chat(ModelChat.PHRASE_SYSTEM, me + "\nFacts: How to get Macerator in this pack: craft it from 1 Machine Block, 4 Cobblestone, 3 Flint, 1 Electronic Circuit on a crafting table.\nPlayer asks: how do i make a macerator?", 70);
        checkF("recipe: keeps the real ingredients", r, "For Macerator, craft it from 1 Machine Block, 4 Cobblestone, 3 Flint, 1 Electronic Circuit on a crafting table.", "macerator");
        // 8: day summary
        r = LocalModel.chat(ModelChat.PHRASE_SYSTEM, me + "\nFacts: Today you: finished the quest \"Iron Age\", found Diamond Ore, died (lava) while mining, mined 140 blocks, crafted 12 things.\nPlayer asks: what did you do today?", 70);
        check("day: tells the day from the diary", r, "diamond");
        // next quest
        r = LocalModel.chat(ModelChat.PHRASE_SYSTEM, me + "\nFacts: The player's next quest: \"Macerator\" (IndustrialCraft): craft 1 Macerator\nPlayer asks: what should i do next?", 70);
        checkF("next quest: names it", r, "Your next quest: \"Macerator\" (IndustrialCraft): craft 1 Macerator.", "macerator");
        // 3: events in its own words
        r = LocalModel.chat(ModelChat.NARRATE_SYSTEM, me + "What happened: you just found Diamond Ore.", 40);
        checkF("event: found diamonds", r, "Found Diamond Ore!", "diamond");
        r = LocalModel.chat(ModelChat.NARRATE_SYSTEM, me + "What happened: you just arrived in the Twilight Forest through a portal.", 40);
        check("event: a new dimension", r);
        // 7: a job asked for in other words
        String job = "we need someone digging ores for the team, can that be your job from now on?";
        r = LocalModel.chat(ModelChat.SHARED_SYSTEM, me + "Right now you are idle. Health 20/20. It is day.\nPlayer says: " + job, 80);
        String[] p = ModelChat.parse(LocalModel.clean(r), "Ash");
        total++;
        boolean roleOk = p[1].startsWith("role") && ModelChat.plausible(p[1], job);
        if (roleOk) pass++;
        System.out.printf("%s role from loose words%n   %s | action: %s%n", roleOk ? "PASS" : "FAIL", p[0], p[1]);
        // the scripted parsers (no model)
        total++;
        boolean script = Talk.roleIn("you're our miner") == com.mrmcclean.tekkitbots.Personality.Role.MINER
                && Talk.mannerIn("be quieter please") != null
                && "bucket".equals(Talk.howToQuestion("how do i make a bucket"))
                && "macerator".equals(Talk.howToQuestion("what do i need to make a macerator"));
        if (script) pass++;
        System.out.println((script ? "PASS" : "FAIL") + " scripted parsers (role, manner, how-to)");
        System.out.printf("%s: %d/%d in %.0f s (%d answers fell back to the plain line)%n", BotConfig.llmModel, pass, total, (System.nanoTime() - t0) / 1e9, fellBack);
    }
}
