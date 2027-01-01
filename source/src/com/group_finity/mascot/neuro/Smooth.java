package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.image.MascotImage;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import com.group_finity.mascot.win.WindowAlpha;
import java.awt.Component;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Smooth motion. The engine goes on thinking 25 times a second exactly as before; this class draws the mascots once per screen refresh
 * (60 times a second on most screens): it glides from one engine position to the next, also by parts of a pixel.
 * The drawings are always the original ones. Computed in-between drawings were tried and taken out again: a leg that goes behind the other one
 * cannot be computed from two flat pictures, it melts away and grows out again somewhere else. Walking and running have a drawing of their own
 * for every engine step instead (tools_src/draw).
 * To know where a mascot is going, everything is shown one engine step (46 ms) late, except a mascot that hangs on the mouse.
 */
public final class Smooth {
    private static final Logger log = Logger.getLogger(Smooth.class.getName());
    static final double STEP = 40, LAG = 46;
    /** Further than this in one engine step (pixels) is not a movement but a new place. */
    static final double JUMP = 220;

    private static final Map<Mascot, Pet> pets = new ConcurrentHashMap<Mascot, Pet>();
    private static final Object wake = new Object();
    private static boolean dirty = false;
    private static Thread thread;
    private static volatile boolean broken = false;
    private static volatile boolean on = true;
    private static double onAt = -1e9, retryAt = 0;
    private static long drawnThen = 0;
    private static int refusals = 0;

    // the engine's clock, with the small delays of the tick thread evened out
    private static final long T0 = System.nanoTime();
    private static long step = 0;
    private static double stepAt = -1e9, stepBegan = -1e9;

    /** Test hooks: where the mouse is; every picture that was handed to Windows ({ms, mascot, x, y, which drawing, cost in ms}). */
    static volatile Point mockCursor = null;
    static volatile List<double[]> trace = null;
    static volatile long drawn = 0, late = 0;
    static volatile boolean failNext = false;
    static volatile List<int[]> shots = null;
    static volatile Mascot shotOf = null;

    private Smooth() {}

    /** What the engine wanted to show after one step. */
    private static final class Snap {
        double t;
        int x, y, alpha, offX, offY;
        MascotImage img;
        boolean look, drag, through;

        boolean same(Snap o) {
            return o != null && x == o.x && y == o.y && alpha == o.alpha && img == o.img && look == o.look && drag == o.drag && through == o.through;
        }
    }

    private static final class Pet {
        final Mascot m;
        final SmoothWindow win;
        // written by the engine's thread; guarded by "ring"
        final Snap[] ring = new Snap[8];
        int count = 0;
        long atStep = -1;
        double lastChange = -1e9;
        boolean off = false;
        // the drawing; guarded by "this"
        boolean held = false, through; boolean hid;
        double fadeAt = -1e9, fadeLen = 1, fadeX, fadeY, dx, dy;
        int[] px, canvas;                                         // px = what was drawn last
        int alpha, capW = 0, capH = 0, errors = 0;
        // for everybody
        volatile double shownX, shownY;
        volatile int left, top;
        volatile boolean shown = false;

        Pet(Mascot m, SmoothWindow win) { this.m = m; this.win = win; }

        Snap last() { return count == 0 ? null : ring[(count - 1) & 7]; }
    }

    // ------------------------------------------------------------------ the engine's side

    static double now() { return (System.nanoTime() - T0) / 1e6; }

    private static boolean enabled() {
        double t = now();
        if (t - onAt > 400) { onAt = t; on = NeuroCfg.on("Smooth"); if (broken && t > retryAt) broken = false; }
        return on && !broken;
    }

    /** Windows does not take the pictures: the original way for 1 minute, then another try; 2, 4 ... 32 minutes when it goes on like that. */
    private static synchronized void giveUp(Throwable why) {
        if (broken) return;
        if (drawn - drawnThen > 3000) refusals = 0;               // it had worked in the meantime
        drawnThen = drawn;
        retryAt = now() + (60000L << Math.min(5, refusals++));
        broken = true;
        log.log(Level.WARNING, "smooth motion does not work right now, drawing the original way", why);
    }

