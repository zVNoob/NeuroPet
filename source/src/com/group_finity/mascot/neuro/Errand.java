package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.action.Action;
import com.group_finity.mascot.action.Inner;
import com.group_finity.mascot.action.Stay;
import com.group_finity.mascot.behavior.UserBehavior;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.environment.Area;
import java.awt.Point;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What one of them was about to do when it fell. The engine forgets it: after a fall it picks any next behaviour, so running to the mouse or to
 * somebody for a hug ended at every edge. Now it gets up and goes on. When only one of the two has come down, the other one follows for the hug.
 * Anything else that happens to it in between (grabbed, petted, another wish, another idea) and the errand is off.
 */
public final class Errand {
    private static final Logger log = Logger.getLogger(Errand.class.getName());
    /** So many falls on one errand, and so long altogether: then it has had enough. */
    static final int TRIES = 6;
    static final long LONGEST = 60000, WAIT = 20000;
    /** Steps it stands before it runs on (0.3 s). */
    static final int BREATH = 8;
    private static final Set<String> TO_SOMEBODY = new HashSet<String>(Arrays.asList("HugEvil", "HugNeuro", "HurlEvil", "ThrowTutel"));
    private static final Set<String> TOGETHER = new HashSet<String>(Arrays.asList("IHugYou", "IHurlYou"));
    private static final String FALL = "Fall";

    private static final class Goal {
        final String name;
        final WeakReference<Mascot> to;
        final long since = System.currentTimeMillis();
        /** The behaviour it is in until it can go on. */
        String until = FALL;
        int falls, stood;
        long waiting;
        Goal(String name, Mascot to) { this.name = name; this.to = to == null ? null : new WeakReference<Mascot>(to); }
        Mascot to() { return to == null ? null : to.get(); }
    }

    private static final Map<Mascot, Goal> goals = Collections.synchronizedMap(new WeakHashMap<Mascot, Goal>());
    /** Whom each of them was last running to, and as what. */
    private static final Map<Mascot, Object[]> runs = Collections.synchronizedMap(new WeakHashMap<Mascot, Object[]>());
    /** Test hook: what has been taken up again. */
    public static volatile java.util.function.BiConsumer<Mascot, String> resumed = null;

    private Errand() {}

    /** Is it about to go on with something? */
    public static boolean pending(Mascot m) { return goals.containsKey(m); }
    static void forget(Mascot m) { goals.remove(m); }

    /** Is somebody on the way to this one, after a fall of either of them? */
    public static boolean awaited(Mascot m) {
        if (goals.isEmpty()) return false;
        synchronized (goals) {
            for (Map.Entry<Mascot, Goal> e : goals.entrySet()) { Goal g = e.getValue(); if (g.to != null && g.to() == m && !old(g) && here(e.getKey())) return true; }
        }
        return false;
    }

    /** It has found somebody to run to. */
    public static void runsTo(Mascot m, Mascot to) { runs.put(m, new Object[]{Brain.behaviorName(m), new WeakReference<Mascot>(to)}); }

    /** In the air just now: whoever is running to it lets it land first. */
    public static boolean inTheAir(Mascot m) { return Brain.behaviorName(m).equals(FALL) && !Brain.onFloor(m); }

    /** A behaviour begins: one that has nothing to do with the errand ends it. */
    public static void begins(Mascot m, String name) {
        Goal g = goals.get(m);
        if (g != null && !name.equals(FALL) && !name.equals(g.name) && !name.equals(g.until)) goals.remove(m);
    }

    /** The ground is gone from under it while it was doing this. */
    public static void fell(Mascot m, String name) {
        try {
            Goal g = goals.get(m);
            if (name.equals(FALL) || g != null && name.equals(g.until)) {                   // still the same fall
                if (g != null) { g.until = FALL; g.stood = 0; g.waiting = 0; }
                return;
            }
            String what = name;
            Mascot to = null;
            if (TO_SOMEBODY.contains(name) || TOGETHER.contains(name)) {
                Object[] r = runs.get(m);
                to = r == null ? null : (Mascot) ((WeakReference<?>) r[1]).get();
                if (to == null || TO_SOMEBODY.contains(name) && !name.equals(r[0])) { goals.remove(m); return; }
                what = (String) r[0];
                if (TOGETHER.contains(name)) { NeuroExtras.markBusy(m, 0); NeuroExtras.markBusy(to, 0); }       // the hug broke off: they are free again
            } else if (!name.equals("ChaseMouse") && !name.equals("AskForHugs")) { goals.remove(m); return; }
            if (g == null || !g.name.equals(what) || g.to() != to || old(g)) { g = new Goal(what, to); goals.put(m, g); }
            g.until = FALL;
            g.stood = 0;
            g.waiting = 0;
            if (++g.falls > TRIES) goals.remove(m);
        } catch (Throwable t) { log.log(Level.FINE, "fell", t); }
    }

    private static boolean old(Goal g) { return System.currentTimeMillis() - g.since > LONGEST; }

