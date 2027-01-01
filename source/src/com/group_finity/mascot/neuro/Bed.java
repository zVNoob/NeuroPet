package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Bedtime: it is late and the user is still there. First one of them yawns, a while later the other one tells the user to go to bed, and then they lie down and sleep. Never during a game, a film,
 * the quiet time or a song. 「不要催我」 is enough for the rest of the night.
 */
final class Bed {
    private Bed() {}
    private static final Logger log = Logger.getLogger(Bed.class.getName());
    static volatile java.util.function.Consumer<String> told = null;
    private static void tell(String s) { log.fine(s); java.util.function.Consumer<String> c = told; if (c != null) c.accept(s); }
    /** For the tests. */
    static volatile long FIRST_MS = 90000, GAP_MS = 14 * 60000L, AGAIN_MS = 40 * 60000L, DOZE_MS = 45000;
    private static volatile int stage = 0; private static volatile long next = 0, off = 0; private static volatile boolean neuro = true;

    static boolean on() { return NeuroCfg.on("BedUrge"); }
    private static volatile boolean begun = false;
    /** They have yawned already: until five they have their nightcaps on (Wear). */
    static boolean begun() { return begun; }
    /** From the hour of the settings until five. */
    static boolean late(Calendar c) { int h = c.get(Calendar.HOUR_OF_DAY), from = NeuroCfg.i("BedHour"); return from >= 20 ? h >= from || h < 5 : h >= from && h < 5; }

    static void tick(long now) {
        if (!on() || !late(Days.now()) || NewYear.eve()) { stage = 0; next = 0; begun = false; return; }
        if (now < off) return;
        if (next == 0) { next = now + (long) (FIRST_MS * (1 + Brain.rnd.nextDouble())); neuro = Brain.rnd.nextBoolean(); return; }
        if (now < next) return;
        if (Brain.quiet() || Brain.gameMode() || Brain.floorTaken() || Desktop.foregroundFullscreen() || Desktop.locked() || Bank.asking() || !Roles.possible()) { next = now + 20000; return; }
        if (Desktop.idleMillis() > 5 * 60000L) { next = now + 10 * 60000L; for (Mascot m : girls(true)) doze(m, 25); return; }            // nobody there: they sleep already
        if (Desktop.idleMillis() > 60000) { next = now + 15000; return; }
        if (girls(stage == 2).isEmpty()) { next = now + 30000; return; }
        next = now + (long) ((stage < 2 ? GAP_MS : AGAIN_MS) * (0.8 + 0.4 * Brain.rnd.nextDouble()));
        step(stage); stage = stage == 2 ? 1 : stage + 1; neuro = !neuro;
    }
    private static List<Mascot> girls() { return girls(false); }
    /** {@code all}: also who hangs on a wall or is busy; going to sleep, she comes down first. */
    private static List<Mascot> girls(boolean all) { List<Mascot> l = new ArrayList<Mascot>(); for (String w : new String[]{"Neuron", "Eviling"}) { Mascot m = Brain.first(w); if (m != null && !Brain.left(m) && !m.isDragging() && (all || Brain.onFloor(m) && Brain.interruptible(m))) l.add(m); } return l; }

    /** 0 yawns, 1 tells the user to go to bed, 2 they go to sleep. */
    static void step(int k) {
        List<Mascot> l = girls(); if (l.isEmpty() && k == 2) l = girls(true); if (l.isEmpty()) return;
        final Mascot a = l.size() == 1 ? l.get(0) : l.get(neuro ? 0 : 1), c = l.size() == 1 ? null : l.get(neuro ? 1 : 0);
        Mascot other = c; if (k == 2) for (Mascot m : girls(true)) if (m != a) other = m;
        final Mascot b = other;
        tell("step " + k + " " + Brain.base(a.getImageSet())); begun = true;
        if (k == 0) { yawn(a); Brain.later(620, () -> Brain.sayCategory(a, "bed.yawn", false)); if (b != null) Brain.later(4200, () -> { if (Brain.onFloor(b) && Brain.interruptible(b)) yawn(b); }); }     // it is catching
        else if (k == 1) { Brain.actSoon(a, 4, "ChaseMouse"); Brain.later(2600, () -> Brain.sayCategory(a, "bed.urge", true)); }
        else { yawn(a); Brain.later(2300, () -> { Brain.sayCategory(a, "bed.sleep", true); doze(a, 25); }); if (b != null) Brain.later(5200, () -> doze(b, 25)); }
    }
    static boolean asleep(Mascot m) { return Brain.behaviorName(m).equals("Doze"); }
    static void yawn(Mascot m) { Brain.actNow(m, "Yawn"); }
    /** She lies down and sleeps for a while; if she cannot just now (on a wall, in the air), she tries it again {@code tries} times. */
    static void doze(final Mascot m, final int tries) {
        if (asleep(m) || Brain.left(m)) return;
        if (tries == 25 && !Brain.onFloor(m)) Brain.letGo(m);                    // nobody sleeps on a wall
        if (!Brain.onFloor(m) || !Brain.interruptible(m) || !Brain.actNow(m, "Doze")) { if (tries > 0) Brain.later(1500, () -> doze(m, tries - 1)); return; }
        tell("dozes " + Brain.base(m.getImageSet()));
        new Zzz(m).start();
    }
    /** The user has said that he goes to bed, or that he does not want to hear it. */
    static void enough() { off = System.currentTimeMillis() + 6 * 3600000L; stage = 0; next = 0; }

