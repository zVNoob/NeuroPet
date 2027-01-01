package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.action.ActionBase;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.animation.Pose;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.config.Entry;
import com.group_finity.mascot.animation.Hotspot;
import com.group_finity.mascot.script.Variable;
import java.awt.Point;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Which list of pictures a motion shows, decided anew at every step.
 * <ul>
 *   <li>「補幀」: conf/actions.xml has the drawn pictures in between, conf/actions_original.xml the motions exactly as they came with the characters.</li>
 *   <li>On top of a window, or of a picture or a button on a page: the originals for sitting, lying and landing end in a straight cut at the floor. The
 *       taskbar hides that; up there she looked cut in half. So up there her legs hang down instead.</li>
 * </ul>
 */
public final class Frames {
    private static final Logger log = Logger.getLogger(Frames.class.getName());
    private Frames() {}

    // ------------------------------------------------------------ the switch

    private static volatile int mode = 2;
    private static volatile long readAt = 0;

    /** 0: only the original pictures, 1: pictures in between for walking and running, 2: for every motion. */
    static int mode() {
        long t = System.nanoTime() | 1;
        if (readAt == 0 || t - readAt > 300000000L) { mode = !on() ? 0 : "walk".equals(NeuroCfg.get("TweenWhat")) ? 1 : 2; readAt = t; }
        return mode;
    }

    public static boolean on() { return NeuroCfg.on("Tween") && !Brain.eco(); }

    public static void set(boolean on) {
        NeuroCfg.setAndStore("Tween", Boolean.toString(on));
        changed();
    }

    /** The settings were changed: use them from the next step on. */
    public static void changed() {
        readAt = 0;
        prepare();
    }

