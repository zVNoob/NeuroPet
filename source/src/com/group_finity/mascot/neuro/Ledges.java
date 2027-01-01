package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.action.Action;
import com.group_finity.mascot.action.Sequence;
import com.group_finity.mascot.behavior.UserBehavior;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.script.VariableMap;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Places to sit on inside a window that fills the screen (web page, game, film): such a window has no upper edge the pets could stand on, so they had only the floor.
 * Now and then this looks at the picture on the screen and searches for the edges of things (see Edges); the pets use each like a small window: they sit, walk and lie on it,
 * climb and hang from it. When the page is scrolled they ride along; when the thing is gone they fall.
 * The picture stays in memory for a moment only: nothing is read, kept or sent, and windows with a private title are never looked at.
 */
public final class Ledges {
    private static final Logger log = Logger.getLogger(Ledges.class.getName());

    /** One thing to sit on. */
    static final class Ledge {
        final Area area = new Area();                          // where it is for the engine; moves towards box, a little each step
        volatile Edges.Box box;
        int[] look;                                            // to find it again when the page has moved
        final long since = System.currentTimeMillis();
        int missed = 0;
        volatile boolean gone = false;
        private boolean placed = false;
        private int left;                                      // of the window, when this was moved last
        /** The same thing had been found twice: whoever began to sit on the other one keeps that for a floor, so it goes wherever this one goes. */
        final List<Area> also = new ArrayList<Area>(2);
        Ledge(Edges.Box b) { box = b; }
        Rectangle place() { Edges.Box b = box; Rectangle s = screen; return new Rectangle(s.x + b.x1, s.y + b.y, b.x2 - b.x1, b.closed ? b.bottom - b.y : -1); }      // not closed: no sides to climb, no lower edge
    }

    /** Test hooks: {title, window class, "full" (covers the taskbar too) or "max"} of the window in front; {} = none. The picture of the screen. */
    static volatile String[] mockFront = null;
    static volatile java.util.function.Supplier<int[]> mockPicture = null;
    /** With "part" as the third of mockFront: where that smaller window is. */
    static volatile Rectangle mockWindow = null;
    /** How often the screen was looked at. */
    static final java.util.concurrent.atomic.AtomicInteger looks = new java.util.concurrent.atomic.AtomicInteger();

    private static volatile List<Ledge> list = Collections.emptyList();
    private static volatile boolean inside = false, full = false;
    /** A smaller window is in front: the things in it count, and also the floor and its upper edge as always. {@code screen} is where the window is. */
    private static volatile boolean part = false;
    private static volatile long slid = 0;                    // when it was moved last
    private static volatile String kind = "app";
    private static volatile Rectangle screen = new Rectangle(0, 0, 1, 1);
    private static Thread eyes;

    private Ledges() {}

    static synchronized void start() {
        if (!Desktop.WIN || eyes != null) return;
        eyes = new Thread(Ledges::watch, "NeuroLedges");
        eyes.setDaemon(true);
        eyes.setPriority(Thread.MIN_PRIORITY + 1);
        eyes.start();
    }

    // ------------------------------------------------------------ for the engine

    private static final Area ground = new Area();
    private static volatile boolean groundSet = false;
    private static boolean wasFull = false;
    private static volatile boolean applied = true;
    /** Things that are gone: whoever still stands on them finds nothing under the feet from the next step on. */
    private static final java.util.Queue<Ledge> over = new java.util.concurrent.ConcurrentLinkedQueue<Ledge>();
    /** {the one that stays, the other one}: two for the same thing. */
    private static final java.util.Queue<Ledge[]> joined = new java.util.concurrent.ConcurrentLinkedQueue<Ledge[]>();
    private static final Map<Mascot, Ledge> aim = Collections.synchronizedMap(new WeakHashMap<Mascot, Ledge>());
    private static final Map<Mascot, Long> travelling = Collections.synchronizedMap(new WeakHashMap<Mascot, Long>());

    /** A window that fills the screen is in front: only the things in it count. */
    public static boolean active() { return inside; }
    /** Are there things to sit on, in a big window or in a smaller one? */
    static boolean any() { return (inside || part) && !list.isEmpty(); }
    static String kind() { return kind; }
    static List<Ledge> all() { return list; }

    /** The mascots have been drawn: the next step of the engine may move the places. Called by Mascot.apply(). */
    public static void stepDone() { applied = true; }

