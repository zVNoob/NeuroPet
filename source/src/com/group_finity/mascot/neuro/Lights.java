package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The stage lights while they sing: they come down from the top of the screen, turn to the one who sings and flash by turns, left and right, on the beat; Neuro's in shades of pink, Evil's in red.
 * The lamp is a drawing of the user's (ui/lamp_*.png, tools_src/draw2/put_lamp.py). One window for the lamp, one for its light; both let every click through and lie behind the singers.
 */
final class Lights {
    private Lights() {}
    private static final Logger log = Logger.getLogger(Lights.class.getName());
    /** Neuro: strong and light pink; Evil: bright and dark red. */
    private static final int[][] NEURO = {{255, 92, 158}, {255, 158, 214}}, EVIL = {{255, 38, 48}, {206, 16, 52}};
    /** The drawings are twice as large as they are shown; in their pixels: the axis the lamp turns on, the middle of its glass. */
    private static final double K = 0.2257, AXX = (1042 - 505) * K, AXY = (991 - 110) * K, GLX = (902 - 505) * K, GLY = (1279 - 110) * K, ANGLE = Math.atan2(GLY - AXY, GLX - AXX);

    static final class Lamp {
        final Mascot who; final int side, index; final boolean evil;                               // side: -1 left of her (it is seen in a mirror), 1 right
        int x, top, tx, ty, still;                                                                 // where it hangs; where it shines; for how long she has stood there
        Part body, beam;
        int drawnBody = -1, drawnBeam = -1, nx, ny; double seen, level; boolean bare;
        /** Its pictures, made beforehand: the light for each step of the swing; the lamp for each step and each strength of the kick. */
        Beam[] beams; Rectangle[] places;
        @SuppressWarnings("unchecked") final java.lang.ref.SoftReference<Pic>[] bodies = new java.lang.ref.SoftReference[STEPS * KICKS];      // (Java may throw them away when it needs the room; then they are drawn again)
        Lamp(Mascot who, int side, int index) { this.who = who; this.side = side; this.index = index; evil = "Eviling".equals(Brain.base(who.getImageSet())); }
    }
    /** Of every row only the piece that has something in it: most of these pictures is empty, whole ones took more than 100 MB while two of them sang. */
    private static class Rows {
        final int w, h; final int[] from, at;
        Rows(int w, int h, java.util.function.IntPredicate full) {
            this.w = w; this.h = h; from = new int[h]; at = new int[h + 1];
            for (int y = 0; y < h; y++) { int a = 0, b = w; while (a < b && !full.test(y * w + a)) a++; while (b > a && !full.test(y * w + b - 1)) b--; from[y] = a; at[y + 1] = at[y] + b - a; }
        }
    }
    static final class Beam extends Rows {
        final short[] v;
        Beam(short[] px, int w, int h) { super(w, h, i -> px[i] != 0); v = new short[at[h]]; for (int y = 0; y < h; y++) System.arraycopy(px, y * w + from[y], v, at[y], at[y + 1] - at[y]); }
        /** In a colour, on this paper (or on a larger one when it is too small). */
        int[] paint(int[] hue, int[] o) {
            if (o == null || o.length < w * h) o = new int[w * h]; else java.util.Arrays.fill(o, 0, w * h, 0);
            for (int y = 0; y < h; y++) for (int i = at[y], to = y * w + from[y]; i < at[y + 1]; i++, to++) o[to] = colour(v[i], hue);
            return o;
        }
    }
    static final class Pic extends Rows {
        final int[] v;
        Pic(int[] px, int w, int h) { super(w, h, i -> px[i] != 0); v = new int[at[h]]; for (int y = 0; y < h; y++) System.arraycopy(px, y * w + from[y], v, at[y], at[y + 1] - at[y]); }
        int[] paint(int[] o) { java.util.Arrays.fill(o, 0); for (int y = 0; y < h; y++) System.arraycopy(v, at[y], o, y * w + from[y], at[y + 1] - at[y]); return o; }
    }
    /** What goes to the windows is put together here, one after the other (only the thread of the lights uses it). */
    private static int[] paper; private static final int[] sheet = new int[190 * 200];           // BODY_W x BODY_H
    /** A window and what is in it. */
    private static final class Part {
        final TranslucentWindow w; final SmoothWindow s; int[] px; Rectangle at = new Rectangle(); int alpha = -1; boolean fresh, up;
        Part() { w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } }
        void put(int alpha) { up = true;
            if (s == null || px == null) return;
            if (!fresh && alpha == this.alpha) return;
            s.present(fresh ? px : null, at.width, at.height, at.x, at.y, alpha);
            fresh = false; this.alpha = alpha;
            if (!w.asComponent().isVisible()) { w.asComponent().setBounds(at); w.asComponent().setVisible(true); s.present(px, at.width, at.height, at.x, at.y, alpha); }
        }
        void hide() { up = false; if (w.asComponent().isVisible()) w.asComponent().setVisible(false); }
        /** Its window right behind hers. */
        void s_(Mascot m) { if (s != null) Songs.behind(s.handle(), m); }
        void close() { if (s != null) s.close(); try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); } }
    }

    // ------------------------------------------------------------------ how it looks

    private static final java.util.Map<String, BufferedImage> art = new java.util.HashMap<String, BufferedImage>();
    private static BufferedImage art(String n) {
        BufferedImage b = art.get(n);
        if (b == null) try { b = javax.imageio.ImageIO.read(new java.io.File("./ui/" + n + ".png")); art.put(n, b); } catch (Exception e) { return null; }
        return b;
    }

    static final int BODY_W = 190, BODY_H = 200, BARE = 142;                                                    // the window of a lamp; it hangs in the middle of its upper edge
    /** Half the size of the drawing. The lamp hangs at (BODY_W/2, 0) and turns by "turn". */
    static BufferedImage body(boolean evil, int side, double turn, double kick) {
        BufferedImage o = new BufferedImage(BODY_W, BODY_H, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = o.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        String n = evil ? "lamp_e_" : "lamp_n_";
        for (String p : new String[]{"back", "head", "front"}) {
            BufferedImage b = art(n + p);
            if (b == null) continue;
            AffineTransform t = new AffineTransform();
            t.translate(BODY_W / 2.0, 0); t.scale((side < 0 ? -0.5 : 0.5) * (1 - 0.05 * kick), 0.5 * (1 + 0.07 * kick)); t.translate(-AXX, 0);
            if (p.equals("head")) t.rotate(turn, AXX, AXY);
            g.drawImage(b, t, null);
            if (p.equals("head") && kick > 0) {                                                     // the glass lights up
                double[] c = glass(turn, side); float x = (float) (BODY_W / 2.0 + c[0] * (1 - 0.05 * kick)), y = (float) (c[1] * (1 + 0.07 * kick)), rad = (float) (20 + 14 * kick);
                int[] h = (evil ? EVIL : NEURO)[0];
                g.setPaint(new java.awt.RadialGradientPaint(x, y, rad, new float[]{0, 0.45f, 1}, new java.awt.Color[]{new java.awt.Color(255, 255, 255, (int) (235 * kick)), new java.awt.Color((h[0] + 255) / 2, (h[1] + 255) / 2, (h[2] + 255) / 2, (int) (150 * kick)), new java.awt.Color(h[0], h[1], h[2], 0)}));
                g.fill(new java.awt.geom.Ellipse2D.Float(x - rad, y - rad, 2 * rad, 2 * rad));
            }
        }
        g.dispose();
        return o;
    }
    /** How far the lamp has to turn so that it shines from where it hangs to there. */
    static double turn(int dx, int dy, int side) { double a = Math.atan2(dy - AXY / 2, side < 0 ? -dx : dx) - ANGLE; return Math.max(-0.75, Math.min(0.75, a)); }
    /** The middle of the glass, from the place it hangs at. */
    static double[] glass(double turn, int side) { double x = GLX - AXX, y = GLY - AXY, c = Math.cos(turn), s = Math.sin(turn); return new double[]{(x * c - y * s) / 2 * side, (AXY + x * s + y * c) / 2}; }

    /** The light from (gx,gy) to a spot on the floor round (tx,floor), as a picture whose left upper corner is at "at": how strong and how white it is (a byte each, that needs half the memory). */
    static short[] beam(double gx, double gy, int tx, int floor, Rectangle at) {
        final double R = 86, RY = 13, aimY = floor - 6, L = Math.hypot(tx - gx, aimY - gy), ux = (tx - gx) / L, uy = (aimY - gy) / L;
        int x0 = (int) Math.floor(Math.min(gx - 24, tx - R - 26)), x1 = (int) Math.ceil(Math.max(gx + 24, tx + R + 26)), y0 = (int) Math.floor(gy - 22), y1 = floor + 8;
        at.setBounds(x0, y0, x1 - x0, y1 - y0);
        int w = at.width, h = at.height;
        short[] px = new short[w * h];
        java.util.Random r = new java.util.Random(5);
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            double x = i + x0 + 0.5 - gx, y = j + y0 + 0.5 - gy, s = x * ux + y * uy, d = Math.abs(x * uy - y * ux), a = 0, white = 0;
            if (d > R * 1.4 && j < h - 40) continue;                                                // far from the light: nothing
            if (s > 0) {
                double half = 11 + (R - 14) * Math.min(1.1, s / L), q = d / half, down = Math.max(0, Math.min(1, (aimY + 7 - (j + y0)) / 14.0));
                if (q < 1.25) { double e = q < 0.72 ? 1 : Math.max(0, 1 - (q - 0.72) / 0.53); e = e * e * (3 - 2 * e); a = 0.40 * e * (1 - 0.42 * Math.min(1, s / L)) * down * Math.min(1, s / 10); white = 0.32 * Math.max(0, 1 - q * 1.6) * (1 - s / L); }
            }
            double pool = 9;
            if (j + y0 > floor - 26) { double p = (i + x0 + 0.5 - tx) / R, q = (j + y0 + 0.5 - (floor - 5)) / RY; pool = Math.sqrt(p * p + q * q); }
            if (pool < 1.12) { double e = Math.max(0, Math.min(1, (1.12 - pool) / 0.5)); a = Math.max(a, 0) + (1 - a) * 0.34 * e * e * (3 - 2 * e); }
            double glow = Math.sqrt(x * x + y * y) / 21;                                                    // the glass shines
            if (glow < 1) { double e = (1 - glow) * (1 - glow); a = a + (1 - a) * 0.8 * e; white = Math.max(white, 0.7 * e); }
            if (a <= 0.002) continue;
            px[j * w + i] = (short) ((int) Math.min(255, a * 255 + r.nextDouble()) << 8 | (int) (Math.max(0, Math.min(1, white)) * 255));
        }
        return px;
    }
    /** The same in a colour. */
    static int[] paint(short[] s, int[] hue, int[] o) {
        if (o == null || o.length != s.length) o = new int[s.length];
        for (int i = 0; i < s.length; i++) o[i] = colour(s[i], hue);
        return o;
    }
    private static int colour(short s, int[] hue) {
        int A = s >> 8 & 255, w = s & 255, c = A << 24;
        if (A > 0) for (int n = 0; n < 3; n++) c |= (hue[n] * 255 + (255 - hue[n]) * w) * A / 65025 << (16 - 8 * n);
        return c;
    }

    /** How bright a lamp is at this beat: they take turns, each beat one of them; at the loud places the other one does not go down so far. */
    static double level(double beat, int index, boolean loud, boolean sings) {
        double b = ((beat - index) % 2 + 2) % 2, on = b < 0.12 ? b / 0.12 : Math.exp(-(b - 0.12) * 1.5), low = loud ? 0.34 : 0.22;
        if (b < 0.12) on = Math.max(on, Math.exp(-1.88 * 1.5) * (1 - b / 0.12));
        return (low + (1 - low) * on) * (sings ? 1 : 0.45);
    }
    /** Each lamp has its own shade, so the colour changes with the lamp whose turn it is. */
    static int[] hue(boolean evil, int index) { return (evil ? EVIL : NEURO)[index & 1]; }

    // the little dance of a lamp, two beats long: at its beat it swings to her with a kick and flashes, then it swings slowly away again while the other one comes
    static final int STEPS = 15, KICKS = 6, WAY = 116;                                               // WAY: how far its light goes from her
    private static double soft(double x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }
    static int step(double beat, int index, boolean loud) {
        double b = ((beat - index) % 2 + 2) % 2, away = b < 0.3 ? 1 - soft(b / 0.3) : b < 0.6 ? 0 : soft((b - 0.6) / 1.35);
        return (int) Math.round(away * (loud ? 1 : 0.75) * (STEPS - 1));
    }
    static int kick(double beat, int index, boolean loud) {
        double b = ((beat - index) % 2 + 2) % 2, k = b < 0.1 ? b / 0.1 : Math.exp(-(b - 0.1) * 3);
        return (int) Math.round(k * (loud ? 1 : 0.6) * (KICKS - 1));
    }
    /** Where its light falls at this step: from her outwards, to the side the lamp hangs on. */
    static int spot(int tx, int side, int step) { return tx + side * WAY * step / (STEPS - 1); }

    // ------------------------------------------------------------------ while the song goes on

    private static Thread thread;
    static volatile boolean trouble;                                                                // for the tests: as if the memory were full, once
    /** Test hook: how many lamps can be seen themselves. */
    static volatile int bodies = 0;
    static volatile int seen;                                                                       // for the tests: lamps that are on

    static boolean on() { return NeuroCfg.on("SongLights") && !Brain.eco(); }

    /** The song begins (or there is another one). */
    static synchronized void start() {
        if (!on() || thread != null && thread.isAlive()) return;
        thread = new Thread("Neuro-Lights") { @Override public void run() {
            for (int go = 0; go < 5; go++) try { loop(); return; }
            catch (OutOfMemoryError e) { seen = 0; paper = null; log.log(Level.WARNING, "lights: no memory left, once more in a moment", e); try { Thread.sleep(3000); } catch (InterruptedException x) { return; } if (!Songs.on()) return; }
            catch (Throwable t) { log.log(Level.WARNING, "lights", t); return; } finally { seen = 0; paper = null; }
        } };
        thread.setDaemon(true);
        thread.start();
    }

    private static void loop() throws InterruptedException {
        List<Lamp> lamps = new ArrayList<Lamp>();
        try {
            int n = 0, idle = 0;
            while (true) {
                long t0 = System.nanoTime();
                if (trouble) { trouble = false; throw new OutOfMemoryError("test"); }
                List<Mascot> cast = on() ? Songs.lit() : new ArrayList<Mascot>();
                for (Mascot m : cast) { boolean has = false; for (Lamp l : lamps) has |= l.who == m; if (!has) for (int s = -1; s < 2; s += 2) lamps.add(new Lamp(m, s, s < 0 ? 0 : 1)); }
                double beat = Songs.beat();
                for (Lamp l : new ArrayList<Lamp>(lamps)) {
                    boolean wanted = cast.contains(l.who);
                    l.seen = Math.max(0, Math.min(1, l.seen + (wanted ? 0.055 : -0.07)));
                    if (!wanted && l.seen <= 0) { if (l.body != null) { l.body.close(); l.beam.close(); } lamps.remove(l); continue; }
                    draw(l, beat, wanted, n);
                }
                seen = lamps.size(); int b = 0; for (Lamp l : lamps) if (l.body != null && l.body.up) b++; bodies = b;
                if (!lamps.isEmpty() || Songs.on()) idle = 0; else if (++idle > 25) return;            // (it may be here a moment before the song is)
                n++;
                Thread.sleep(Math.max(5, 40 - (System.nanoTime() - t0) / 1000000));
            }
        } finally { for (Lamp l : lamps) if (l.body != null) { l.body.close(); l.beam.close(); } }
    }

    private static void draw(Lamp l, double beat, boolean wanted, int n) {
        Point a = l.who.getAnchor();
        com.group_finity.mascot.environment.Area w = l.who.getEnvironment().getWorkArea();
        int floor = Math.min(a.y, w.getBottom());
        if (l.body == null) {
            l.body = new Part(); l.beam = new Part(); l.top = w.getTop(); l.bare = false;
            int d = (int) Math.min(330, (floor - l.top) * 0.42), x = a.x + l.side * d;
            l.x = Math.max(w.getLeft() + BODY_W / 2, Math.min(w.getRight() - BODY_W / 2, x));
        }
        boolean bare = !NeuroCfg.on("SongLamps");
        if (bare != l.bare) { l.bare = bare; l.top = w.getTop() - (bare ? BARE : 0); l.beams = null; l.nx = Integer.MIN_VALUE; if (bare) l.body.hide(); }      // only the light: it comes from above the edge of the screen
        if (Math.abs(a.x - l.nx) > 2 || Math.abs(floor - l.ny) > 2) { l.nx = a.x; l.ny = floor; l.still = 0; } else l.still++;
        if (l.beams == null || l.still > 8 && (l.nx != l.tx || l.ny != l.ty)) {                     // she stands somewhere else: all of it anew
            l.tx = l.nx; l.ty = l.ny;
            int side = l.x >= l.tx ? 1 : -1;                                                        // at the edge of the screen both may hang on the same side
            l.beams = null;
            Beam[] beams = new Beam[STEPS]; Rectangle[] places = new Rectangle[STEPS];
            for (int i = 0; i < STEPS; i++) {
                int to = spot(l.tx, side, i); double[] g = glass(turn(to - l.x, l.ty - l.top, side), side);
                short[] px = beam(l.x + g[0], l.top + g[1], to, l.ty, places[i] = new Rectangle());
                int over = Math.max(0, Math.min(places[i].height - 1, w.getTop() - places[i].y));                   // nothing above the edge: another screen may be there
                if (over > 0) { px = java.util.Arrays.copyOfRange(px, over * places[i].width, px.length); places[i].y += over; places[i].height -= over; }
                beams[i] = new Beam(px, places[i].width, places[i].height);
            }
            l.beams = beams; l.places = places; java.util.Arrays.fill(l.bodies, null); l.drawnBody = l.drawnBeam = -1;
        }
        boolean here = l.nx == l.tx && l.ny == l.ty, dances = here && wanted && Songs.moves() && NeuroCfg.on("SongLightsMove"), loud = Songs.loud();
        int side = l.x >= l.tx ? 1 : -1, step = dances ? step(beat, l.index, loud) : 0, kick = dances ? kick(beat, l.index, loud) : 0, pic = step * KICKS + kick;
        int down = (int) Math.round(-BODY_H * Math.pow(1 - l.seen, 3)), key = pic * 1000 - down;
        if (!bare && key != l.drawnBody) {
            Pic b = l.bodies[pic] == null ? null : l.bodies[pic].get();
            if (b == null) l.bodies[pic] = new java.lang.ref.SoftReference<Pic>(b = new Pic(((DataBufferInt) body(l.evil, side, turn(spot(l.tx, side, step) - l.x, l.ty - l.top, side), kick / (KICKS - 1.0)).getRaster().getDataBuffer()).getData(), BODY_W, BODY_H));
            l.body.px = b.paint(sheet); l.body.at.setBounds(l.x - BODY_W / 2, l.top + down, BODY_W, BODY_H); l.body.fresh = true; l.drawnBody = key;
            l.body.put(255);
        }
        if (step != l.drawnBeam) { l.beam.px = paper = l.beams[step].paint(hue(l.evil, l.index), paper); l.beam.at = l.places[step]; l.beam.fresh = true; l.drawnBeam = step; }
        boolean fine = l.seen > 0.95 && wanted && here && l.ty >= w.getBottom() - 3;                // it goes on when the lamp has arrived
        double to = fine ? Songs.moves() ? level(beat, l.index, loud, Songs.sounds(l.who)) : 0.3 : 0;
        l.level = to > l.level ? Math.min(to, l.level + 0.5) : Math.max(to, l.level - 0.16);
        l.beam.put((int) Math.round(255 * l.level));
        if (n % 25 == 3) { if (!bare) l.body.s_(l.who); l.beam.s_(l.who); }                                        // from the back: the lamp, its light, she
    }
}