    /** Reads the original motions now, in the background, so that nobody stops for a moment when they are wanted. */
    static void prepare() {
        if (mode() == 2) return;
        Thread t = new Thread("Neuro-Frames") {
            @Override public void run() { for (Mascot m : Brain.mascots()) try { original(Main.getInstance().getConfiguration(m.getImageSet()), m.getImageSet()); } catch (Throwable x) { log.log(Level.WARNING, "original motions", x); } }
        };
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------ which list

    /** Motions whose pictures end in a straight cut at the floor, and what is shown instead high up. */
    private static final Map<String, String> HIGH = new HashMap<String, String>();
    static {
        for (String s : new String[]{"Sit", "SitAndLookUp", "SitAndLookAtMouse", "Sprawl", "HurledSprawlAction"}) HIGH.put(s, "sit");
        for (String s : new String[]{"SitBlush", "SprawlActionBlush", "HurledSprawlActionBlush"}) HIGH.put(s, "pat");
        for (String s : new String[]{"Bouncing", "DivideBounce", "HurledBounce"}) HIGH.put(s, "land");
        HIGH.put("Creep", "walk");
    }

    /** Is what it stands on not the floor? */
    static boolean high(Mascot m) {
        Point p = m.getAnchor();
        return p != null && p.y < m.getEnvironment().getWorkArea().getBottom() - 3;
    }

    /** She sits up there and is being petted: she just stays like this. */
    static boolean petted(Mascot m, String behavior) {
        return high(m) && (behavior.equals("SitDownBlush") || behavior.equals("SprawlBlush") || behavior.equals("HurledSprawlBlush"));
    }

    private static final Map<String, Boolean> walking = new ConcurrentHashMap<String, Boolean>();
    private static final Pattern WALK = Pattern.compile("/(walk|run|dash)_\\d"), CUT = Pattern.compile("[/_](18|shime18|19|shime19)[_.]");

    private static boolean walking(String name, List<Animation> own) {
        Pose first = own.get(0).getPoseAt(0);
        if (first == null) return false;
        String firstPath = "/" + first.imageKey().path().replace('\\', '/');
        String key = name + firstPath;
        Boolean b = walking.get(key);
        if (b == null) {
            b = false;
            for (Animation a : own) for (Pose p : poses(a)) if (WALK.matcher("/" + p.imageKey().path().replace('\\', '/')).find()) b = true;
            walking.put(key, b);
        }
        return b;
    }

    /** The list of pictures the motion {@code name} shows now ({@code own}: the ones it came with). null: its own. Called several times in every step. */
    public static String which(Mascot m, String name, List<Animation> own) {
        if (m == null || name == null || own.isEmpty()) return null;
        try {
            int k = mode();
            String h = HIGH.get(name);
            boolean original = (k == 0 || k == 1 && !walking(name, own)) && !"pat".equals(h) && !name.equals("StandingBlush");      // a stroked head always moves: that is no picture in between
            if (h != null && high(m)) return ((h.equals("walk") ? k == 0 : original) ? "0" : "1") + h;
            return original ? "0" : null;
        } catch (Throwable t) { return null; }
    }

    /** Makes the list {@link #which} has named, or null when there is none for this character. */
    public static List<Animation> build(Mascot m, String which, String name) {
        try {
            Configuration now = Main.getInstance().getConfiguration(m.getImageSet()), old = which.charAt(0) == '0' ? original(now, m.getImageSet()) : null, c = old != null ? old : now;
            String h = which.substring(1);
            if (h.isEmpty()) return old == null ? null : of(old, name);
            if (h.equals("sit")) return of(c, "SitAndDangleLegs");
            if (h.equals("walk")) return of(c, "Walk");
            if (h.equals("pat")) {
                List<Animation> own = of(c, "PatHigh");
                if (own != null) return own;
                //                                                        // Evil has a picture with closed eyes; Neuro's are closed anyway
                List<Animation> l = of(c, "SitWithLegsDown");
                if (l == null) return null;
                Pose best = null;
                for (Animation a : l) for (Pose p : poses(a)) if (best == null || p.imageKey().path().endsWith("w.png")) best = p;
                return one(Collections.singletonList(lasting(best, 250)));
            }
            List<Animation> l = of(c, "Bouncing");                                          // only the end of it: she stands and pulls herself together
            if (l == null) return null;
            List<Pose> rest = new ArrayList<Pose>();
            int steps = 0;
            for (Pose p : poses(l.get(0))) { if (CUT.matcher("/" + p.imageKey().path().replace('\\', '/')).find()) { rest.clear(); steps = 0; } else { rest.add(p); steps += p.duration(); } }
            if (rest.isEmpty()) return null;
            if (steps < 10) rest.set(0, lasting(rest.get(0), rest.get(0).duration() + 10 - steps));
            return one(rest);
        } catch (Throwable t) { log.log(Level.WARNING, "pictures of " + name, t); return null; }
    }

    private static Pose lasting(Pose p, int steps) { return new Pose(p.imageKey(), 0, 0, steps, null); }
    private static List<Animation> one(List<Pose> l) throws Exception {
        int duration = 0;
        for (Pose p : l) duration += p.duration();
        return Collections.singletonList(new Animation(Variable.parse("true"), l, Collections.<Hotspot>emptyList(), false, duration));
    }

    static List<Pose> poses(Animation a) {
        List<Pose> l = new ArrayList<Pose>();
        for (int t = 0, n = a.getDuration(); t < n; ) { Pose p = a.getPoseAt(t); if (p == null || p.duration() <= 0) break; l.add(p); t += p.duration(); }
        return l;
    }

    private static List<Animation> of(Configuration c, String action) {
        try { List<Animation> l = ActionBase.neuroAnimations(c.buildAction(action, new HashMap<String, String>())); return l == null || l.isEmpty() ? null : l; }
        catch (Exception e) { return null; }                                                // this character cannot do that
    }

    // ------------------------------------------------------------ the original motions

    private static final Map<Configuration, Configuration[]> originals = new WeakHashMap<Configuration, Configuration[]>();       // read again together with the others (another size)

    private static Configuration original(Configuration now, String set) {
        synchronized (originals) {
            Configuration[] c = originals.get(now);
            if (c == null) {
                c = new Configuration[1];
                File f = new File("./img/" + set + "/conf/actions_original.xml");
                if (f.exists()) try {
                    Configuration o = new Configuration();
                    o.load(new Entry(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getDocumentElement()), set);
                    c[0] = o;
                } catch (Throwable t) { log.log(Level.WARNING, "original motions of " + set, t); }
                originals.put(now, c);
            }
            return c[0];
        }
    }
}