    // ------------------------------------------------------------ z z z

    /** For the film of the tests ({image, x, y}); one for each who sleeps. */
    static final java.util.Map<Mascot, Object[]> seen = new java.util.concurrent.ConcurrentHashMap<Mascot, Object[]>();
    private static final class Zzz extends Thread {
        final Mascot m;
        Zzz(Mascot m) { super("NeuroZzz"); setDaemon(true); this.m = m; }
        @Override public void run() {
            TranslucentWindow w = null; SmoothWindow s = null;
            try {
                Thread.sleep(900);
                if (!Bubble.mockUnseen) { w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } }
                double k = Math.max(0.5, Songs.scaling()); int W = (int) (54 * k), H = (int) (64 * k); long t0 = System.currentTimeMillis(); boolean first = true;
                while (!Brain.left(m) && Brain.behaviorName(m).equals("Doze")) {
                    double t = (System.currentTimeMillis() - t0) / 1000.0;
                    BufferedImage i = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE); Graphics2D g = i.createGraphics(); g.scale(k, k); paint(g, t, m.isLookRight()); g.dispose();
                    Point a = m.getAnchor(); int X = a.x + (int) ((m.isLookRight() ? 4 : -58) * k), Y = a.y - (int) (108 * k);
                    seen.put(m, new Object[]{i, X, Y});
                    if (s != null) { s.present(((DataBufferInt) i.getRaster().getDataBuffer()).getData(), W, H, X, Y, 255); if (first) { first = false; w.asComponent().setBounds(X + SmoothWindow.shift, Y, W, H); w.asComponent().setVisible(true); } }
                    Thread.sleep(40);
                }
            } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.FINE, "zzz", t); }
            seen.remove(m); if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); }
        }
    }
    /** Three of them, one after the other, growing on their way up. 54 x 64. */
    static void paint(Graphics2D g, double t, boolean right) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        for (int n = 0; n < 3; n++) {
            double f = t / 3.3 - n / 3.0; if (f < 0) continue; f -= Math.floor(f);
            double al = Math.min(1, Math.min(f * 5, (1 - f) * 3)), x = 38 - 24 * f + Math.sin(f * 7) * 2.4, y = 56 - 44 * f, z = 3.2 + 4.2 * f; if (right) x = 54 - x;
            Path2D p = new Path2D.Double(); p.moveTo(x - z, y - z); p.lineTo(x + z, y - z); p.lineTo(x - z, y + z); p.lineTo(x + z, y + z);
            g.setStroke(new BasicStroke(5.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(new Color(74, 56, 92, (int) (al * 235))); g.draw(p);
            g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(new Color(255, 255, 255, (int) (al * 255))); g.draw(p);
        }
    }

    // ------------------------------------------------------------ by word

    private static final Pattern NO = Pattern.compile("(?:不要|別|不用|不准|不必)(?:再|一直)?(?:催|叫我(?:去)?睡|管我(?:幾點)?睡?)|(?:我)?(?:還|今天)?(?:不想|不要|不)睡(?!覺?了嗎)|再(?:玩|待|撐)一下(?:下)?(?:就睡|再睡)?|\\b(?:don'?t|stop) (?:tell(?:ing)? me to|nag|rush).{0,12}(?:sleep|bed|me)?|\\b(?:not|ain'?t) (?:going to (?:sleep|bed)|sleepy|tired) (?:yet|now)?|まだ[寝寢]ない|[寝寢]ろって言わない|재촉하지 ?마|아직 안 ?자", Pattern.CASE_INSENSITIVE);
    /** Only at night, and only when they have begun with it. */
    static boolean wish(String text) { return text != null && text.length() < 30 && on() && late(Days.now()) && NO.matcher(S2T.convert(When.half(text))).find(); }
    static void command(Mascot m) { enough(); Brain.sayCategory(m, "bed.ok", true); }
}
