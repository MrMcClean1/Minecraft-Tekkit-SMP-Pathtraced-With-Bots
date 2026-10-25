package com.mrmcclean.tekkitbots.social;

import com.mrmcclean.tekkitbots.BotConfig;

/** Checks the local-model client against a running Ollama, outside the game. */
public class ModelCheck {
    public static void main(String[] a) throws Exception {
        BotConfig.llmModel = a.length > 0 ? a[0] : "qwen3.5:0.8b";
        BotConfig.llmTimeoutMs = 60000;
        String system = ModelChat.SHARED_SYSTEM;
        String[] asks = {"what do you think of the weather today?", "ugh I'm all out of torches and it's getting dark", "this creeper is going to blow up my house!!",
                "do you know how to make a macerator?", "I'm heading to the nether, you coming?", "you look tired, maybe call it a night"};
        for (String q : asks) {
            long t = System.nanoTime();
            String raw = LocalModel.chat(system, "You are Ash. Personality: miner, brave. Right now you are mining stone. Health 20/20. It is day. I've got 12 Cobblestone, 3 Oak Wood.\nPlayer says: " + q, 80);
            String[] p = ModelChat.parse(LocalModel.clean(raw), "Ash");
            System.out.printf("%.1fs | %s%n   say: %s%n   action: %s -> %s%n", (System.nanoTime() - t) / 1e9, q, p[0], p[1], ModelChat.plausible(p[1], q) ? p[1] : "(dropped)");
        }
    }
}