    /** Before the first mascot moves in a step: the places follow the page. Called by Mascot.tick(). */
    public static void step(Area work, java.util.Collection<Area> screens) {
        if (!applied) return;
        applied = false;
        ground(work, screens);
        Screens.gather(ground);
        if (part) follow();
        List<Ledge> all = list;
        if (all.isEmpty() && over.isEmpty() && joined.isEmpty()) return;
        List<Mascot> pets = Brain.mascots();
        for (Ledge[] j = joined.poll(); j != null; j = joined.poll()) {
            Area a = j[0].area, b = j[1].area;
            if (!j[0].placed || j[0].gone) { over.add(j[1]); continue; }
            for (Mascot m : pets) { Point p = m.getAnchor(); if (!m.isDragging() && p != null && b.isVisible() && b.getTopBorder().isOn(p) && a.getTop() != b.getTop()) m.setAnchor(new Point(p.x, a.getTop())); }
            b.set(a.toRectangle()); b.set(a.toRectangle());
            j[0].also.add(b); j[0].also.addAll(j[1].also); j[1].also.clear();
        }
        for (Ledge l = over.poll(); l != null; l = over.poll()) { l.area.setVisible(false); for (Area a : l.also) a.setVisible(false); l.also.clear(); }
        if (all.isEmpty()) return;
        Ledge[] on = new Ledge[pets.size()];                                        // first who sits where, then move: one thing may arrive just where another one was
        for (int i = 0; i < on.length; i++) if (!pets.get(i).isDragging()) for (Ledge l : all) if (l.placed && !l.gone && touches(pets.get(i), l.area)) { on[i] = l; break; }
        for (Ledge l : all) {
            if (l.gone) { over.add(l); continue; }
            if (!l.also.isEmpty() && !java.util.Arrays.asList(on).contains(l)) { for (Area a : l.also) a.setVisible(false); l.also.clear(); }        // nobody there any more
            Rectangle to = l.place();
            int along = l.placed ? screen.x - l.left : 0;                              // with the window: whoever is on it goes the whole way, not only as far as needed
            l.left = screen.x;
            if (!l.placed) { l.area.set(to); l.area.set(to); l.area.setVisible(true); l.placed = true; continue; }
            int dx = to.x - l.area.getLeft(), dy = Math.max(-140, Math.min(140, to.y - l.area.getTop()));
            if (dx == 0 && dy == 0 && to.width == l.area.getWidth() && to.height == l.area.getHeight()) { l.area.set(to); continue; }
            Rectangle at = new Rectangle(to.x, l.area.getTop() + dy, to.width, to.height);
            for (int i = 0; i < on.length; i++) if (on[i] == l) {                      // by hand: the engine does not take anybody along further than 20 px downwards
                Mascot m = pets.get(i);
                Point p = m.getAnchor();
                boolean side = l.area.getLeftBorder().isOn(p) || l.area.getRightBorder().isOn(p);
                m.setAnchor(new Point(side ? p.x + (l.area.getLeftBorder().isOn(p) ? dx : at.x + at.width - l.area.getRight()) : Math.max(at.x + 1, Math.min(at.x + at.width - 1, p.x + along)), p.y + dy));
            }
            l.area.set(at); l.area.set(at);
            for (Area a : l.also) { a.set(at); a.set(at); }
        }
        makeWay();
    }

    /** For the engine on Linux. */
    public static void gather(Area floor) { if (!applied) return; applied = false; Screens.gather(floor); }

    /** The smaller window is being moved: what is in it moves with it, in the same step as its upper edge. */
    private static void follow() {
        Rectangle now = mockFront != null ? mockWindow : Win.place(), s = screen;
        if (now == null || now.equals(s)) return;
        slid = System.currentTimeMillis();
        hurry = slid + 1200;
        screen = now;
    }

    /** What this mascot takes for "the window" while a smaller one is in front: the thing it is on or on its way to. Null: the window itself, as always. */
    public static Area thing(Mascot m) {
        if (!part) return null;
        List<Ledge> all = list;
        if (all.isEmpty()) return null;
        for (Ledge l : all) if (l.placed && !l.gone && touches(m, l.area)) return l.area;
        Ledge t = aim.get(m);
        return t != null && !t.gone && t.placed && all.contains(t) && travels(m) ? t.area : null;
    }

    private static boolean touches(Mascot m, Area a) {
        Point p = m.getAnchor();
        return p != null && a.isVisible() && (a.getTopBorder().isOn(p) || a.getHeight() > 0 && (a.getBottomBorder().isOn(p) || a.getLeftBorder().isOn(p) || a.getRightBorder().isOn(p)));
    }

    /** Who left its place because the pointer came near, for the brain. */
    static final Map<Mascot, Long> gaveWay = Collections.synchronizedMap(new WeakHashMap<Mascot, Long>());
    private static final Map<Mascot, Integer> near = new WeakHashMap<Mascot, Integer>();

    /** In a game nobody stays where the player wants to click: when the pointer comes near they go somewhere else. */
    private static void makeWay() {
        if (!any() || !"game".equals(kind)) return;
        for (Mascot m : Brain.mascots()) {
            Point p = m.getAnchor();
            if (under(m) == null || m.isDragging()) { near.remove(m); continue; }
            com.group_finity.mascot.environment.Location c = m.getEnvironment().getCursor();
            if (Math.abs(c.getX() - p.x) > 75 || c.getY() < p.y - 145 || c.getY() > p.y + 45) { near.remove(m); continue; }
            Integer n = near.get(m);
            near.put(m, n == null ? 1 : n + 1);
            if (n == null || n < 3) continue;                                       // only passing by
            near.remove(m);
            try { if (visit(m) || down(m, c.getX())) gaveWay.put(m, System.currentTimeMillis()); } catch (Throwable t) { log.log(Level.FINE, "make way", t); }
        }
    }

