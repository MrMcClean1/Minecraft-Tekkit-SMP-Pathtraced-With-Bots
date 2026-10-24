package com.mrmcclean.betapt.render;

/** The Vulkan hardware tracer: not ported to 1.12 yet. The OpenGL tracer runs on its own. */
public final class VkBridge {
    private VkBridge() {}
    public static double liveGpuMs, liveCpuMs;
    public static int chunksSent, chunksMeshed;
    public static boolean failed() { return true; }
    public static void reopen() {}
    public static String status() { return "Vulkan: not on 1.12 yet"; }
    public static int[] liveTrace(Object... a) { return null; }
}
