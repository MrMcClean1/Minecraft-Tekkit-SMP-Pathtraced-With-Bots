package com.mrmcclean.tekkitbots;

/** Kept apart so a dedicated server never loads the client's classes. */
final class ClientOnly {
    private ClientOnly() {}
    static void install() { com.mrmcclean.tekkitbots.test.BotTestClient.install(); }
}