    /** Down to the floor, away from the pointer. */
    private static boolean down(Mascot m, int pointer) throws Exception {
        if (!Brain.interruptible(m)) return false;
        Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
        Area g = m.getEnvironment().getWorkArea();
        Point p = m.getAnchor();
        int x = p.x + (p.x < pointer ? -1 : 1) * (150 + Brain.rnd.nextInt(120));
        if (x < g.getLeft() + 60 || x > g.getRight() - 60) x = 2 * p.x - x;
        aim.remove(m);
        travelling.put(m, System.currentTimeMillis() + 3000);
        m.setBehavior(new UserBehavior("SitOnThing", new Sequence(null, c.getSchema(), new VariableMap(), c.buildAction("Jumping", to(x, g.getBottom()))), c));
        return true;
    }

    /** From where it stands down to the floor in one leap, past everything in between. For who is going to sing. False: not now. */
    static boolean leap(Mascot m, int x) {
        try {
            String b = Brain.behaviorName(m);
            if (m.isDragging() || com.group_finity.mascot.NeuroExtras.isBusy(m) || Petting.isOn(m) || Brain.contact(b) || b.equals("Dragged")) return false;
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            Area g = m.getEnvironment().getWorkArea();
            x = Math.max(g.getLeft() + 60, Math.min(g.getRight() - 60, x));
            UserBehavior leap = new UserBehavior("SitOnThing", new Sequence(null, c.getSchema(), new VariableMap(), c.buildAction("Jumping", to(x, g.getBottom()))), c);
            aim.remove(m);
            travelling.put(m, System.currentTimeMillis() + 3000);
            m.setBehavior(leap);
            return true;
        } catch (Throwable t) { log.log(Level.FINE, "leap", t); return false; }
    }

    /** Who runs to a place on the floor (see run). */
    private static final Map<Mascot, Object> runs = Collections.synchronizedMap(new WeakHashMap<Mascot, Object>());
    static boolean runs(Mascot m) { Object b = runs.get(m); return b != null && b == m.getBehavior(); }
    /** On the floor she stands on to this place. False: not now. */
    static boolean run(Mascot m, int x) {
        try {
            String b = Brain.behaviorName(m);
            if (m.isDragging() || com.group_finity.mascot.NeuroExtras.isBusy(m) || Petting.isOn(m) || Brain.contact(b) || b.equals("Dragged")) return false;
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            UserBehavior way = new UserBehavior("RunAlongWorkAreaFloor", new Sequence(null, c.getSchema(), new VariableMap(), c.buildAction("Run", to(x, null))), c);
            aim.remove(m);
            m.setBehavior(way);
            runs.put(m, way);
            return true;
        } catch (Throwable t) { log.log(Level.FINE, "run", t); return false; }
    }

    /** What the mascot takes for "the window": the thing it is on, on its way to, or near. */
    public static Area area(Mascot m, Area none) {
        List<Ledge> all = list;
        if (all.isEmpty()) return none;
        Point p = m.getAnchor();
        if (p == null) return none;
        Ledge near = null;
        double best = Double.MAX_VALUE;
        for (Ledge l : all) {
            Area a = l.area;
            if (!a.isVisible() || !l.placed) continue;
            if (a.getTopBorder().isOn(p)) return a;
            if (near != null && best < 0) continue;
            if (a.getHeight() > 0 && (a.getBottomBorder().isOn(p) || a.getLeftBorder().isOn(p) || a.getRightBorder().isOn(p))) { near = l; best = -1; continue; }
            double d = Math.abs(p.x - (a.getLeft() + a.getRight()) / 2.0) + Math.abs(p.y - a.getTop());
            if (d < best) { best = d; near = l; }
        }
        if (best >= 0) { Ledge t = aim.get(m); if (t != null && !t.gone && t.placed && all.contains(t)) return t.area; }
        return near == null ? none : near.area;
    }

    /** The work area for the pets: while a window covers the taskbar the floor is the edge of the screen (they stood in mid-air). Always the same object. */
    public static Area ground(Area real) {
        if (!groundSet) synchronized (ground) {
            if (!groundSet) { Rectangle r = real.toRectangle(); ground.setVisible(true); ground.set(r); ground.set(r); groundSet = true; }
        }
        return ground;                                                              // from the very first action on: an action keeps the border it began with
    }

    /** Once in every step: the floor goes down to the edge of the screen while a window covers the taskbar, and up again afterwards. */
    private static void ground(Area real, java.util.Collection<Area> screens) {
        Rectangle r = Screens.work(real.toRectangle()), whole = null;
        if (full && Screens.whole() != null) whole = Screens.whole().equals(screen) ? screen : null;
        else if (full) for (Area a : screens) if (a.toRectangle().equals(screen) && a.toRectangle().contains(r)) whole = a.toRectangle();
        int to = whole != null ? whole.y + whole.height : r.y + r.height, now = groundSet ? ground.getBottom() : to;
        boolean moves = whole != null || wasFull;
        int y = moves ? now + Math.max(-70, Math.min(18, to - now)) : to;
        ground.setVisible(true);
        ground.set(new Rectangle(r.x, r.y, r.width, y - r.y));
        if (!groundSet) { ground.set(new Rectangle(r.x, r.y, r.width, y - r.y)); groundSet = true; }
        wasFull = whole != null || wasFull && y != to;
        if (moves && whole == null) for (Mascot m : Brain.mascots()) {             // up again with the floor, also those that would not follow it by themselves
            Point p = m.getAnchor();
            if (p != null && !m.isDragging() && p.y > y && p.y <= y + 75) m.setAnchor(new Point(p.x, y));
        }
    }