    /**
     * Every step of a behaviour, from the engine: true when it has gone on with its errand, which is a new behaviour then.
     * finished: this behaviour is at its end and the engine would pick another one.
     */
    public static boolean goesOn(Mascot m, String name, Action action, boolean finished) {
        Goal g = goals.get(m);
        if (finished && (g == null || g.to == null) && !TOGETHER.contains(name) && awaited(m) && stays(m)) return true;
        if (g == null) {
            if (!finished || !TO_SOMEBODY.contains(name)) return false;
            g = follows(m, name);
            if (g == null) return false;
            goals.put(m, g);
        }
        try {
            if (old(g) || g.waiting > 0 && System.currentTimeMillis() - g.waiting > WAIT) { goals.remove(m); return false; }
            if (name.equals(g.name)) {
                if (finished && !(TO_SOMEBODY.contains(name) && lower(m, g.to()))) goals.remove(m);              // done, or there is nothing to run after
                if (!finished || !goals.containsKey(m)) return false;
            } else if (!name.equals(g.until)) return false;
            if (!finished && name.equals(FALL) && (!Brain.onFloor(m) || !(Inner.of(action) instanceof Stay) || ++g.stood < BREATH)) return false;       // falling, bouncing, getting up
            if (!finished && !name.equals(FALL) && g.waiting == 0) return false;            // on its way down
            return go(m, g, name, finished);
        } catch (Throwable t) {
            log.log(Level.FINE, "goes on", t);
            goals.remove(m);
            return false;
        }
    }

    /** The one it was running to has come down (a window closed, somebody grabbed it and let go): it goes after it. */
    private static Goal follows(Mascot m, String name) {
        Object[] r = runs.get(m);
        if (r == null || !name.equals(r[0])) return null;
        Mascot to = (Mascot) ((WeakReference<?>) r[1]).get();
        return lower(m, to) && !NeuroExtras.isBusy(to) ? new Goal(name, to) : null;
    }

    private static boolean here(Mascot o) { return o != null && o.getManager() != null && !o.isDragging(); }
    private static boolean lower(Mascot m, Mascot o) { return here(o) && Brain.onFloor(m) && o.getAnchor().y > m.getAnchor().y + 4; }

    private static boolean go(Mascot m, Goal g, String now, boolean finished) throws Exception {
        Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
        if (c == null || !c.getBehaviorNames().contains(g.name)) { goals.remove(m); return false; }      // it has changed into somebody else
        Mascot to = g.to();
        if (g.to != null && !here(to)) { goals.remove(m); return false; }
        if (g.to == null || NeuroExtras.menuBlockReason(m, c, g.name) == null) {
            if (!Brain.onFloor(m) && !g.name.equals("ChaseMouse")) { goals.remove(m); return false; }     // it caught hold of a wall
            g.stood = 0;
            g.waiting = 0;
            m.setBehavior(c.buildBehavior(g.name));
            log.log(Level.INFO, "Errand: {0}[{1}] goes on with {2}", new Object[]{m, m.getImageSet(), g.name});
            if (resumed != null) resumed.accept(m, g.name);
            return true;
        }
        if (NeuroExtras.isBusy(to)) { goals.remove(m); return false; }                                    // somebody else was faster
        if (lower(m, to)) {                                                                               // it goes down as well
            UserBehavior b = jump(m, c, to.getAnchor().x);
            if (b == null) { goals.remove(m); return false; }
            g.until = "JumpFromLeftEdgeOfIE";
            g.waiting = 0;
            m.setBehavior(b);
            return true;
        }
        if (g.waiting == 0) g.waiting = System.currentTimeMillis();
        if (Brain.onFloor(to) && to.getAnchor().y < m.getAnchor().y - 4 && (g.stood++ & 7) == 0) comeDown(to, m.getAnchor().x);
        String wait = waits(c, g.name);
        if (now.equals(wait) && !finished) return false;
        g.until = wait;
        m.setBehavior(c.buildBehavior(wait));                                                             // with open arms until the other one is there
        return true;
    }

    private static String waits(Configuration c, String goal) { return goal.startsWith("Hug") && c.getBehaviorNames().contains("AskForHugs") ? "AskForHugs" : "StandUp"; }

    /** Somebody is coming: it stays where it is instead of going for a walk or up the wall. */
    private static boolean stays(Mascot m) {
        try {
            if (!Brain.onFloor(m) || NeuroExtras.isBusy(m) || m.isDragging()) return false;
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            goals.remove(m);
            m.setBehavior(c.buildBehavior(waits(c, "Hug")));
            return true;
        } catch (Throwable t) { log.log(Level.FINE, "stays", t); return false; }
    }

    /** From wherever it stands: runs to the nearer edge and jumps, as when it comes to the mouse. Null when it stands on nothing with an edge. */
    private static UserBehavior jump(Mascot m, Configuration c, int x) throws Exception {
        Area w = m.getEnvironment().getActiveIE();
        Point p = m.getAnchor();
        if (!w.isVisible() || !w.getTopBorder().isOn(p)) return null;
        boolean left = p.x - w.getLeft() + Math.abs(w.getLeft() - x) <= w.getRight() - p.x + Math.abs(w.getRight() - x);
        Action a = c.buildAction(left ? "DashIeCeilingLeftEdgeFromJump" : "DashIeCeilingRightEdgeFromJump", new HashMap<String, String>());
        return new UserBehavior("JumpFromLeftEdgeOfIE", a, c);
    }

    /** The other one is still up there: it comes down to the one that fell. */
    private static void comeDown(Mascot o, int x) throws Exception {
        String b = Brain.behaviorName(o);
        if (NeuroExtras.isBusy(o) || Petting.isOn(o) || Ledges.travels(o) || Brain.contact(b) || b.equals("Dragged") || b.equals("Thrown") || b.equals(FALL) || b.startsWith("JumpFrom")) return;
        UserBehavior j = jump(o, Main.getInstance().getConfiguration(o.getImageSet()), x);
        if (j != null) o.setBehavior(j);
    }
}