    static boolean active(Mascot m) { return pets.containsKey(m); }

    /** Called by the engine instead of moving and repainting the window. False: draw it the original way. */
    public static boolean show(Mascot m, TranslucentWindow w) {
        if (!Desktop.WIN || !enabled()) { gone(m); return false; }
        try {
            Component c = w.asComponent();
            Pet p = pets.get(m);
            if (p == null) {
                if (!c.isDisplayable()) c.setBounds(m.getBounds());
                SmoothWindow s = SmoothWindow.of(w);
                if (s == null) { giveUp(null); return false; }
                p = new Pet(m, s);
                pets.put(m, p);
            }
            boolean changed = push(p, m, WindowAlpha.get(w));
            if (!c.isVisible()) { draw(p, Double.MAX_VALUE, now()); c.setVisible(true); }          // the picture is there before the window is
            if (changed) wake();
            return true;
        } catch (Throwable t) {
            giveUp(t);
            gone(m);
            return false;
        }
    }

    /** The mascot shows nothing for the moment. */
    public static void hidden(Mascot m) {
        Pet p = pets.get(m);
        if (p != null) { synchronized (p.ring) { p.count = 0; p.shown = false; } Replay.gone(m); }
    }

    /** The mascot is gone, or it is drawn the original way again. */
    public static void gone(Mascot m) {
        if (pets.isEmpty()) return;
        Pet p = pets.remove(m);
        if (p == null) return;
        synchronized (p.ring) { p.off = true; }
        p.shown = false;
        Replay.gone(m);
        p.win.close();
    }

    /** Everybody is drawn once more: they wear something else now. */
    static void refresh() { if (!pets.isEmpty()) wake(); }

    private static void wake() {
        synchronized (wake) {
            dirty = true;
            if (thread == null || !thread.isAlive()) {
                thread = new Thread("Neuro-Smooth") { @Override public void run() { loop(); } };
                thread.setDaemon(true);
                thread.setPriority(Thread.MAX_PRIORITY - 1);
                thread.start();
            }
            wake.notifyAll();
        }
    }

    /** Remembers what the engine wants to show now. True when it is something new. */
    private static boolean push(Pet p, Mascot m, int alpha) {
        double now = now();
        if (p.atStep >= step || now - stepBegan > STEP / 2) {     // this mascot had its turn in the current step already: a new one has begun
            step++;
            stepBegan = now;
            double off = now - (stepAt + STEP);
            stepAt = Math.abs(off) > STEP ? now : stepAt + STEP + off * 0.1;
        }
        p.atStep = step;
        Snap s = new Snap();
        s.t = stepAt; s.x = m.getAnchor().x; s.y = m.getAnchor().y; s.img = m.getImage(); s.look = m.isLookRight(); s.alpha = alpha;
        s.through = NeuroExtras.isClickThrough();
        s.drag = m.isDragging();
        if (s.drag) { s.offX = s.x - m.getEnvironment().getCursor().getX(); s.offY = s.y - m.getEnvironment().getCursor().getY(); }
        synchronized (p.ring) {
            Snap o = p.last();
            if (o != null && s.t <= o.t) s.t = o.t + 1;
            if (o != null && s.t - o.t > 60) o.t = s.t - STEP;    // it was paused
            boolean changed = !s.same(o);
            p.ring[p.count++ & 7] = s;
            if (p.count > 1 << 20) p.count = 8 + (p.count & 7);
            if (changed) p.lastChange = s.t;
            return changed;
        }
    }

    // ------------------------------------------------------------------ what others need to know