    // ------------------------------------------------------------ for the brain

    /** The thing this mascot is on, or null. */
    static Ledge under(Mascot m) {
        Point p = m.getAnchor();
        if (p != null) for (Ledge l : list) if (!l.gone && l.placed && l.area.getTopBorder().isOn(p)) return l;
        return null;
    }
    /** Is it on its way? Then nothing should stop it in mid-air. */
    static boolean travels(Mascot m) { Long t = travelling.get(m); return t != null && System.currentTimeMillis() < t && under(m) == null && Brain.behaviorName(m).equals("SitOnThing"); }

    /** Sends it to one of the places. False when there is none for it, or when it is busy. */
    static boolean visit(Mascot m) {
        try {
            boolean climbs = !Brain.onFloor(m) && m.getAnchor() != null && m.getEnvironment().getWall().isOn(m.getAnchor());        // from the wall she can leap over at once
            if (!inside && !part || !Brain.interruptible(m) || !climbs && !Brain.onFloor(m)) return false;
            Ledge here = under(m);
            Point p = m.getAnchor();
            com.group_finity.mascot.environment.Location mouse = m.getEnvironment().getCursor();
            int wide = "game".equals(kind) ? 200 : 90;
            Ledge best = null;
            int bestX = 0;
            double top = 0;
            List<Mascot> others = Brain.mascots();
            for (Ledge l : list) {
                if (l == here || l.gone || !l.placed || part && !fits(l.place()) || System.currentTimeMillis() - l.since < 400) continue;
                Area a = l.area;
                int room = Math.max(1, a.getWidth() - 84);
                for (int k = 0; k < 3; k++) {
                    int x = a.getLeft() + 42 + Brain.rnd.nextInt(room);
                    boolean free = Math.abs(mouse.getX() - x) > wide || mouse.getY() > a.getTop() + wide - 40 || mouse.getY() < a.getTop() - wide - 60;
                    for (Mascot o : others) if (o != m) { Point q = o.getAnchor(); Ledge t = aim.get(o); if (q != null && Math.abs(q.x - x) < 90 && (Math.abs(q.y - a.getTop()) < 110) || t == l && a.getWidth() < 220) free = false; }
                    if (!free) continue;
                    double far = Math.hypot(x - p.x, (a.getTop() - p.y) * 1.2);
                    double v = (0.4 + l.box.score) * Math.exp(-far / 700) * (0.5 + Brain.rnd.nextDouble());
                    if (v > top) { top = v; best = l; bestX = x; }
                }
            }
            return best != null && go(m, best, bestX, here == null && !climbs);
        } catch (Throwable t) { log.log(Level.FINE, "visit", t); return false; }
    }

    private static Map<String, String> to(int x, Integer y) {
        Map<String, String> r = new HashMap<String, String>();
        r.put("TargetX", Integer.toString(x));
        if (y != null) r.put("TargetY", Integer.toString(y));
        return r;
    }

    private static boolean go(Mascot m, Ledge l, int x, boolean onGround) throws Exception {
        Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
        if (c == null) return false;
        List<Action> steps = new ArrayList<Action>();
        Point p = m.getAnchor();
        long takes = 1500;
        if (onGround && Math.abs(x - p.x) > 260) {                                 // run until it is not far any more, then jump
            Area g = m.getEnvironment().getWorkArea();
            int from = Math.max(g.getLeft() + 40, Math.min(g.getRight() - 40, x + (p.x < x ? -1 : 1) * (110 + Brain.rnd.nextInt(110))));
            steps.add(c.buildAction(Brain.rnd.nextBoolean() ? "Run" : "Dash", to(from, null)));
            takes += Math.abs(from - p.x) * 14L;
        }
        steps.add(c.buildAction("Jumping", to(x, l.area.getTop())));
        for (String s : new String[]{"SitWhileDanglingLegs", "SitDown"}) {              // always with her legs hanging down (see Frames): the other pictures end in a straight cut
            try { steps.add(c.buildAction(s, new HashMap<String, String>())); break; } catch (Exception e) { }      // Tutel cannot sit
        }
        aim.put(m, l);
        travelling.put(m, System.currentTimeMillis() + takes + 2500);
        m.setBehavior(new UserBehavior("SitOnThing", new Sequence(null, c.getSchema(), new VariableMap(), steps.toArray(new Action[0])), c));
        return true;
    }

    // ------------------------------------------------------------ looking

    private static List<Object[]> maybe = new ArrayList<Object[]>();       // {Box, first seen}
    private static String frontKey = "";
    private static long hurry = 0;
    /** Things that went away under somebody, for the brain: who fell, and when. */
    static final Map<Mascot, Long> dropped = Collections.synchronizedMap(new WeakHashMap<Mascot, Long>());

