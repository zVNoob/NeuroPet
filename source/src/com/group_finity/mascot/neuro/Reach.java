package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.Environment;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.Point;
import java.awt.Rectangle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Windows the pets carry and throw stay within reach. The engine used to push a window until nothing of it was left on the screen (and then went on with the next window behind it).
 * Now it is stopped at the edge with its title bar still there, and when she has let go it slides back until it can be used again. Whoever takes it with the mouse meanwhile keeps it.
 */
public final class Reach {
    private static final Logger log = Logger.getLogger(Reach.class.getName());
    static final int EDGE = 120, TITLE = 32;                    // what is left of it at the edge while it flies; the height one can take hold of
    static final long REST_MS = 350, GLIDE_MS = 450;

    /** Test hook: "restore" only touches windows with this in the title. */
    static volatile String mockOnly = null;

    private Reach() {}

    /** The one window that was moved last. */
    private static Pointer held;
    private static Mascot by;
    private static Rectangle last;                              // where it was put, as Windows tells it
    private static long moved;
    private static boolean gliding;
    private static Thread back;

    // ------------------------------------------------------------ where

    private static long over(Rectangle a, Rectangle b) { Rectangle i = a.intersection(b); return i.isEmpty() ? 0 : (long) i.width * i.height; }

    /** The screen most of it is on, else the nearest one. */
    static Rectangle home(Rectangle w, List<Rectangle> screens) {
        Rectangle best = null; long most = 0; double near = Double.MAX_VALUE;
        for (Rectangle s : screens) { long o = over(w, s); if (o > most) { most = o; best = s; } }
        if (best != null) return best;
        for (Rectangle s : screens) {
            double dx = Math.max(0, Math.max(s.x - w.getMaxX(), w.x - s.getMaxX())), dy = Math.max(0, Math.max(s.y - w.getMaxY(), w.y - s.getMaxY())), d = dx * dx + dy * dy;
            if (d < near) { near = d; best = s; }
        }
        return best;
    }

    /** Can one take hold of its title bar? wide: how much of it has to be there. */
    static boolean graspable(Rectangle w, List<Rectangle> screens, int wide) {
        int need = Math.min(w.width, wide), have = 0;
        for (Rectangle s : screens) if (w.y >= s.y - 10 && w.y + TITLE <= s.getMaxY()) have += Math.max(0, (int) Math.min(w.getMaxX(), s.getMaxX()) - Math.max(w.x, s.x));
        return have >= need;
    }

    /** As far as it may go while she has it. */
    static Rectangle hold(Rectangle w, List<Rectangle> screens) {
        if (screens.isEmpty() || graspable(w, screens, EDGE)) return w;
        Rectangle s = home(w, screens); int k = Math.min(w.width, EDGE);
        return new Rectangle(clamp(w.x, s.x + k - w.width, s.x + s.width - k), clamp(w.y, s.y, s.y + s.height - TITLE), w.width, w.height);
    }

