package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * New Year's Eve: in the evening they say that there is a count-down; in the last minute they stand together with their light sticks, count from ten, and at midnight there are fireworks.
 * Who was not there at midnight gets the fireworks later that day. 「放煙火」 works on every day, 「跨年彩排」 too.
 */
final class NewYear {
    private NewYear() {}
    private static final Logger log = Logger.getLogger(NewYear.class.getName());
    static volatile Consumer<String> told = null;
    private static void tell(String s) { log.fine(s); Consumer<String> c = told; if (c != null) c.accept(s); }

    /** For the tests: so much later than it is. */
    static volatile long shift = 0; static volatile long FIRST_MS = 120000;
    static volatile boolean mockAway = false;
    static long clock() { return System.currentTimeMillis() + shift; }
    static Calendar date() { if (shift == 0) return Days.now(); Calendar c = Calendar.getInstance(); c.setTimeInMillis(clock()); return c; }
    static boolean on() { return NeuroCfg.on("NewYear"); }
    private static int day(Calendar c) { return (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); }
    /** So long until the next year; the time of this computer. */
    static long left(Calendar c) { Calendar z = (Calendar) c.clone(); z.set(c.get(Calendar.YEAR) + 1, Calendar.JANUARY, 1, 0, 0, 0); z.set(Calendar.MILLISECOND, 0); return z.getTimeInMillis() - c.getTimeInMillis(); }
    /** Nobody is sent to bed, nobody begins a song or a dance shortly before midnight. */
    static boolean eve() { if (!on()) return false; Calendar c = date(); int d = day(c), h = c.get(Calendar.HOUR_OF_DAY); return d == 1231 && h >= 20 || d == 101 && h < 1; }
    static boolean close() { return busy() || on() && day(date()) == 1231 && left(date()) < 4 * 60000L; }
    static boolean busy() { Thread t = show; return t != null && t.isAlive(); }

    private static volatile Thread show = null; private static volatile boolean halt = false;
    private static volatile long since = 0; private static volatile int near = 0, minute = 0;
    /** They must not disturb now. */
    private static boolean away() { return mockAway || Brain.quiet() || Brain.gameMode() || Focus.on() || Desktop.locked() || Desktop.foregroundFullscreen() && NeuroCfg.on("FullscreenSilent"); }

    /** Once in a second. */
    static void tick(long now) {
        if (!on() || busy()) return;
        if (since == 0) since = now;
        Calendar c = date(); int d = day(c), year = c.get(Calendar.YEAR); if (d != 1231 && d != 101) return;
        if (d == 1231) {
            long left = left(c);
            if (left < 66000) { if (!away()) begin(clock() + left, year + 1, false); return; }
            if (away() || Brain.floorTaken() || Desktop.idleMillis() > 3 * 60000L) return;
            if (left < 10.5 * 60000L && left > 8 * 60000L) { if (near != year && near(null)) near = year; return; }
            if (left < 6 * 3600000L && left > 20 * 60000L && now - since > FIRST_MS && !NeuroCfg.get("NewYearTold").equals("" + year)) { Mascot m = one(); if (m != null && Brain.sayCategory(m, "eve.soon", true)) { NeuroCfg.setAndStore("NewYearTold", "" + year); tell("soon"); } }
        } else if (!NeuroCfg.get("NewYearSeen").equals("" + year)) {
            if (now - since < 15000 || away() || Brain.floorTaken() || Songs.on() || Desktop.idleMillis() > 60000) return;
            Mascot m = one(); if (m == null) return;
            NeuroCfg.setAndStore("NewYearSeen", "" + year); tell("late");
            Brain.sayCategory(m, "eve.late", true); begin(clock() - 1200, year, true);
        }
    }
    private static boolean near(Mascot who) { Mascot m = who == null ? one() : who; if (m == null || !Brain.sayCategory(m, "eve.near", true)) return false; tell("near"); return true; }
    private static List<Mascot> girls() { List<Mascot> l = new ArrayList<Mascot>(); for (String w : new String[]{"Neuron", "Eviling"}) { Mascot m = Brain.first(w); if (m != null && !Brain.left(m)) l.add(m); } return l; }
    private static Mascot one() { List<Mascot> l = girls(); return l.isEmpty() ? null : l.get(Brain.rnd.nextInt(l.size())); }

    // ------------------------------------------------------------ the show