    private static void watch() {
        long next = 0;
        while (true) {
            try {
                Thread.sleep(System.currentTimeMillis() < hurry ? 70 : 230);
                long now = System.currentTimeMillis();
                if (!front()) { next = 0; continue; }
                if (part && now - slid < 450) { next = 0; continue; }                 // still being moved: the picture would be old already
                boolean busy = Brain.busy();
                List<Ledge> used = used();
                boolean all = now >= next;
                boolean calm = busy || "game".equals(kind);                         // a game needs the PC more
                if (!all && !used.isEmpty() && (!calm || now < hurry || (now / 230) % 2 == 0)) all = !stillThere(used);         // something moved under them: look at everything now
                if (!all) continue;
                int wait = search(used, now);
                next = System.currentTimeMillis() + (calm && wait > 1000 ? wait * 2 : wait);
            } catch (InterruptedException e) { return;
            } catch (Throwable t) { log.log(Level.FINE, "looking", t); try { Thread.sleep(3000); } catch (InterruptedException e) { return; } }
        }
    }

    private static void clear() {
        maybe.clear();
        frontKey = "";
        if (list.isEmpty()) return;
        for (Ledge l : list) { if (!l.gone) lost(l); }
        list = Collections.emptyList();
    }
    private static void lost(Ledge l) {
        for (Mascot m : Brain.mascots()) if (under(m) == l) dropped.put(m, System.currentTimeMillis());
        l.gone = true;
        over.add(l);
    }

    /** Is there a window in front that fills the screen, and may we look at it? */
    private static boolean front() {
        String[] f = null;
        Rectangle s = null;
        if (NeuroCfg.on("SitOnUi") && !Desktop.locked()) {
            if (mockFront != null) { f = mockFront.length < 3 ? null : mockFront; s = f != null && f[2].equals("part") ? mockWindow : new Rectangle(0, 0, 1536, 864); }
            else {
                Object[] o = Win.front();
                if (o == OURS) { if (inside && Win.still()) return true; }
                else if (o != null) { f = (String[]) o[0]; s = (Rectangle) o[1]; }
            }
        }
        if (f == null || s == null) { none(); return false; }
        boolean small = "part".equals(f[2]), big = "full".equals(f[2]);
        String k = small && !NeuroCfg.on("SitInWindows") ? null : kind(f[0], f[1], big);
        if (k == null) { none(); return false; }
        if (small ? !part : !inside) none();                                       // from one kind to the other: the old places are over first
        kind = k; full = big;
        if (!small || !part || mockFront == null) { if (small && part && !s.equals(screen)) { slid = System.currentTimeMillis(); hurry = slid + 1200; } screen = s; }
        inside = !small; part = small;
        if (Desktop.blacklisted(f[0])) { clear(); return false; }
        String key = small ? f[3] : f[1] + "|" + f[2] + "|" + s;                     // a smaller one may be moved
        if (!key.equals(frontKey)) { clear(); frontKey = key; }
        return true;
    }
    private static void none() { inside = false; full = false; clear(); part = false; }
    /** Only on the picture, not behind the taskbar and not above the screen; and on the screen they stay on. */
    private static boolean fits(Rectangle at) {
        Rectangle g = ground.toRectangle(), s = Screens.whole();
        if (s != null || g.contains(at.x + at.width / 2, g.y + 1)) return at.y >= g.y + 125 && at.y <= g.y + g.height - 45 && at.x >= g.x && at.x + at.width <= g.x + g.width;
        for (Screens.One o : Screens.all()) if (o.work.contains(at.x + at.width / 2, o.work.y + 1)) return at.y >= o.work.y + 125 && at.y <= o.work.y + o.work.height - 45 && at.x >= o.work.x && at.x + at.width <= o.work.x + o.work.width;
        return false;
    }
    private static final Object[] OURS = new Object[0];

    private static java.util.Set<String> set(String... s) { return new java.util.HashSet<String>(java.util.Arrays.asList(s)); }
    private static final java.util.Set<String> GAMES = set("minecraft", "starrail", "gacha", "shooter", "horror", "party", "survival", "cards", "moba", "wukong", "wuxia"),
        PASTIME = set("music", "youtube", "twitch", "bilibili", "video", "neuro", "steam", "chat", "social", "shopping", "search", "news", "browser", "douyin", "xhs", "wechat", "qq", "taobao", "zhihu", "weibo", "tieba", "cnmusic", "cnvideo", "wegame"),
        ENGINES = set("unitywndclass", "unrealwindow", "sdl_app", "glfw30", "valve001", "riotwindowclass", "lwjgl");

    /** "web", "game" or "app" (music, chat, films): what they say about it, and where they do not sit. Null: something to work with, there they stay on the floor. */
    static String kind(String title, String cls, boolean full) {
        String c = cls == null ? "" : cls.toLowerCase(Locale.ROOT), t = title == null ? "" : title;
        if (c.startsWith("chrome_widget") || c.startsWith("mozilla"))
            for (String b : new String[]{"Google Chrome", "Edge", "Firefox", "Brave", "Opera", "Vivaldi", "Comet", "Chromium"}) if (t.contains(b)) return "web";
        String topic = LineLibrary.topic(t, cls);
        if (GAMES.contains(topic)) return "game";
        if (PASTIME.contains(topic)) return "app";
        return "other".equals(topic) && (full || ENGINES.contains(c)) ? "game" : null;
    }

    private static List<Ledge> used() {
        List<Ledge> r = new ArrayList<Ledge>();
        for (Mascot m : Brain.mascots()) { Ledge l = under(m); if (l != null && !r.contains(l)) r.add(l); }
        return r;
    }