    /** Where it comes to rest: as it is when nearly all of it can be seen, else moved in as little as possible. */
    static Rectangle rest(Rectangle w, List<Rectangle> screens) {
        if (screens.isEmpty()) return w;
        long seen = 0; for (Rectangle s : screens) seen += over(w, s);
        if (graspable(w, screens, w.width - 40) && seen >= 0.9 * w.width * w.height) return w;
        Rectangle s = home(w, screens);
        return new Rectangle(w.width >= s.width ? s.x : clamp(w.x, s.x, s.x + s.width - w.width), w.height >= s.height ? s.y : clamp(w.y, s.y, s.y + s.height - w.height), w.width, w.height);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** The screens; the main one without the taskbar. */
    private static List<Rectangle> screens(Environment e) {
        List<Rectangle> r = new ArrayList<Rectangle>();
        List<Rectangle> works = new ArrayList<Rectangle>();
        for (Area a : e.getComplexWorkArea().getAreas()) {
            Rectangle w = a.toRectangle();
            if (!w.isEmpty()) works.add(w);
        }
        for (Area a : e.getScreens()) {
            Rectangle s = a.toRectangle();
            if (s.isEmpty()) continue;
            Rectangle chosen = s;
            for (Rectangle w : works) {
                if (s.contains(w)) { chosen = w; break; }
            }
            r.add(chosen);
        }
        if (r.isEmpty()) r.addAll(works);
        return r;
    }

    // ------------------------------------------------------------ for the engine

    /** Instead of Environment.moveActiveWindow. */
    public static void move(Environment e, Mascot m, Point to) {
        try {
            Pointer w = active(e);
            if (w == null) return;
            Area a = e.getActiveWindow(); List<Rectangle> screens = screens(e);
            Rectangle at = hold(new Rectangle(to.x, to.y, a.getWidth(), a.getHeight()), screens);
            synchronized (Reach.class) {
                long now = System.currentTimeMillis();
                if (gliding && w.equals(held)) return;                                      // on its way back
                if (m == by && held != null && !w.equals(held) && now - moved < 1500) return;     // another window has come to the front: that one was not hers
                Rectangle before = Win.rect(w);
                e.moveActiveWindow(at.getLocation());
                Pointer real = active(e); if (real == null || !real.equals(w)) return;
                Rectangle after = Win.rect(w);
                if (after == null || w.equals(held) && after.equals(last)) return;                 // stopped at the edge (or it cannot be moved)
                if (after.equals(before) && !w.equals(held)) return;
                held = w; by = m; last = after; moved = now;
                if (back == null) { back = new Thread(() -> watch(e), "NeuroReach"); back.setDaemon(true); back.start(); }
            }
        } catch (Throwable t) { log.log(Level.WARNING, "move window", t); }
    }

    private static void watch(Environment e) {
        try {
            Rectangle from = null, to = null; long t0 = 0;
            while (true) {
                synchronized (Reach.class) {
                    long now = System.currentTimeMillis();
                    if (!gliding) {
                        if (now - moved >= REST_MS) {
                            Rectangle r = Win.usable(held) ? Win.rect(held) : null;
                            if (r == null || !r.equals(last) || (to = rest(r, screens(e))).equals(r)) { forget(); return; }
                            from = r; t0 = now; gliding = true;
                        }
                    } else {
                        Rectangle r = Win.usable(held) ? Win.rect(held) : null;
                        if (r == null || !r.equals(last)) { forget(); return; }                    // someone has taken it
                        double k = Math.min(1, (now - t0) / (double) GLIDE_MS), s = 1 - Math.pow(1 - k, 3);
                        Win.put(held, (int) Math.round(from.x + (to.x - from.x) * s), (int) Math.round(from.y + (to.y - from.y) * s), false);
                        last = Win.rect(held);
                        if (k >= 1 || last == null) { forget(); return; }
                    }
                }
                Thread.sleep(gliding ? 12 : 60);
            }
        } catch (Throwable t) { log.log(Level.WARNING, "window back", t); synchronized (Reach.class) { forget(); } }
    }

    private static void forget() { held = null; by = null; last = null; gliding = false; back = null; }

    /** "Restore windows" in the menu: also those of which only a strip is left, or whose title bar is above the screen. */
    public static int restore(Environment e) {
        int n = 0;
        if (com.sun.jna.Platform.isWindows()) {
            try {
                List<Rectangle> screens = screens(e); List<Pointer> lost = new ArrayList<Pointer>();
                Win.U.I.EnumWindows((w, d) -> { try { if (Win.usable(w) && Win.titled(w) && (mockOnly == null || Win.title(w).contains(mockOnly))) { Rectangle r = Win.rect(w); if (r != null && r.width >= 80 && r.height >= TITLE && !graspable(r, screens, 200)) lost.add(w); } } catch (Throwable t) { } return true; }, null);
                for (Pointer w : lost) { Rectangle r = rest(Win.rect(w), screens); Rectangle s = home(r, screens); int d = 25 * (n++ % 8); Win.put(w, r.x > s.x + s.width / 2 ? r.x - d : r.x + d, r.y > s.y + s.height / 2 ? r.y - d : r.y + d, true); }
            } catch (Throwable t) { log.log(Level.WARNING, "restore windows", t); }
        }
        try { e.restoreWindows(); } catch (Throwable t) { log.log(Level.WARNING, "restore windows", t); }
        return n;
    }

    /** The window the engine means by "active". */
    private static Pointer active(Environment e) {
        long id = e.getActiveWindowId();
        return id == 0 ? null : Pointer.createConstant(id);
    }

    /** Only loaded on Windows. */
    static final class Win {
        interface Each extends StdCallLibrary.StdCallCallback { boolean callback(Pointer w, Pointer data); }
        interface U extends StdCallLibrary {
            U I = (U) Native.loadLibrary("user32", U.class);
            boolean EnumWindows(Each each, Pointer data);
            boolean IsWindow(Pointer w);
            boolean IsWindowVisible(Pointer w);
            boolean IsIconic(Pointer w);
            boolean IsZoomed(Pointer w);
            boolean GetWindowRect(Pointer w, int[] r);
            int GetWindowLongW(Pointer w, int what);
            int GetWindowTextLengthW(Pointer w);
            int GetWindowTextW(Pointer w, char[] t, int n);
            boolean SetWindowPos(Pointer w, Pointer after, int x, int y, int cx, int cy, int flags);
        }
        interface D extends StdCallLibrary { D I = (D) Native.loadLibrary("dwmapi", D.class); int DwmGetWindowAttribute(Pointer w, int what, int[] v, int size); }

        static Rectangle rect(Pointer w) { int[] r = new int[4]; return w != null && U.I.GetWindowRect(w, r) ? new Rectangle(r[0], r[1], r[2] - r[0], r[3] - r[1]) : null; }
        static boolean usable(Pointer w) { return w != null && U.I.IsWindow(w) && U.I.IsWindowVisible(w) && !U.I.IsIconic(w) && !U.I.IsZoomed(w); }
        /** A window with a title bar and a title that Windows shows. */
        static boolean titled(Pointer w) {
            if ((U.I.GetWindowLongW(w, -16) & 0x00C00000) != 0x00C00000 || U.I.GetWindowTextLengthW(w) == 0) return false;
            int[] hidden = new int[1]; return D.I.DwmGetWindowAttribute(w, 14, hidden, 4) != 0 || hidden[0] == 0;
        }
        static String title(Pointer w) { char[] t = new char[300]; return new String(t, 0, U.I.GetWindowTextW(w, t, t.length)); }
        /** Moves it; never changes the size or takes the keyboard. */
        static void put(Pointer w, int x, int y, boolean front) { U.I.SetWindowPos(w, null, x, y, 0, 0, front ? 0x0011 : 0x0015); }
    }
}