    /** Where the mascot's current picture is on the screen right now. */
    static Rectangle bounds(Mascot m) {
        Rectangle b = m.getBounds();
        Pet p = pets.get(m);
        if (p != null && p.shown) b.translate((int) Math.round(p.shownX) - m.getAnchor().x, (int) Math.round(p.shownY) - m.getAnchor().y);
        return b;
    }

    /** A mouse event as the engine expects it: the place in the mascot's picture (its window is a little larger now). */
    public static MouseEvent inPicture(Mascot m, MouseEvent e) {
        Pet p = pets.get(m);
        MascotImage i = m.getImage();
        if (p == null) { int[] o = worn.get(m); return o == null ? e : new MouseEvent(e.getComponent(), e.getID(), e.getWhen(), e.getModifiers(), e.getX() - o[0], e.getY() - o[1], e.getXOnScreen(), e.getYOnScreen(), e.getClickCount(), e.isPopupTrigger(), e.getButton()); }
        if (!p.shown || i == null) return e;
        int x = p.left + e.getX() - ((int) Math.round(p.shownX) - i.getCenter().x), y = p.top + e.getY() - ((int) Math.round(p.shownY) - i.getCenter().y);
        return new MouseEvent(e.getComponent(), e.getID(), e.getWhen(), e.getModifiers(), x, y, e.getXOnScreen(), e.getYOnScreen(), e.getClickCount(), e.isPopupTrigger(), e.getButton());
    }