    /** Where our own windows are in the picture. */
    private static List<Rectangle> covered(boolean wide) {
        List<Rectangle> r = new ArrayList<Rectangle>();
        for (Mascot m : Brain.mascots()) {
            Point p = m.getAnchor();
            if (p == null) continue;
            Rectangle b = wide || under(m) == null ? new Rectangle(m.getBounds()) : new Rectangle(p.x - 40, p.y - 130, 80, 170);
            b.grow(wide ? 24 : 4, wide ? 24 : 4);
            b.translate(-screen.x, -screen.y);
            r.add(b);
        }
        for (Window w : Window.getWindows()) if (w.isShowing() && w.getWidth() > 0 && !(w instanceof com.group_finity.mascot.platform.TranslucentWindow)) { Rectangle b = w.getBounds(); b.grow(8, 8); b.translate(-screen.x, -screen.y); r.add(b); }
        return r;
    }

    /** A quick look at only the few rows where somebody sits. */
    private static boolean stillThere(List<Ledge> used) {
        List<Rectangle> covered = covered(false);
        for (Ledge l : used) {
            Edges.Box b = l.box;
            int y0 = Math.max(0, b.y - 2), rows = 5, w = b.x2 - b.x1;
            int[] p = picture(b.x1, y0, w, rows);
            if (p == null) return true;
            Edges.Box in = new Edges.Box();
            in.x1 = 0; in.x2 = w; in.y = b.y - y0;
            List<Rectangle> c = new ArrayList<Rectangle>();
            for (Rectangle r : covered) { Rectangle q = new Rectangle(r); q.translate(-b.x1, -y0); c.add(q); }
            double v = Edges.still(p, w, rows, in, l.look, c);
            if (v >= 0 && v < 0.55) { if (++l.missed >= 2) return false; hurry = Math.max(hurry, System.currentTimeMillis() + 300); } else l.missed = 0;
        }
        return true;
    }

    /** Looks at the whole picture; returns after how long to do that again. */
    private static int search(List<Ledge> used, long now) {
        Rectangle before = screen;
        int w = before.width, h = before.height;
        int[] p = picture(0, 0, w, h);
        if (p == null) return 3000;
        if (part && !screen.equals(before)) return 200;
        List<Rectangle> wide = covered(true), tight = covered(false);
        int low = h - (full || part ? 0 : 40) - 34, top = full ? 100 : part && !"web".equals(kind) ? 80 : 135;
        List<Edges.Box> found = new Edges(p, w, h).find(top, low, wide);       // below the tabs and bookmarks
        for (Edges.Box b : found) { b.x1 = Math.max(b.x1, 10); b.x2 = Math.min(b.x2, w - 10); }
        if ("game".equals(kind)) for (java.util.Iterator<Edges.Box> i = found.iterator(); i.hasNext(); ) {       // not where one aims
            Edges.Box b = i.next();
            if (b.x1 > w * 0.3 && b.x2 < w * 0.7 && b.y > h * 0.42 && b.y < h * 0.68) i.remove();
        }
        if (part) for (java.util.Iterator<Edges.Box> i = found.iterator(); i.hasNext(); ) { Edges.Box b = i.next(); if (!fits(new Rectangle(screen.x + b.x1, screen.y + b.y, b.x2 - b.x1, 1))) i.remove(); }
        List<Ledge> stay = new ArrayList<Ledge>(), order = new ArrayList<Ledge>(used);
        for (Ledge l : list) if (!order.contains(l)) order.add(l);
        boolean moved = false;
        int page = 0;                                                               // how far the page has moved, if somebody could tell
        for (Ledge l : order) {
            Edges.Box b = l.box, same = null, shifted = null;
            if (part && (b.x2 > w - 4 || b.y > low || !fits(l.place()))) { lost(l); moved = true; continue; }      // the window has become smaller, or this part of it is off the screen
            for (Edges.Box f : found) {
                if (f.alike(b)) { same = f; break; }
                if (Math.abs(f.x1 - b.x1) <= 4 && Math.abs(f.x2 - b.x2) <= 4 && Math.abs(f.y - b.y) <= 200 && (shifted == null || Math.abs(f.y - b.y) < Math.abs(shifted.y - b.y))) shifted = f;
            }
            if (same != null) {
                if (Math.abs(same.y - b.y) > 1 || Math.abs(same.x1 - b.x1) > 4 || Math.abs(same.x2 - b.x2) > 4) l.box = same;
                l.look = Edges.look(p, w, h, l.box, tight); l.missed = 0; stay.add(l); continue;
            }
            boolean sat = used.contains(l);
            double v = Edges.still(p, w, h, b, l.look, tight);
            if (v < 0 || v >= 0.55) {                                                   // hidden behind them, or simply not found this time
                if (!sat && v > 0) l.look = Edges.look(p, w, h, b, tight);
                l.missed = 0; stay.add(l); continue;
            }
            int by = sat && l.look != null ? Edges.moved(p, w, h, b, l.look, tight, 700) : page != 0 && Edges.still(p, w, h, b.at(page), l.look, tight) >= 0.8 ? page : Integer.MIN_VALUE;
            if (by != Integer.MIN_VALUE) {
                if (b.y + by < top || b.y + by > low) { lost(l); moved = true; continue; }      // off the page
                if (sat) page = by;
                l.box = b.at(by); l.missed = 0; stay.add(l); moved = true;
                if (!sat) l.look = Edges.look(p, w, h, l.box, tight);
                continue;
            }
            if (sat && shifted != null) { l.box = shifted; l.look = Edges.look(p, w, h, shifted, tight); l.missed = 0; stay.add(l); moved = true; continue; }        // the page is being scrolled
            if (sat && ++l.missed < 3) { stay.add(l); moved = true; continue; }
            lost(l);
            moved |= sat;
        }
        for (java.util.Iterator<Ledge> i = stay.iterator(); i.hasNext(); ) {           // the page has brought one thing to where another was: one of them is enough, and it must be the one somebody sits on
            Ledge l = i.next();
            Ledge twice = null;
            if (!used.contains(l)) for (Ledge o : stay) { if (o == l) break; if (same(o.box, l.box)) { twice = o; break; } }
            if (twice != null) { l.gone = true; joined.add(new Ledge[]{twice, l}); i.remove(); }
        }
        List<Object[]> again = new ArrayList<Object[]>();
        for (Edges.Box f : found) {
            boolean known = false;
            for (Ledge l : stay) if (same(l.box, f)) known = true;
            if (known) continue;
            long first = now;
            for (Object[] o : maybe) if (((Edges.Box) o[0]).alike(f)) first = (Long) o[1];
            if (now - first >= (full ? 1300 : 600) && stay.size() < 14) { Ledge l = new Ledge(f); l.look = Edges.look(p, w, h, f, tight); stay.add(l); } else again.add(new Object[]{f, first});
        }
        maybe = again;
        list = Collections.unmodifiableList(stay);
        if (moved) { hurry = System.currentTimeMillis() + 900; return 60; }
        return !again.isEmpty() ? 750 : stay.isEmpty() ? 2500 : 3500;
    }

