package com.mrmcclean.betapt.render;

/** Traced mobs, the hand and tile-entity models: not ported to 1.12 yet (the tracer runs without them). */
public final class EntityCapture {
    private EntityCapture() {}
    public static int handEntity() { return 0; }
    public static int upload(int bx, int by, int bz) { return 0; }
    private static int box, ent, skins;
    public static int boxBuffer() { if (box == 0) box = empty(); return box; }
    public static int entityBuffer() { if (ent == 0) ent = empty(); return ent; }
    public static int skinArray() {
        if (skins == 0) {
            skins = org.lwjgl.opengl.GL11.glGenTextures();
            org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, skins);
            org.lwjgl.opengl.GL12.glTexImage3D(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, 0, org.lwjgl.opengl.GL11.GL_RGBA8, 64, 32, 1, 0,
                    org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
            org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, 0);
        }
        return skins;
    }
    private static int empty() {
        int b = org.lwjgl.opengl.GL15.glGenBuffers();
        org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL43.GL_SHADER_STORAGE_BUFFER, b);
        org.lwjgl.opengl.GL15.glBufferData(org.lwjgl.opengl.GL43.GL_SHADER_STORAGE_BUFFER, 256L, org.lwjgl.opengl.GL15.GL_STATIC_DRAW);
        org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL43.GL_SHADER_STORAGE_BUFFER, 0);
        return b;
    }
    public static int lastUploadedCount() { return 0; }
    public static float[] lastBoxes() { return new float[0]; }
    public static int[] lastBoxEntity() { return new int[0]; }
    public static int motionBuffer() { return 0; }
    public static int motionCount() { return 0; }
    public static void setView(float[] m, double x, double y, double z) {}
}
