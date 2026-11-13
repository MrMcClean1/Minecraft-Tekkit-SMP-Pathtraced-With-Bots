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

    private static final int GW_HWNDNEXT = 2, SW_SHOWNOACTIVATE = 4, SPI_GETWORKAREA = 0x30, SWP_NOSIZE = 0x1, SWP_NOMOVE = 0x2, SWP_NOACTIVATE = 0x10;
    private static U32 user32;
    private static Pointer window;
    private static int pid;
    private static boolean reported;

    /**
     * While the test runs (PackTest calls this every couple of seconds): the window back behind the others, and if it
     * has the focus (world loading, a dimension change or a click brought it forward), the focus to the window under it.
     */
    static void keepBack() {
        U32 u = user32;
        if (u == null) return;
        try {
            // looked up again every time: the loader can replace its window after start-up (Cleanroom did: the old
            // handle kept being moved while the new, maximized window covered the screen)
            Pointer w = find(u);
            if (w == null) return;
            if (!w.equals(window) && !reported) { reported = true; BetaPT.LOGGER.info("Test in the background: the game made a new window, keeping that one behind instead"); }
            window = w;
            if (w.equals(u.GetForegroundWindow())) {
                Pointer below = below(u, w);
                if (below != null) u.SetForegroundWindow(below);
            }
            // the loader may maximize or resize the window after start-up (Cleanroom's start-maximized setting): back to the test size
            int[] cr = new int[4];
            u.GetClientRect(w, cr);
            if (u.IsZoomed(w) || cr[2] - cr[0] != TEST_W || cr[3] - cr[1] != TEST_H) place(u, w);
            else u.SetWindowPos(w, Pointer.createConstant(1) /* HWND_BOTTOM */, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        } catch (Throwable t) {
            user32 = null; // stop trying
        }
    }

    /** Our window: the biggest visible one with a title that this process owns, or null. */
    private static Pointer find(U32 u) {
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
        return me[0];
    }

    /** The window as a normal (not maximized) one of the test size, in the bottom right corner, behind the others. */
    private static void place(U32 u, Pointer w) {
        if (u.IsZoomed(w)) u.ShowWindow(w, SW_SHOWNOACTIVATE); // maximized (Cleanroom starts that way): back to a normal window
        int[] wr = new int[4], cr = new int[4], work = new int[4];
        u.GetWindowRect(w, wr);
        u.GetClientRect(w, cr);
        int ow = TEST_W + (wr[2] - wr[0]) - (cr[2] - cr[0]), oh = TEST_H + (wr[3] - wr[1]) - (cr[3] - cr[1]);
        if (!u.SystemParametersInfoW(SPI_GETWORKAREA, 0, work, 0)) { work[2] = TEST_W * 2; work[3] = TEST_H * 2; }
        u.SetWindowPos(w, Pointer.createConstant(1) /* HWND_BOTTOM */, Math.max(work[0], work[2] - ow), Math.max(work[1], work[3] - oh), ow, oh, SWP_NOACTIVATE);
    }

    private static Pointer below(U32 u, Pointer w) {
        for (Pointer h = u.GetWindow(w, GW_HWNDNEXT); h != null; h = u.GetWindow(h, GW_HWNDNEXT))
            if (u.IsWindowVisible(h) && u.GetWindowTextLengthW(h) > 0) return h;
        return null;
    }

    @SuppressWarnings("deprecation") // Native.loadLibrary: the name JNA 4.4 (Forge) has; JNA 5 still takes it
    static void apply() {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) return;
        try {
            U32 u = (U32) Native.loadLibrary("user32", U32.class);
            pid = ((K32) Native.loadLibrary("kernel32", K32.class)).GetCurrentProcessId();
            Pointer w = find(u);
            if (w == null) { user32 = u; BetaPT.LOGGER.info("Test in the background: the game's window wasn't found yet"); return; }
            user32 = u; window = w;
            boolean hadFocus = w.equals(u.GetForegroundWindow());
            Pointer below = hadFocus ? below(u, w) : null; // the window under ours, which gets the focus back
            place(u, w);
            if (below != null) u.SetForegroundWindow(below);
            BetaPT.LOGGER.info("Test in the background: window {}x{} in the bottom right corner, behind the others{}", TEST_W, TEST_H,
                    hadFocus ? (below != null ? ", focus handed back" : ", no window to hand the focus to") : "");
        } catch (Throwable t) {
            BetaPT.LOGGER.warn("Test in the background: couldn't move the window ({})", t.toString());
        }
    }
}
