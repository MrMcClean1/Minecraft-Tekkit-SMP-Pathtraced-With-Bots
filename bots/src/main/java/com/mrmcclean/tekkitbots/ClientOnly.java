package com.mrmcclean.tekkitbots;

/** Kept apart so a dedicated server never loads the client's classes. */
final class ClientOnly {
    private ClientOnly() {}
    static void install() {
        Bot.eyeCapture = com.mrmcclean.tekkitbots.client.CompanionVision::request;
        com.mrmcclean.tekkitbots.test.BotTestClient.install();
        com.mrmcclean.tekkitbots.client.QuestClient.install();
        com.mrmcclean.tekkitbots.client.BotNametags.install(); // names over bots (on by default)
        // the bot test checks the bot menu fits every GUI size, on the client thread
        com.mrmcclean.tekkitbots.test.BotTest.menuCheck = () -> net.minecraft.client.Minecraft.getMinecraft().addScheduledTask(() -> { com.mrmcclean.tekkitbots.test.BotTest.menuProblems = com.mrmcclean.tekkitbots.client.GuiBotMenu.layoutProblems(); });
        if (BotConfig.voiceChat) com.mrmcclean.tekkitbots.voice.VoiceClient.install(); // optional, off by default
    }
}
