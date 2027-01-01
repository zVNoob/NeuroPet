package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Little hearts that rise from the head while it is stroked; the more it is stroked, the more of them. One window for each mascot, every click goes through it. */
final class Hearts {
    private Hearts() {}
    private static final Logger log = Logger.getLogger(Hearts.class.getName());
    static final int W = 150, H = 120, LIFE = 30;                                                   // the window; how many steps a heart lives
    static final class Heart { double x, way, size, tilt; int age; }
    private static final class Cloud { final List<Heart> hearts = new ArrayList<Heart>(); TranslucentWindow w; SmoothWindow s; Point at; double due = 0.6; int empty; }
    private static final Map<Mascot, Cloud> clouds = new HashMap<Mascot, Cloud>();
    private static Thread thread;
    static volatile int seen;                                                                       // for the tests: hearts that are on the way

    static boolean on() { return NeuroCfg.on("PetHearts"); }

    static void start() {
        synchronized (clouds) {
            if (!on() || thread != null) return;
            thread = new Thread("Neuro-Hearts") { @Override public void run() { try { loop(); } catch (Throwable t) { log.log(Level.WARNING, "hearts", t); } finally { synchronized (clouds) { for (Cloud c : clouds.values()) close(c); clouds.clear(); thread = null; seen = 0; } } } };
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static void loop() throws InterruptedException {
        java.util.Random r = new java.util.Random();
        for (int idle = 0; idle < 50; ) {
            long t0 = System.nanoTime();
            int n = 0;
            for (Mascot m : Petting.stroked()) if (on() && !clouds.containsKey(m)) clouds.put(m, new Cloud());
            for (Map.Entry<Mascot, Cloud> e : new ArrayList<Map.Entry<Mascot, Cloud>>(clouds.entrySet())) {
                Mascot m = e.getKey(); Cloud c = e.getValue();
                double much = on() ? Petting.strokes(m) : -1;                                       // -1: no hand
                Point top = Petting.top(m);
                if (top != null && much >= 0) c.at = top;
                if (much >= 0 && c.at != null && (c.due -= 0.028 + 0.10 * much) <= 0) {
                    Heart h = new Heart(); c.due = 0.8 + 0.4 * r.nextDouble();
                    h.x = (r.nextDouble() - 0.5) * 74; h.way = (r.nextDouble() - 0.5) * 16; h.size = 8 + 5 * r.nextDouble(); h.tilt = (r.nextDouble() - 0.5) * 0.6;
                    c.hearts.add(h);
                }
                for (Heart h : new ArrayList<Heart>(c.hearts)) if (++h.age >= LIFE) c.hearts.remove(h);
                if (c.hearts.isEmpty() && much < 0 && ++c.empty > 25) { close(c); clouds.remove(m); continue; }
                if (!c.hearts.isEmpty()) c.empty = 0;
                n += c.hearts.size();
                if (c.at != null) show(c, m);
            }
            seen = n;
            idle = clouds.isEmpty() ? idle + 1 : 0;
            Thread.sleep(Math.max(5, 40 - (System.nanoTime() - t0) / 1000000));
        }
    }

    private static void show(Cloud c, Mascot m) {
        if (c.w == null) { c.w = NativeFactory.getInstance().newTranslucentWindow(); c.s = SmoothWindow.of(c.w); if (c.s != null) { c.s.ghost(); c.w.setAlwaysOnTop(true); } }
        if (c.s == null) return;
        BufferedImage i = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE);
        paint(i, c.hearts, m.getImageSet());
        int[] px = ((DataBufferInt) i.getRaster().getDataBuffer()).getData();
        Rectangle at = new Rectangle(c.at.x - W / 2, c.at.y - H + 34, W, H);
        c.s.present(px, W, H, at.x, at.y, 255);
        if (!c.w.asComponent().isVisible()) { c.w.asComponent().setBounds(at); c.w.asComponent().setVisible(true); c.s.present(px, W, H, at.x, at.y, 255); }
    }

    private static void close(Cloud c) { if (c.s != null) c.s.close(); if (c.w != null) try { c.w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); } }

    /** In the way of the original pictures: one flat colour, a thin dark line, one light spot. */
    static void paint(BufferedImage i, List<Heart> hearts, String set) {
        boolean evil = set.startsWith("Evil"), he = set.startsWith("Tutel");
        Color fill = evil ? new Color(230, 62, 78) : he ? new Color(126, 206, 140) : new Color(255, 134, 176), line = evil ? new Color(112, 14, 34) : he ? new Color(38, 104, 62) : new Color(198, 42, 104);
        Graphics2D g = i.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        for (Heart h : hearts) {
            double p = h.age / (double) LIFE, big = h.size * (p < 0.2 ? 0.4 + 0.6 * Math.sin(p / 0.2 * Math.PI / 2) * 1.1 : 1), a = p > 0.6 ? 1 - (p - 0.6) / 0.4 : 1;
            AffineTransform was = g.getTransform();
            g.setComposite(java.awt.AlphaComposite.SrcOver.derive((float) Math.max(0, Math.min(1, a))));
            g.translate(W / 2.0 + h.x + h.way * p + 3 * Math.sin(p * 7 + h.x), H - 40 - 62 * (1 - (1 - p) * (1 - p)));
            g.rotate(h.tilt * (1 - p * 0.5)); g.scale(big / 10, big / 10);
            Path2D q = new Path2D.Double();
            q.moveTo(0, 8.5); q.curveTo(-4, 4.8, -9.4, 1.4, -9.4, -3.2); q.curveTo(-9.4, -7, -6.8, -9, -4.4, -9); q.curveTo(-2.2, -9, -0.7, -7.6, 0, -5.9); q.curveTo(0.7, -7.6, 2.2, -9, 4.4, -9); q.curveTo(6.8, -9, 9.4, -7, 9.4, -3.2); q.curveTo(9.4, 1.4, 4, 4.8, 0, 8.5); q.closePath();
            g.setColor(fill); g.fill(q);
            g.setColor(new Color(255, 255, 255, 190)); g.fill(new java.awt.geom.Ellipse2D.Double(-6.4, -6.4, 3.4, 2.8));
            g.setColor(line); g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(q);
            g.setTransform(was);
        }
        g.dispose();
    }
}
