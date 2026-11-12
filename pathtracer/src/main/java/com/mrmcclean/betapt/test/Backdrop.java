package com.mrmcclean.betapt.test;

import com.mrmcclean.betapt.BetaPT;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * A test armed at launch runs in the background (Windows): the game's window goes to the bottom right corner of the
 * screen at TEST_W x TEST_H, behind the other windows, and if it had taken the focus, the window under it gets it
 * back. Together with PackTest.background() (no mouse grab, keys and clicks ignored: MinecraftMixin, MouseHelperMixin,
 * GuiScreenMixin) nothing the test does reaches the mouse or keyboard, and nothing typed or clicked reaches the test.
 * The window keeps rendering behind the others (pictures are read from Minecraft's framebuffer, not the screen).
 * Through JNA, which both packs ship (4.4 on Forge, 5.x on Cleanroom); anywhere else, or if a call fails, it does nothing.
 */
final class Backdrop {
    private Backdrop() {}
    /** The window's inside during a test: big enough for every check (at least 1024 wide), a quarter of 1440p's pixels. */
    static final int TEST_W = 1280, TEST_H = 720;

    public interface U32 extends StdCallLibrary {
        interface EnumProc extends StdCallLibrary.StdCallCallback { boolean callback(Pointer hwnd, Pointer data); }
        boolean EnumWindows(EnumProc proc, Pointer data);
        int GetWindowThreadProcessId(Pointer hwnd, IntByReference pid);
        boolean IsWindowVisible(Pointer hwnd);
        int GetWindowTextLengthW(Pointer hwnd);
        Pointer GetForegroundWindow();
        boolean SetForegroundWindow(Pointer hwnd);
        Pointer GetWindow(Pointer hwnd, int cmd);
        boolean IsZoomed(Pointer hwnd);
        boolean ShowWindow(Pointer hwnd, int cmd);
        boolean GetWindowRect(Pointer hwnd, int[] rect);
        boolean GetClientRect(Pointer hwnd, int[] rect);
        boolean SystemParametersInfoW(int action, int param, int[] rect, int winIni);
        boolean SetWindowPos(Pointer hwnd, Pointer after, int x, int y, int cx, int cy, int flags);
    }
    public interface K32 extends StdCallLibrary { int GetCurrentProcessId(); }

    private static final int GW_HWNDNEXT = 2, SW_SHOWNOACTIVATE = 4, SPI_GETWORKAREA = 0x30, SWP_NOACTIVATE = 0x10;

    @SuppressWarnings("deprecation") // Native.loadLibrary: the name JNA 4.4 (Forge) has; JNA 5 still takes it
    static void apply() {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) return;
        try {
            U32 u = (U32) Native.loadLibrary("user32", U32.class);
            int pid = ((K32) Native.loadLibrary("kernel32", K32.class)).GetCurrentProcessId();
            // our window: the biggest visible one with a title that this process owns
            final Pointer[] me = {null};
            final long[] area = {0};
            u.EnumWindows(new U32.EnumProc() {
                @Override public boolean callback(Pointer h, Pointer data) {
                    IntByReference p = new IntByReference();
                    u.GetWindowThreadProcessId(h, p);
                    if (p.getValue() != pid || !u.IsWindowVisible(h) || u.GetWindowTextLengthW(h) == 0) return true;
                    int[] r = new int[4];
                    u.GetWindowRect(h, r);
                    long a = (long) (r[2] - r[0]) * (r[3] - r[1]);
                    if (a > area[0]) { area[0] = a; me[0] = h; }
                    return true;
                }
            }, null);
            Pointer w = me[0];
            if (w == null) { BetaPT.LOGGER.info("Test in the background: the game's window wasn't found"); return; }
            boolean hadFocus = w.equals(u.GetForegroundWindow());
            Pointer below = null; // the window under ours, which gets the focus back
            if (hadFocus) for (Pointer h = u.GetWindow(w, GW_HWNDNEXT); h != null; h = u.GetWindow(h, GW_HWNDNEXT)) {
                if (u.IsWindowVisible(h) && u.GetWindowTextLengthW(h) > 0) { below = h; break; }
            }
            if (u.IsZoomed(w)) u.ShowWindow(w, SW_SHOWNOACTIVATE); // maximized (Cleanroom starts that way): back to a normal window
            int[] wr = new int[4], cr = new int[4], work = new int[4];
            u.GetWindowRect(w, wr);
            u.GetClientRect(w, cr);
            int ow = TEST_W + (wr[2] - wr[0]) - (cr[2] - cr[0]), oh = TEST_H + (wr[3] - wr[1]) - (cr[3] - cr[1]);
            if (!u.SystemParametersInfoW(SPI_GETWORKAREA, 0, work, 0)) { work[2] = TEST_W * 2; work[3] = TEST_H * 2; }
            u.SetWindowPos(w, Pointer.createConstant(1) /* HWND_BOTTOM */, Math.max(work[0], work[2] - ow), Math.max(work[1], work[3] - oh), ow, oh, SWP_NOACTIVATE);
            if (below != null) u.SetForegroundWindow(below);
            BetaPT.LOGGER.info("Test in the background: window {}x{} in the bottom right corner, behind the others{}", TEST_W, TEST_H,
                    hadFocus ? (below != null ? ", focus handed back" : ", no window to hand the focus to") : "");
        } catch (Throwable t) {
            BetaPT.LOGGER.warn("Test in the background: couldn't move the window ({})", t.toString());
        }
    }
}