    static final int IN = 12, WAVE = 24, TU = 8, STEP = 40;
    static final class Fan extends Roles.Part {
        final boolean turtle; volatile long up = 0, down = 0;
        Fan(int x, boolean right, boolean turtle) { super(x); this.right = right; this.turtle = turtle; }
        @Override public int picture(long now) {
            if (up == 0) return 0;
            int in = turtle ? TU : IN;
            if (down > 0) { int k = in - 1 - (int) ((now - down) / STEP); return k > 0 ? 1 + k : 0; }
            int k = (int) ((now - up) / STEP); if (k < in) return 1 + k;
            long t = now - up - in * STEP, turn = turtle ? 1000 : 2000; int i = (int) (t % turn * WAVE / turn); if (!Frames.on()) i -= i % 6;
            return 1 + in + i;
        }
    }
    /** They come together and wave; when one of them is taken away, they do it once more. */
    private static void stand() {
        final Mascot n = Brain.first("Neuron"), e = Brain.first("Eviling"), t = Brain.first("Tuteling"); final List<Mascot> all = new ArrayList<Mascot>();
        for (Mascot m : new Mascot[]{n, e, t}) if (m != null && !Brain.left(m) && !m.isDragging()) all.add(m);
        if (all.isEmpty() || !Roles.possible()) return;
        final double s = Songs.scaling(); final int mid = Roles.middle(all, (int) (150 * s)), d = (int) (56 * s); final boolean both = all.contains(n) && all.contains(e), left = both && n.getAnchor().x <= e.getAnchor().x;
        final Map<Mascot, Fan> cast = new LinkedHashMap<Mascot, Fan>();
        for (Mascot m : all) { boolean l = (m == n) == left; if (m == t) cast.put(m, new Fan(all.size() == 2 ? mid + d : mid, false, true)); else if (!both) cast.put(m, new Fan(all.size() == 2 ? mid - d : mid, false, false)); else cast.put(m, new Fan(l ? mid - d : mid + d, !l, false)); }
        middle = mid;
        Roles.start("Eve", () -> {
            Roles.gather(cast, 25000); tell("together");
            if (t != null && cast.containsKey(t)) for (Mascot m : all) if (m != t) { final Mascot g = m; Brain.later(0, () -> Songs.before(t, g)); }
            for (Fan f : cast.values()) { f.up = System.currentTimeMillis(); Roles.pause(70); }
            while (busy() && !ending) Roles.pause(120);
            for (Fan f : cast.values()) f.down = System.currentTimeMillis();
            Roles.pause(IN * STEP + 60);
        });
    }
    private static volatile int middle = 0; private static volatile boolean ending = false;

