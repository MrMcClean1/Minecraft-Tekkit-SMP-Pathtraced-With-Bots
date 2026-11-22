package com.mrmcclean.tekkitbots;

/** Kept apart so a dedicated server never loads the client's classes. */
final class ClientOnly {
    private ClientOnly() {}
    static void install() {
        com.mrmcclean.tekkitbots.test.BotTestClient.install();
        com.mrmcclean.tekkitbots.client.QuestClient.install();
        com.mrmcclean.tekkitbots.client.BotNametags.install(); // names over bots (on by default)
        if (BotConfig.voiceChat) com.mrmcclean.tekkitbots.voice.VoiceClient.install(); // optional, off by default
    }
}