    /** In about the same place. */
    private static boolean same(Edges.Box a, Edges.Box b) { return Math.abs(a.y - b.y) <= 14 && Math.min(a.x2, b.x2) - Math.max(a.x1, b.x1) > 20; }

    private static int[] picture(int x, int y, int w, int h) {
        looks.incrementAndGet();
        if (mockPicture != null) {
            int[] all = mockPicture.get(), r = new int[w * h];
            for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) r[j * w + i] = all[Math.min(screen.height - 1, y + j) * screen.width + Math.min(screen.width - 1, x + i)];
            return r;
        }
        return mockFront != null ? null : Win.picture(screen.x + x, screen.y + y, w, h);
    }

    /** Only loaded on Windows. */
    private static final class Win {
        interface Gdi extends StdCallLibrary {
            Gdi I = (Gdi) Native.loadLibrary("gdi32", Gdi.class);
            Pointer CreateCompatibleDC(Pointer dc);
            Pointer CreateDIBSection(Pointer dc, Pointer info, int use, Pointer[] bits, Pointer section, int offset);
            Pointer SelectObject(Pointer dc, Pointer o);
            boolean BitBlt(Pointer to, int x, int y, int w, int h, Pointer from, int sx, int sy, int how);
            boolean DeleteObject(Pointer o);
            boolean DeleteDC(Pointer dc);
            boolean GdiFlush();
        }
        interface User extends StdCallLibrary {
            User I = (User) Native.loadLibrary("user32", User.class);
            Pointer GetDC(Pointer w);
            int ReleaseDC(Pointer w, Pointer dc);
        }

        private static int[] whole;                       // used again every time: 5 MB of rubbish every few seconds would make the movements stutter

        /** That part of the screen as it is now (without the mouse pointer), or null. A large picture is only good until the next one. */
        static int[] picture(int x, int y, int w, int h) {
            Pointer sc = User.I.GetDC(null);
            if (sc == null) return null;
            Pointer mem = null, bm = null, old = null;
            try {
                mem = Gdi.I.CreateCompatibleDC(sc);
                Memory info = new Memory(44);
                info.clear();
                info.setInt(0, 40); info.setInt(4, w); info.setInt(8, -h); info.setShort(12, (short) 1); info.setShort(14, (short) 32);
                Pointer[] bits = new Pointer[1];
                bm = Gdi.I.CreateDIBSection(sc, info, 0, bits, null, 0);
                if (mem == null || bm == null || bits[0] == null) return null;
                old = Gdi.I.SelectObject(mem, bm);
                if (!Gdi.I.BitBlt(mem, 0, 0, w, h, sc, x, y, 0x00CC0020)) return null;
                Gdi.I.GdiFlush();
                int n = w * h;
                int[] r = n < 200000 ? new int[n] : whole != null && whole.length == n ? whole : (whole = new int[n]);
                bits[0].read(0, r, 0, n);
                return r;
            } finally {
                if (old != null) Gdi.I.SelectObject(mem, old);
                if (bm != null) Gdi.I.DeleteObject(bm);
                if (mem != null) Gdi.I.DeleteDC(mem);
                User.I.ReleaseDC(null, sc);
            }
        }

        private static com.sun.jna.platform.win32.WinDef.HWND last = null;
        private static String[] was = null;                // the smaller window: title, class, "part", its number
        private static final com.sun.jna.platform.win32.User32 U = com.sun.jna.platform.win32.User32.INSTANCE;
        interface More extends StdCallLibrary {
            More I = (More) Native.loadLibrary("user32", More.class);
            boolean IsIconic(Pointer w);
            Pointer GetWindow(Pointer w, int which);
            int GetWindowLongW(Pointer w, int what);
        }
        interface Dwm extends StdCallLibrary {
            Dwm I = (Dwm) Native.loadLibrary("dwmapi", Dwm.class);
            int DwmGetWindowAttribute(Pointer w, int what, com.sun.jna.ptr.IntByReference to, int size);
        }
        private static Rectangle rect(com.sun.jna.platform.win32.WinDef.HWND w) {
            com.sun.jna.platform.win32.WinDef.RECT r = new com.sun.jna.platform.win32.WinDef.RECT();
            return w != null && U.GetWindowRect(w, r) && r.left > -30000 ? new Rectangle(r.left, r.top, r.right - r.left, r.bottom - r.top) : null;
        }
        /** Is the big window still open behind our own one (talk box, menu)? */
        static boolean still() { return last != null && U.IsWindowVisible(last) && rect(last) != null; }
        /** Where the smaller window is now; null: nowhere. */
        static Rectangle place() { return was == null || !still() ? null : rect(last); }

        /** Does another window lie over it? Goes through everything above it; ours and those one can click through do not count. */
        private static boolean hidden(com.sun.jna.platform.win32.WinDef.HWND w, Rectangle at) {
            Pointer p = w.getPointer();
            for (int i = 0; i < 400; i++) {
                p = More.I.GetWindow(p, 3);
                if (p == null) return false;
                com.sun.jna.platform.win32.WinDef.HWND o = new com.sun.jna.platform.win32.WinDef.HWND(p);
                if (!U.IsWindowVisible(o) || More.I.IsIconic(p) || (More.I.GetWindowLongW(p, -20) & 0x20) != 0) continue;
                Rectangle r = rect(o);
                if (r == null) continue;
                r = r.intersection(at);
                if (r.isEmpty() || (double) r.width * r.height < 0.03 * at.width * at.height) continue;
                char[] c = new char[64];
                int n = U.GetClassName(o, c, c.length);
                if (new String(c, 0, Math.max(0, n)).startsWith("SunAwt")) continue;
                com.sun.jna.ptr.IntByReference cloaked = new com.sun.jna.ptr.IntByReference();
                try { if (Dwm.I.DwmGetWindowAttribute(p, 14, cloaked, 4) == 0 && cloaked.getValue() != 0) continue; } catch (Throwable t) { }
                return true;
            }
            return false;
        }
        /** The user does something else, but the smaller window is still there to be seen: they may stay in it. */
        private static Object[] stay() {
            if (was == null || !still() || More.I.IsIconic(last.getPointer())) { was = null; return null; }
            Rectangle at = rect(last);
            if (at == null || hidden(last, at)) { was = null; return null; }
            char[] ttl = new char[512]; int t = U.GetWindowText(last, ttl, ttl.length);                               // it may show something else by now
            was = new String[]{t > 0 ? new String(ttl, 0, t) : "", was[1], was[2], was[3]};
            return new Object[]{was, at};
        }

        /** {{title, class, "full"/"max"/"part"}, its screen or place} of the window in front; OURS for our own windows; null: nothing for them. */
        static Object[] front() {
            com.sun.jna.platform.win32.WinDef.HWND hw = U.GetForegroundWindow();
            if (hw == null) return null;
            char[] cls = new char[128], ttl = new char[512];
            int n = U.GetClassName(hw, cls, cls.length), t = U.GetWindowText(hw, ttl, ttl.length);
            String c = n > 0 ? new String(cls, 0, n) : "", title = t > 0 ? new String(ttl, 0, t) : "";
            if (c.startsWith("SunAwt") || c.equals("Shell_TrayWnd") || c.equals("Windows.UI.Core.CoreWindow")) {       // taskbar, start menu: the big window is still behind it
                if (was == null) return OURS;
                return stay();
            }
            if (c.equals("MultitaskingViewFrame")) { was = null; return null; }
            if (c.equals("Progman") || c.equals("WorkerW")) return stay();
            Rectangle win = rect(hw);
            if (win == null) return null;
            for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle s = d.getDefaultConfiguration().getBounds();
                Rectangle both = win.intersection(s);
                if (both.isEmpty() || both.width < s.width * 0.94 || both.height < s.height * 0.88 || win.y > s.y + 60) continue;
                last = hw; was = null;
                return new Object[]{new String[]{title, c, win.contains(s) ? "full" : "max"}, s};
            }
            boolean good = win.width >= 420 && win.height >= 300 && NeuroCfg.on("SitInWindows") && kind(title, c, false) != null;
            if (!good || last != null && was != null && !last.equals(hw) && !used().isEmpty()) {                       // somebody sits in the other one and it can still be seen: not for a window next to it
                Object[] o = stay();
                if (o != null || !good) { if (o == null) last = null; return o; }
            }
            last = hw;
            was = new String[]{title, c, "part", "w" + Pointer.nativeValue(hw.getPointer())};
            return new Object[]{was, win};
        }
    }
}