    /** {@code zero}: the moment (clock()); {@code late}: only the fireworks. */
    private static synchronized void begin(final long zero, final int year, final boolean late) {
        if (busy()) return;
        halt = ending = false;
        show = new Thread(() -> { try { run(zero, year, late, false); } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.WARNING, "new year", t); } finally { number(null); } }, "NeuroNewYear"); show.setDaemon(true); show.start();
    }
    /** Ten seconds, a few rockets: on any day. */
    static synchronized boolean practice(Mascot m) {
        if (busy()) return false;
        halt = ending = false; final int year = Days.now().get(Calendar.YEAR) + (day(Days.now()) >= 701 ? 1 : 0);
        if (m != null) Brain.sayCategory("Tuteling".equals(Brain.base(m.getImageSet())) && one() != null ? one() : m, "eve.again", true);
        show = new Thread(() -> { try { run(clock() + 17000, year, false, true); } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.WARNING, "new year", t); } finally { number(null); } }, "NeuroNewYear"); show.setDaemon(true); show.start();
        return true;
    }
    static void stop() { halt = true; Fireworks.stop(); }

    private static void run(long zero, int year, boolean late, boolean practice) throws InterruptedException {
        List<Mascot> g = girls(); final Rectangle a = Cookie.area(g.isEmpty() ? null : g.get(0)); middle = a.x + a.width / 2;
        boolean sing = Songs.on(), done = false, called = practice || late; int before = 99; long tried = 0; tell("begins" + (practice ? " practice" : late ? " late" : ""));
        while (!halt) {
            long left = zero - clock(), now = System.currentTimeMillis(); if (left <= -1000 && !late && before == 99) return;     // the clock was set
            if (!practice && !late && away()) { tell("away"); return; }
            sing = Songs.on();
            if (left <= 0) break;
            if (!called && !sing && left < 58000 && left > 12000) { called = true; Mascot m = one(); if (m != null && !Brain.floorTaken()) { Brain.sayCategory(m, "eve.minute", true); tell("minute"); } }
            if (left > 1500 && left < 46000 && !Roles.on() && now - tried > 3000 && (practice || !Brain.midTalk(one()))) { tried = now; stand(); }
            int k = (int) ((left + 999) / 1000);
            if (k <= 10 && k != before) { before = k; count(k, sing); }
            Thread.sleep(Math.max(4, Math.min(80, k <= 11 ? (left - 1) % 1000 + 1 : 80)));
        }
        if (halt) return;
        tell("zero"); number(new Big("" + year, Lang.t("新年快樂！"), 0, 7000));
        if (!sing && !late) { g = girls(); for (Mascot m : g) Brain.sayCategory(m, "eve.zero", true); }
        Mascot t = Brain.first("Tuteling"); if (t != null && !sing) Brain.aside(t, "eve.zero");
        Fireworks.start(a, practice ? 11000 : late ? 16000 : 42000, !late && !practice);
        if (!practice && !late) { NeuroCfg.setAndStore("NewYearSeen", "" + year); Diary.count("newyear"); }
        long begun = System.currentTimeMillis(); int said = practice || late ? 9 : 0;
        while (!halt && Fireworks.on()) {
            long gone = System.currentTimeMillis() - begun;
            if (gone > 8000) number(null);
            if (!practice && away()) { Fireworks.stop(); break; }
            g = girls(); if (said < Math.min(2, g.size()) && !Songs.on() && gone > 9000 + 9000 * said && !Brain.floorTaken()) { Brain.sayCategory(g.get(said), "eve.after", true); said++; tell("after"); }
            Thread.sleep(150);
        }
        ending = true; number(null); tell("done"); Thread.sleep(700);
    }
    /** Ten Neuro, nine Evil and so on; the last three both of them. */
    private static void count(int k, boolean quiet) {
        List<Mascot> g = girls(); boolean both = k <= 3 || g.size() < 2; number(new Big("" + k, null, both ? 2 : k % 2, 1100)); tell("" + k);
        if (quiet) return;
        for (int i = 0; i < g.size(); i++) if (both || i == k % 2) Brain.sayCategory(g.get(i), "eve." + k, true);
    }

    // ------------------------------------------------------------ the large number

    static final int NW = 460, NH = 250;
    static final class Big { final String text, under; final int who; final long from = System.currentTimeMillis(), stays; Big(String text, String under, int who, long stays) { this.text = text; this.under = under; this.who = who; this.stays = stays; } }
    private static volatile Big big = null; private static Thread painter;
    /** For the film of the tests: {image, x, y}. */
    static volatile Object[] seen = null;
    private static synchronized void number(Big b) { big = b; if (b == null || painter != null && painter.isAlive()) return; painter = new Thread(NewYear::paint, "NeuroNumber"); painter.setDaemon(true); painter.start(); }
    private static void paint() {
        TranslucentWindow w = null; SmoothWindow s = null;
        try {
            if (!Bubble.mockUnseen) { w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } }
            List<Mascot> g = girls(); Rectangle a = Cookie.area(g.isEmpty() ? null : g.get(0)); double k = Math.max(0.8, Math.min(2.2, a.height / 864.0)); int W = (int) (NW * k), H = (int) (NH * k); boolean first = true; Big b;
            while ((b = big) != null) {
                long t = System.currentTimeMillis() - b.from; if (t > b.stays) { if (big == b) { if (s != null && !first) s.present(null, W, H, X(a, W), Y(a), 0); seen = null; } Thread.sleep(20); continue; }
                BufferedImage i = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE); Graphics2D q = i.createGraphics(); q.scale(k, k); draw(q, b, t); q.dispose(); int X = X(a, W), Y = Y(a);
                seen = new Object[]{i, X, Y};
                if (s != null) { s.present(((DataBufferInt) i.getRaster().getDataBuffer()).getData(), W, H, X, Y, 255); if (first) { first = false; w.asComponent().setBounds(X + SmoothWindow.shift, Y, W, H); w.asComponent().setVisible(true); } }
                Thread.sleep(t < 260 || b.stays - t < 260 ? 16 : 60);
            }
        } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.FINE, "number", t); }
        seen = null; if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); }
    }
    private static int X(Rectangle a, int W) { return Math.max(a.x, Math.min(a.x + a.width - W, middle - W / 2)); }
    private static int Y(Rectangle a) { return a.y + (int) (a.height * 0.30); }
    /** White with a line in Neuro's pink or Evil's red round it; it pops up and goes out again. NW x NH. */
    static void draw(Graphics2D g, Big b, long t) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double in = Math.min(1, t / 190.0), size = in < 0.6 ? 0.55 + 0.6 * in / 0.6 : 1.15 - 0.15 * (in - 0.6) / 0.4, out = Math.max(0, Math.min(1, (b.stays - t) / 180.0)); float al = (float) (Math.min(1, in * 2.5) * out);
        if (al <= 0) return;
        g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, al));
        Color line = b.who == 1 ? new Color(196, 24, 52) : b.who == 2 ? new Color(232, 52, 112) : new Color(244, 92, 158); if (b.under != null) line = new Color(232, 52, 112);
        if (b.under == null) word(g, b.text, Bubble.latinFont(), 172, NW / 2.0, NH / 2.0, size, line, 13);
        else { word(g, b.text, Bubble.latinFont(), 128, NW / 2.0, NH * 0.36, size, line, 12); word(g, b.under, null, 40, NW / 2.0, NH * 0.80, size, line, 9); }
    }
    private static void word(Graphics2D g, String s, Font f, float points, double cx, double cy, double size, Color line, float thick) {
        if (f == null || f.canDisplayUpTo(s) >= 0) f = Bubble.resolve(Bubble.cjkFont().getFamily(), (int) points, s.charAt(0)); if (f.canDisplayUpTo(s) >= 0) f = NeuroSettings.ui(Font.BOLD, points);
        Shape o = f.deriveFont(points).createGlyphVector(g.getFontRenderContext(), s).getOutline(); Rectangle r = o.getBounds(); double most = Math.min(1, (NW - 30) / (double) Math.max(1, r.width));
        AffineTransform t = new AffineTransform(); t.translate(cx, cy); t.scale(size * most, size * most); t.translate(-r.getCenterX(), -r.getCenterY()); o = t.createTransformedShape(o);
        g.setStroke(new BasicStroke(thick + 7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(new Color(74, 34, 62, 90)); g.draw(o);
        g.setStroke(new BasicStroke(thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.setColor(line); g.draw(o); g.setColor(Color.WHITE); g.fill(o);
    }

    // ------------------------------------------------------------ by word

    private static final Pattern REHEARSE = Pattern.compile("(?:跨年|新年|過年).{0,4}(?:倒數|彩排|預演)|(?:倒數|彩排|預演).{0,3}(?:跨年|新年)|new year.{0,6}(?:count ?down|rehears|practice)|(?:count ?down|rehears\\w*|practice).{0,12}new year|年越し.{0,4}(?:カウントダウン|リハーサル)|カウントダウン.{0,4}(?:練習|リハーサル)|새해.{0,4}(?:카운트다운|연습)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FIRE = Pattern.compile("(?:放|點|施放|看|來)(?:個|一下|點|一點|些|場)?(?:煙火|烟火|煙花|烟花)|^(?:煙火|煙花)(?:秀)?[!！。~～]*$|(?:show|launch|set off|light|start|do|shoot|want|see)\\b.{0,14}\\bfireworks?\\b|^fireworks?(?: please)?[!.]*$|花火(?:を)?(?:見せ|上げ|打ち上げ|見たい|して)|^花火[!！。]*$|불꽃(?:놀이)?.{0,3}(?:보여|쏴|터뜨|해 ?줘|보고)|^불꽃놀이[!.]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT = Pattern.compile("昨天|昨晚|上次|去年|以前|去看了|看過|不要|別放|怎麼|為什麼|嗎|\\b(?:don'?t|yesterday|last|saw|went|why|how)\\b|昨日|去年|見た[^い]|어제|작년|하지 ?마", Pattern.CASE_INSENSITIVE);
    /** "count": the count-down with everything; "fire": only fireworks; null. */
    static String wish(String text) { if (text == null || text.length() > 40) return null; String s = S2T.convert(When.half(text)); if (NOT.matcher(s).find()) return null; return REHEARSE.matcher(s).find() ? "count" : FIRE.matcher(s).find() ? "fire" : null; }
    static void command(String text, Mascot m) { if ("count".equals(wish(text))) practice(m); else fire(m); }
    static void fire(Mascot m) { if (busy()) return; Mascot her = m == null || "Tuteling".equals(Brain.base(m.getImageSet())) ? one() : m; if (her != null) Brain.sayCategory(her, "eve.show", true); final Rectangle a = Cookie.area(m); Brain.later(700, () -> Fireworks.start(a, 12000, false)); tell("fire"); }
}
