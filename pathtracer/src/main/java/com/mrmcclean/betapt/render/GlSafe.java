package com.mrmcclean.betapt.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

/**
 * OpenGL's pixel transfer settings are shared by everything in the game. A mod that leaves a row length, skip or
 * pixel buffer set makes the driver read or write past the end of our own buffers on the next upload or readback:
 * memory corruption that takes the game down without a crash report. Every tracer upload and readback first puts
 * them back to OpenGL's defaults (which is also what Minecraft itself expects).
 */
public final class GlSafe {
    private GlSafe() {}

    /** Before glGetTexImage / glReadPixels into one of our buffers. */
    public static void pack(int alignment) {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL12.GL_PACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_PACK_SKIP_IMAGES, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, alignment);
    }

    /** Before glTexImage / glTexSubImage from one of our buffers. */
    public static void unpack(int alignment) {
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, alignment);
    }
}
