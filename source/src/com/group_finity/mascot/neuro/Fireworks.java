package com.group_finity.mascot.neuro;

import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Fireworks over the desktop: each rocket and each burst has a small window of its own that lets every click through, so nothing as large as the screen has to be drawn. */
final class Fireworks {
    private Fireworks() {}
    private static final Logger log = Logger.getLogger(Fireworks.class.getName());
    static final int STEP = 33;
    /** Neuro's pink, Evil's red, Tutel's green, gold, light blue, violet. */
    static final int[][] HUES = {{255, 116, 176}, {255, 66, 70}, {120, 232, 132}, {255, 204, 96}, {116, 206, 255}, {190, 140, 255}};
    static final int BALL = 0, WILLOW = 1, RING = 2, HEART = 3;

    /** The sparks of one burst and the picture they leave behind: what was drawn fades from frame to frame, that makes the tails. */
    static final class Burst {
        final int size, kind; final int[] px; final double k; final int n; final double[] x, y, vx, vy, life, hot; final int[][] hue; int age = 0; final int last; private int xa, xb, ya, yb;                        // the part that has something in it
        final Random r;
        Burst(int kind, int[] hue, int[] second, double radius, Random r) {
            this.kind = kind; this.r = r; k = radius / 170; size = (int) (radius * 2.5) | 1; px = new int[size * size];
            n = kind == WILLOW ? 74 : kind == HEART ? 62 : kind == RING ? 78 : 124; x = new double[n]; y = new double[n]; vx = new double[n]; vy = new double[n]; life = new double[n]; hot = new double[n]; this.hue = new int[n][];
            double c = size / 2.0, tilt = r.nextDouble() * Math.PI, flat = 0.32 + 0.2 * r.nextDouble(); int longest = 0;
            for (int i = 0; i < n; i++) {
                x[i] = c; y[i] = c * 0.96; double a = r.nextDouble() * 2 * Math.PI, z = 2 * r.nextDouble() - 1, f = Math.sqrt(1 - z * z), s = 11.6 * k; boolean in = false;
                if (kind == HEART) { double t = 2 * Math.PI * i / n, m = Math.sin(t); vx[i] = s * 0.98 * m * m * m; vy[i] = -s * (13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t)) / 16.5; }
                else if (kind == RING && i < 46) { double t = 2 * Math.PI * i / 46, u = Math.cos(t), v = Math.sin(t) * flat; vx[i] = s * 1.08 * (u * Math.cos(tilt) - v * Math.sin(tilt)); vy[i] = s * 1.08 * (u * Math.sin(tilt) + v * Math.cos(tilt)); }
                else { in = kind == RING || kind == BALL && i % 5 < 2; double q = s * (in ? 0.56 : 1) * (0.93 + 0.1 * r.nextDouble()); if (kind == WILLOW) q = s * (0.62 + 0.36 * r.nextDouble()); vx[i] = q * f * Math.cos(a); vy[i] = q * f * Math.sin(a); }
                life[i] = (kind == WILLOW ? 62 : kind == HEART ? 46 : 38) + r.nextInt(kind == WILLOW ? 22 : 11); hot[i] = 1; this.hue[i] = in ? second : hue; longest = Math.max(longest, (int) life[i]);
            }
            xa = xb = ya = yb = size / 2;
            last = longest + (kind == WILLOW ? 26 : 16);
        }
        boolean over() { return age >= last; }
        void step() {
            int keep = kind == WILLOW ? 237 : 224; age++;
            for (int yy = Math.max(0, ya); yy <= yb; yy++) for (int i = yy * size + xa, to = yy * size + xb; i <= to; i++) { int p = px[i]; if (p == 0) continue; int a = (p >>> 24) * keep >> 8; if (a < 7) { px[i] = 0; continue; } px[i] = a << 24 | ((p >> 16 & 255) * keep >> 8) << 16 | ((p >> 8 & 255) * keep >> 8) << 8 | (p & 255) * keep >> 8; }
            if (age <= 2) for (int j = 1; j <= 9; j++) dot(size / 2.0, size * 0.48, (4 + (10 - j) * 5.2) * k, hue[0], 0.75, (0.03 + 0.055 * j) / age);         // a soft flash: brightest in the middle
            double drag = kind == WILLOW ? 0.945 : 0.927, g = (kind == HEART ? 0.012 : kind == WILLOW ? 0.105 : 0.055) * k;
            for (int i = 0; i < n; i++) {
                double f = age / life[i]; if (f >= 1) continue;
                double ox = x[i], oy = y[i]; vx[i] *= drag; vy[i] = vy[i] * drag + g; x[i] += vx[i]; y[i] += vy[i];
                double bright = f < 0.55 ? 1 : 1 - (f - 0.55) / 0.45, white = Math.max(0, 1 - f * 4.5); if (kind == WILLOW && f > 0.4) bright *= 0.45 + 0.55 * r.nextDouble(); else if (f > 0.7) bright *= 0.55 + 0.45 * r.nextDouble();
                int m = Math.max(1, (int) Math.ceil(Math.hypot(x[i] - ox, y[i] - oy) / 1.6)); double rad = (kind == WILLOW ? 1.4 : 2.05) * Math.max(0.8, k) * (1 - 0.35 * f);
                for (int j = 1; j <= m; j++) dot(ox + (x[i] - ox) * j / m, oy + (y[i] - oy) * j / m, rad, hue[i], white, bright);
            }
        }
        private void dot(double cx, double cy, double rad, int[] c, double white, double bright) {
            int x0 = (int) Math.floor(cx - rad - 1), x1 = (int) Math.ceil(cx + rad + 1), y0 = (int) Math.floor(cy - rad - 1), y1 = (int) Math.ceil(cy + rad + 1);
            if (x0 < 0 || y0 < 0 || x1 >= size || y1 >= size) return;
            if (x0 < xa) xa = x0; if (x1 > xb) xb = x1; if (y0 < ya) ya = y0; if (y1 > yb) yb = y1;
            for (int yy = y0; yy <= y1; yy++) for (int xx = x0; xx <= x1; xx++) {
                double d = Math.sqrt((xx - cx) * (xx - cx) + (yy - cy) * (yy - cy)), a = Math.max(0, Math.min(1, rad + 0.7 - d)) * bright; if (a <= 0.02) continue;
                int at = yy * size + xx, p = px[at], A = (int) (a * 255); if (A <= (p >>> 24)) continue;                       // the brighter one wins: nothing gets muddy where two meet
                px[at] = A << 24 | mix(c[0], white, A) << 16 | mix(c[1], white, A) << 8 | mix(c[2], white, A);
            }
        }
        private static int mix(int c, double white, int A) { return (int) (c + (255 - c) * white) * A / 255; }
    }

    /** What flies: first the rocket (its picture stays the same, only its place changes), then the burst. */
    static final class Shot {
        final Rectangle area; final int kind, x, top, from; final int[] hue, second; final double radius; final long born; Burst burst = null; Pane pane; boolean dead = false; final int climb;
        Shot(Rectangle area, int kind, int[] hue, int[] second, double radius, int x, int top, long born) { this.area = area; this.kind = kind; this.hue = hue; this.second = second; this.radius = radius; this.x = x; this.top = top; this.born = born; from = area.y + area.height - 60; climb = 780 + (int) (240.0 * (from - top) / Math.max(1, area.height)); }
    }
    /** A window; it is used again for the next one. */
    private static final class Pane {
        TranslucentWindow w; SmoothWindow s; boolean up = false;
        Pane() { if (Bubble.mockUnseen) return; w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } }
        void show(int[] px, int wide, int high, int x, int y, int alpha) {
            if (s == null) return;
            s.present(px, wide, high, x, y, alpha);
            if (!up) { up = true; w.asComponent().setBounds(x + SmoothWindow.shift, y, wide, high); w.asComponent().setVisible(true); s.present(px, wide, high, x, y, alpha); }
        }
        void hide() { if (up) { up = false; w.asComponent().setVisible(false); } }
        void close() { if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); } }
    }

    static final int TW = 13, TH = 96;
    /** The rocket: a bright head, a tail that goes out. */
    static int[] rocket(int[] hue) {
        int[] p = new int[TW * TH];
        for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) {
            double f = y / (double) TH, half = 2.6 * (1 - f) + 0.5, d = Math.abs(x - TW / 2), a = Math.max(0, Math.min(1, half + 0.6 - d)) * (1 - f) * (1 - f); if (y < 3) a *= (y + 1) / 4.0; if (a < 0.02) continue;
            double white = Math.max(0, 0.9 - f * 1.8); int A = (int) (a * 255); p[y * TW + x] = A << 24 | Burst.mix(hue[0], white, A) << 16 | Burst.mix(hue[1], white, A) << 8 | Burst.mix(hue[2], white, A);
        }
        return p;
    }

    private static Thread thread; private static volatile long until = 0; private static volatile boolean stop = false; private static volatile Rectangle sky; private static volatile boolean grand;
    /** For the tests: what can be seen in this frame, {picture, width, height, x, y, alpha}; how many went off; how long a frame took, in all and at most. */
    static volatile List<Object[]> seen = new ArrayList<Object[]>(); static volatile int bursts = 0; static volatile long spent = 0, frames = 0, worst = 0;
    static volatile long seed = 0;

    static boolean on() { Thread t = thread; return t != null && t.isAlive(); }
    /** Over this part of the desktop for so long; {@code big}: a thick one, with an ending. */
    static synchronized void start(Rectangle area, long ms, boolean big) {
        sky = new Rectangle(area); grand = big; until = System.currentTimeMillis() + ms; stop = false;
        if (on()) return;
        thread = new Thread(Fireworks::loop, "NeuroFireworks"); thread.setDaemon(true); thread.start();
    }
    static void stop() { stop = true; }

    private static void loop() {
        List<Shot> shots = new ArrayList<Shot>(); List<Pane> free = new ArrayList<Pane>(), all = new ArrayList<Pane>(); Random r = seed == 0 ? new Random() : new Random(seed); bursts = 0; spent = frames = worst = 0;
        try {
            long begun = System.currentTimeMillis(), next = begun, due = begun; int count = 0, side = r.nextInt(3);
            while (!stop) {
                long now = System.currentTimeMillis(), left = until - now;
                if (left > 900 && now >= next && shots.size() < (grand ? 8 : 5)) {
                    boolean end = grand && left < 5200; Rectangle a = sky; double k = Math.max(0.75, Math.min(2.2, a.height / 864.0));
                    int kind = count == 0 || end && count % 4 == 0 ? HEART : new int[]{BALL, BALL, RING, WILLOW, BALL, HEART, WILLOW, RING}[r.nextInt(8)], h = count == 0 ? 0 : kind == WILLOW ? 3 : kind == HEART ? r.nextInt(2) : r.nextInt(HUES.length), h2 = (h + 1 + r.nextInt(HUES.length - 1)) % HUES.length;
                    double radius = k * (count == 0 ? 165 : 112 + 62 * r.nextDouble()); side = (side + 1 + r.nextInt(2)) % 3; double fx = count == 0 ? 0.5 : (side + 0.5) / 3 + (r.nextDouble() - 0.5) * 0.26;
                    int edge = (int) (radius * 1.05), x = a.x + Math.max(edge, Math.min(a.width - edge, (int) (a.width * fx))), top = a.y + Math.max((int) (radius * 0.95), (int) (a.height * (0.17 + 0.25 * r.nextDouble())));
                    shots.add(new Shot(a, kind, HUES[h], HUES[h2], radius, x, top, now)); count++;
                    next = now + (end ? 190 + r.nextInt(180) : grand ? 420 + r.nextInt(620) : 700 + r.nextInt(800));
                }
                if (left <= 0 && shots.isEmpty()) break;
                List<Object[]> l = new ArrayList<Object[]>();
                for (Shot s : new ArrayList<Shot>(shots)) {
                    if (s.pane == null) { if (free.isEmpty()) { s.pane = new Pane(); all.add(s.pane); } else s.pane = free.remove(free.size() - 1); }
                    if (s.burst == null) {
                        double f = (now - s.born) / (double) s.climb;
                        if (f < 1) { double e = 1 - (1 - f) * (1 - f); int y = (int) (s.from + (s.top - s.from) * e), al = (int) (255 * Math.min(1, Math.min(f * 8, (1 - f) * 5 + 0.25))); boolean first = !s.pane.up || f < 0.08; int[] p = first || Bubble.mockUnseen ? rocket(s.hue) : null; s.pane.show(p, TW, TH, s.x - TW / 2, y, al); if (p != null) l.add(new Object[]{p, TW, TH, s.x - TW / 2, y, al}); continue; }
                        s.pane.hide(); s.burst = new Burst(s.kind, s.hue, s.second, s.radius, r); bursts++; boom(s.radius / 170, r);
                    }
                    s.burst.step();
                    if (s.burst.over()) { s.pane.hide(); free.add(s.pane); shots.remove(s); continue; }
                    int z = s.burst.size; s.pane.show(s.burst.px, z, z, s.x - z / 2, s.top - z / 2, 255); l.add(new Object[]{Bubble.mockUnseen ? s.burst.px.clone() : s.burst.px, z, z, s.x - z / 2, s.top - z / 2, 255});
                }
                seen = l; long took = System.currentTimeMillis() - now; spent += took; frames++; worst = Math.max(worst, took);
                due = Math.max(due + STEP, now + 5); Thread.sleep(Math.max(2, due - System.currentTimeMillis()));
            }
        } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.WARNING, "fireworks", t); }
        finally { seen = new ArrayList<Object[]>(); for (Pane p : all) p.close(); }
    }

    // ------------------------------------------------------------ the sound: far away and soft

    private static final Object[] KEYS = {new Object(), new Object(), new Object(), new Object(), new Object()}; private static int turn = 0;
    private static final byte[][] made = new byte[4][];
    private static void boom(double k, Random r) {
        if (!NeuroCfg.on("Voice") || Hush.silent()) return;
        final int i = r.nextInt(made.length); final Object key = KEYS[turn++ % KEYS.length];
        Brain.later(90, () -> { try { if (made[i] == null) made[i] = sound(i); AudioOut.playWavBytes(key, made[i]); } catch (Throwable t) { log.log(Level.FINE, "boom", t); } });
    }
    /** A dull thud and a little crackling after it. */
    static byte[] sound(int which) {
        final int rate = 22050, n = (int) (rate * 1.3); Random r = new Random(41 + which); double[] v = new double[n]; double a = 0, b = 0, deep = 52 + 7 * which;
        for (int i = 0; i < n; i++) { double t = i / (double) rate, w = 2 * r.nextDouble() - 1; a += (w - a) * 0.075; b += (a - b) * 0.12; v[i] = b * 2.6 * Math.exp(-t * 5.2) + 0.55 * Math.sin(2 * Math.PI * deep * t * (1 - 0.18 * t)) * Math.exp(-t * 8); v[i] *= Math.min(1, t / 0.004); }
        for (int c = 0; c < 46; c++) { int at = (int) (rate * (0.28 + 0.8 * r.nextDouble())), len = 60 + r.nextInt(90); double s = 0.05 * r.nextDouble(); for (int j = 0; j < len && at + j < n; j++) v[at + j] += (2 * r.nextDouble() - 1) * s * (1 - j / (double) len); }
        double most = 0; for (double x : v) most = Math.max(most, Math.abs(x));
        byte[] o = new byte[44 + 2 * n]; java.nio.ByteBuffer q = java.nio.ByteBuffer.wrap(o).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        q.put("RIFF".getBytes()).putInt(36 + 2 * n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(2 * rate).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(2 * n);
        for (double x : v) q.putShort((short) (x / most * 0.24 * 32767));
        return o;
    }
}