    /** For the original way of drawing (smooth motion switched off, or not there: Linux): her picture with what she wears on it, for a window that is larger by ox and oy at the left and the top. */
    public static final class Worn { public BufferedImage image; public int ox, oy, w, h; }
    private static final Map<Mascot, int[]> worn = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<Mascot, int[]>());      // so much larger is her window now
    /** Null: the picture as it is. Called by the engine in every step. */
    public static Worn worn(Mascot m) {
        Worn o = null;
        try {
            MascotImage i = m.getImage();
            if (i != null && Wear.any(m)) { int[] px = original(i); Wear.Look l = px == null ? null : Wear.dress(m, i, m.isLookRight(), px, i.getSize().width, i.getSize().height); if (l != null) o = l.whole(); }
        } catch (Throwable t) { log.log(Level.FINE, "worn", t); }
        if (o == null) worn.remove(m); else worn.put(m, new int[]{o.ox, o.oy});
        return o;
    }

    // ------------------------------------------------------------------ the drawing side

    private static void loop() {
        double frame = now(), period = 1000 / 60.0, cost = 0;
        double[] beats = new double[15];                          // the screen's own rhythm: the time between two refreshes
        double beat = -1, refresh = 1000 / 60.0;
        int quick = 0, frames = 0, seen = 0;
        boolean blind = false, half = false;                      // blind: Windows does not tell when the screen was drawn
        while (true) {
            boolean busy = false;
            double t0 = now();
            for (Pet p : pets.values()) busy |= draw(p, frame - LAG, frame);
            cost = cost * 0.95 + (now() - t0) * 0.05;
            if (!busy) {
                synchronized (wake) {
                    if (!dirty) { try { wake.wait(5000); } catch (InterruptedException e) { return; } }
                    dirty = false;
                }
                frame = now();
                beat = -1;
                continue;
            }
            if (frames++ % 120 == 0) half = cost > 8 || Perf.cpuBusy() || Desktop.foregroundFullscreen();        // leave the computer to the game
            if (blind && frames % 600 == 0) { blind = false; quick = 0; }
            int every = Math.max(1, (int) (1000 / 60.0 / refresh + 0.2));                                        // faster screens: 60 to 90 pictures a second are enough
            for (int k = half ? every * 2 : every; k > 0 && !blind; k--) {
                double before = now(), after;
                if (!SmoothWindow.waitForScreen()) blind = true;
                after = now();
                quick = after - before < 1.5 ? quick + 1 : 0;
                if (quick > 30) blind = true;                     // it returns at once: screen off, remote desktop ...
                if (beat >= 0) {
                    beats[seen++ % beats.length] = after - beat;
                    if (seen % beats.length == 0) { double[] s = beats.clone(); Arrays.sort(s); refresh = Math.max(2, s[s.length / 2]); }
                }
                beat = after;
            }
            double span = period * (half ? 2 : 1);
            if (blind) { try { Thread.sleep(Math.max(1, Math.round(frame + span - now()))); } catch (InterruptedException e) { return; } }
            double now = now(), off = now - (frame + span);
            if (Math.abs(off) > period * 0.7) frame = now;
            else { frame += span + off * 0.15; period = Math.max(10, Math.min(20, period + off * 0.01)); }
        }
    }

    private static Point cursor() {
        if (mockCursor != null) return mockCursor;
        PointerInfo i = MouseInfo.getPointerInfo();
        return i == null ? null : i.getLocation();
    }

    /** Draws the mascot as it was at the time "at". True when there is more to come. */
    private static boolean draw(Pet p, double at, double frame) {
        synchronized (p) {
            Snap a, b = null, z;
            boolean more;
            synchronized (p.ring) {
                if (p.off || p.count == 0) return false;
                z = p.last();
                int i = p.count - 1, oldest = Math.max(0, p.count - 8);
                while (i > oldest && p.ring[i & 7].t > at) i--;
                a = p.ring[i & 7];
                if (i < p.count - 1) b = p.ring[(i + 1) & 7];
                more = at < p.lastChange;
            }
            double x = a.x, y = a.y;
            int alpha = a.alpha;
            if (b != null && at > a.t) {
                double f = Math.min(1, (at - a.t) / (b.t - a.t));
                if (Math.abs(b.x - a.x) <= JUMP && Math.abs(b.y - a.y) <= JUMP) { x += (b.x - a.x) * f; y += (b.y - a.y) * f; }
                alpha += (int) Math.round((b.alpha - a.alpha) * f);
            } else if (b == null && at > a.t + 1 && at < a.t + 30 && p.lastChange == a.t) late++;      // the engine is behind: the mascot stands still for a moment
            // on the mouse: exactly where the mouse is now
            Point c = z.drag ? cursor() : null;
            if (c != null) { x = c.x + z.offX; y = c.y + z.offY; more = true; }
            if ((c != null) != p.held) {
                p.held = c != null;
                double gx = p.shown ? p.shownX - x : 0, gy = p.shown ? p.shownY - y : 0;
                boolean near = Math.abs(gx) <= JUMP && Math.abs(gy) <= JUMP;
                p.fadeX = near ? gx : 0; p.fadeY = near ? gy : 0; p.fadeAt = frame; p.fadeLen = p.held ? 70 : 120;
            }
            if (frame < p.fadeAt + p.fadeLen) {
                double k = 1 - (frame - p.fadeAt) / p.fadeLen;
                k = k * k * (3 - 2 * k);
                x += p.fadeX * k; y += p.fadeY * k;
                more = true;
            }
            // which picture
            int[] px = original(a.img);
            if (px == null) return more;
            int w = a.img.getSize().width, h = a.img.getSize().height, ox = 0, oy = 0;
            Wear.Look hat = Wear.dress(p.m, a.img, a.look, px, w, h);                    // with a hat on it is a little larger
            if (hat != null) { px = hat.px; w = hat.w; h = hat.h; ox = hat.ox; oy = hat.oy; }
            double dx = Math.rint((x - a.img.getCenter().x - ox) * 16) / 16, dy = Math.rint((y - a.img.getCenter().y - oy) * 16) / 16;
            Hide.View hid = Hide.view(p.m);                                              // hide and seek
            if (hid != null) { dy = Math.rint((dy + hid.down) * 16) / 16; more = true; }
            boolean moved = !p.shown || x != p.shownX || y != p.shownY || px != p.px, same = p.shown && px == p.px
                && hid == null && !p.hid && dx == p.dx && dy == p.dy && alpha == p.alpha && a.through == p.through;
            if (same) { p.shownX = x; p.shownY = y; return more; }
            double t0 = now();
            // the window lies on a coarse grid: it does not have to move for every pixel, and at 125 to 250 % there is nothing for Windows to round
            int left = Math.floorDiv((int) Math.floor(dx) - 1, 4) * 4, top = Math.floorDiv((int) Math.floor(dy) - 1, 4) * 4;
            if (w + 7 > p.capW || h + 7 > p.capH) {
                p.capW = Math.max(p.capW, (w + 22) / 16 * 16);
                p.capH = Math.max(p.capH, (h + 22) / 16 * 16);
                p.canvas = new int[p.capW * p.capH];
            }
            compose(px, w, h, dx - left, dy - top, p.canvas, p.capW, p.capH);
            p.hid = hid != null;
            if (hid != null) Hide.cut(hid, p.canvas, p.capW, p.capH, left, top);
            boolean ok = false;
            try { ok = !failNext && p.win.present(p.canvas, p.capW, p.capH, left, top, alpha); } catch (Throwable t) { log.log(Level.FINE, "present", t); }
            if (!ok) {
                synchronized (p.ring) { if (p.off) return false; }
                if (++p.errors > 40) giveUp(null);
                return !broken;
            }
            p.errors = 0;
            p.px = px; p.dx = dx; p.dy = dy; p.alpha = alpha; p.through = a.through;
            p.shownX = x; p.shownY = y; p.left = left; p.top = top; p.shown = true;
            drawn++;
            Replay.saw(p.m, a.img, a.look, dx + ox, dy + oy, alpha);
            List<double[]> tr = trace;
            if (tr != null) tr.add(new double[]{frame, System.identityHashCode(p.m), x, y, System.identityHashCode(a.img), now() - t0});
            List<int[]> sh = shots;
            if (sh != null && p.m == shotOf) { int[] one = new int[4 + p.canvas.length]; one[0] = left; one[1] = top; one[2] = p.capW; one[3] = p.capH; System.arraycopy(p.canvas, 0, one, 4, p.canvas.length); sh.add(one); }
            if (moved) Brain.follow(p.m);
            return more;
        }
    }

    // ------------------------------------------------------------------ pixels

    private static final Map<MascotImage, int[]> originals = new LinkedHashMap<MascotImage, int[]>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;
        @Override protected boolean removeEldestEntry(Map.Entry<MascotImage, int[]> e) { return size() > 360; }
    };

    /** The pixels of an engine picture, exactly as the original window shows them. */
    static int[] original(MascotImage i) {
        synchronized (originals) {
            int[] p = originals.get(i);
            if (p == null) {
                BufferedImage b = Bubble.managed(i.getImage());
                if (b == null) return null;
                int w = b.getWidth(), h = b.getHeight();
                p = b.getRGB(0, 0, w, h, null, 0, w);
                for (int k = 0; k < p.length; k++) if (p[k] >>> 24 == 0) p[k] = 0;
                originals.put(i, p);
            }
            return p;
        }
    }

    private static int[] rowPass = new int[0];                    // guarded by "composing"
    private static final Object composing = new Object();

    /** Puts src (w x h, premultiplied) with its corner at px, py into an otherwise empty dst; parts of a pixel are resampled. */
    static void compose(int[] src, int w, int h, double px, double py, int[] dst, int dw, int dh) {
        Arrays.fill(dst, 0);
        int ix = (int) Math.floor(px), iy = (int) Math.floor(py);
        double fx = px - ix, fy = py - iy;
        synchronized (composing) {
            int[] s = src;
            int sw = w, sx = ix;
            if (fx > 0) {                                         // sideways: one pixel wider on the left, two on the right
                sw = w + 3; sx = ix - 1;
                if (rowPass.length < sw * h) rowPass = new int[sw * h];
                int[] k = weights(1 - fx);
                for (int y = 0; y < h; y++) {
                    int o = y * w, q = y * sw, p0, p1 = 0, p2 = 0, p3 = 0;
                    for (int x = 0; x < sw; x++) {                // the new pixel x lies between the old ones x-2 and x-1
                        p0 = p1; p1 = p2; p2 = p3;
                        p3 = x < w ? src[o + x] : 0;
                        rowPass[q + x] = p0 == p1 && p1 == p2 && p2 == p3 ? p1 : mix(p0, p1, p2, p3, k);
                    }
                }
                s = rowPass;
            }
            if (fy > 0) {
                int[] k = weights(1 - fy);
                for (int y = -1; y < h + 2; y++) {
                    int ty = iy + y;
                    if (ty < 0 || ty >= dh) continue;
                    int q = ty * dw;
                    for (int x = 0; x < sw; x++) {
                        int tx = sx + x;
                        if (tx < 0 || tx >= dw) continue;
                        int p0 = at(s, sw, h, x, y - 2), p1 = at(s, sw, h, x, y - 1), p2 = at(s, sw, h, x, y), p3 = at(s, sw, h, x, y + 1);
                        dst[q + tx] = p0 == p1 && p1 == p2 && p2 == p3 ? p1 : mix(p0, p1, p2, p3, k);
                    }
                }
            } else {
                for (int y = 0; y < h; y++) {
                    int ty = iy + y;
                    if (ty < 0 || ty >= dh) continue;
                    int q = ty * dw, o = y * sw;
                    for (int x = 0; x < sw; x++) {
                        int tx = sx + x;
                        if (tx >= 0 && tx < dw) dst[q + tx] = s[o + x];
                    }
                }
            }
        }
    }

    private static int at(int[] s, int w, int h, int x, int y) { return y < 0 || y >= h ? 0 : s[y * w + x]; }

    /** How strongly the edges are kept (0.5 = Catmull-Rom). With 0.9 a moving mascot stays about as sharp between two pixels as on them, so it does not shimmer. */
    private static final double KEEN = 0.9;

    /** Cubic weights (sum 4096) for the place t between the second and the third of four neighbours. */
    static int[] weights(double t) {
        double t2 = t * t, t3 = t2 * t;
        int a = (int) Math.round(-KEEN * (t3 - 2 * t2 + t) * 4096), b = (int) Math.round(((2 - KEEN) * t3 - (3 - KEEN) * t2 + 1) * 4096), d = (int) Math.round(-KEEN * (t2 - t3) * 4096);
        return new int[]{a, b, 4096 - a - b - d, d};
    }

    private static int mix(int p0, int p1, int p2, int p3, int[] k) {
        int k0 = k[0], k1 = k[1], k2 = k[2], k3 = k[3];
        int a = (p0 >>> 24) * k0 + (p1 >>> 24) * k1 + (p2 >>> 24) * k2 + (p3 >>> 24) * k3 + 2048 >> 12;
        if (a <= 0) return 0;
        if (a > 255) a = 255;
        int r = (p0 >> 16 & 255) * k0 + (p1 >> 16 & 255) * k1 + (p2 >> 16 & 255) * k2 + (p3 >> 16 & 255) * k3 + 2048 >> 12;
        int g = (p0 >> 8 & 255) * k0 + (p1 >> 8 & 255) * k1 + (p2 >> 8 & 255) * k2 + (p3 >> 8 & 255) * k3 + 2048 >> 12;
        int b = (p0 & 255) * k0 + (p1 & 255) * k1 + (p2 & 255) * k2 + (p3 & 255) * k3 + 2048 >> 12;
        if (r < 0) r = 0; else if (r > a) r = a;
        if (g < 0) g = 0; else if (g > a) g = a;
        if (b < 0) b = 0; else if (b > a) b = a;
        return a << 24 | r << 16 | g << 8 | b;
    }
}
