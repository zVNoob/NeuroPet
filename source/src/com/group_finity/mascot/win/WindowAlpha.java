package com.group_finity.mascot.win;

import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.win.WindowsTranslucentWindow;

/** Lets the Neuro layer fade a mascot's window (the window class itself is only visible inside this package). */
public final class WindowAlpha {
    private WindowAlpha() {}

    /** 255 = normal, 0 = invisible. Takes effect with the next frame. */
    public static void set(TranslucentWindow window, int alpha) {
        if (window instanceof WindowsTranslucentWindow) {
            ((WindowsTranslucentWindow)window).setAlpha(Math.max(0, Math.min(255, alpha)));
        }
    }

    public static int get(TranslucentWindow window) {
        return window instanceof WindowsTranslucentWindow ? ((WindowsTranslucentWindow)window).getAlpha() : 255;
    }
}
