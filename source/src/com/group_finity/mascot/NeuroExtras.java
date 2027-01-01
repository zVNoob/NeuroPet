package com.group_finity.mascot;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;

/**
 * Neuro Combined additions (personal build): activity level, click-through,
 * remembered positions and a --choose start-up flag. Ported in spirit from the
 * web-mascot "activity level" presets (CommentOut64/web-mascot, GPL-3.0).
 */
public final class NeuroExtras {
    private static final Logger log = Logger.getLogger(NeuroExtras.class.getName());
    public static boolean forceChooser = false;
    private static volatile boolean clickThroughCache = false;
    private static volatile String levelCache = "normal";
    private static volatile boolean collisionCache = true;
    private static final Map<String, Deque<Point>> startupAnchors = new HashMap<String, Deque<Point>>();
    private static volatile boolean startupPhase = true;

    private static final Set<String> IDLE = new HashSet<String>(Arrays.asList(
        "SitDown", "SitWhileDanglingLegs", "LieDown", "SitAndFaceMouse", "StandUp",
        "WalkLeftAlongFloorAndSit", "WalkRightAlongFloorAndSit", "WalkLeftAndSit", "WalkRightAndSit",
        "WalkLeftAlongIEAndSit", "WalkRightAlongIEAndSit", "SitOnTheLeftEdgeOfIE", "SitOnTheRightEdgeOfIE",
        "HoldOntoWall", "HoldOntoCeiling", "HoldOntoIEWall"));
    private static final Set<String> SIT_FAMILY = new HashSet<String>(Arrays.asList(
        "SitDown", "SitWhileDanglingLegs", "LieDown", "SitAndFaceMouse",
        "WalkLeftAlongFloorAndSit", "WalkRightAlongFloorAndSit", "WalkLeftAndSit", "WalkRightAndSit",
        "WalkLeftAlongIEAndSit", "WalkRightAlongIEAndSit"));

    private NeuroExtras() {}

    private static java.util.Properties props() { return Main.getInstance().getProperties(); }

    public static void reload() {
        String l = props().getProperty("ActivityLevel", "normal").trim().toLowerCase();
        if (!l.equals("calm") && !l.equals("active")) l = "normal";
        levelCache = l;
        clickThroughCache = Boolean.parseBoolean(props().getProperty("ClickThrough", "false"));
        collisionCache = Boolean.parseBoolean(props().getProperty("ThrowCollision", "true"));
        try { scalingCache = Double.parseDouble(props().getProperty("Scaling", "1.0")); } catch (Exception e) { scalingCache = 1.0; }
    }

    private static volatile double scalingCache = 1.0;
    public static double scaling() { return scalingCache; }
    /** Stands in for a window the mascots should ignore. */
    public static final com.group_finity.mascot.environment.Area NO_WINDOW = new com.group_finity.mascot.environment.Area();
    static { NO_WINDOW.setVisible(false); }

    /** True when a mascot on this window's upper edge would be (mostly) above the screen, where nobody can see it. */
    public static boolean topOutOfSight(com.group_finity.mascot.environment.Area window, java.util.Collection<com.group_finity.mascot.environment.Area> screens) {
        if (window == null || !window.isVisible()) return false;
        int need = (int) Math.round(90 * scalingCache);         // a mascot is about 120 px tall
        for (com.group_finity.mascot.environment.Area s : screens) {
            boolean across = window.getLeft() < s.getRight() && window.getRight() > s.getLeft();
            if (across && s.getTop() + need <= window.getTop() && window.getTop() <= s.getBottom()) return false;
        }
        return true;
    }

    public static String level() { return levelCache; }
    public static boolean isClickThrough() { return clickThroughCache; }

    /** web-mascot behaviorWeights presets (calm = classic, normal, active). */
    private static Double weightOverride(String name) {
        String l = levelCache;
        if (name.equals("SitAndFaceMouse")) return 8.0;
        if (l.equals("calm")) {
            if (name.equals("HugEvil") || name.equals("HugNeuro") || name.equals("AskForHugs")) return 50.0;
            if (name.equals("NoticeFallingTutel")) return 100.0;
            if (name.equals("HurlEvil")) return 20.0;
        } else if (l.equals("normal")) {
            if (name.equals("HugEvil") || name.equals("HugNeuro") || name.equals("AskForHugs")) return 120.0;
            if (name.equals("NoticeFallingTutel")) return 200.0;
            if (name.equals("HurlEvil")) return 50.0;
        }
        return null;
    }

    public static double weight(String name, int frequency, String previousName) {
        if (frequency <= 0 || name == null) return Math.max(0, frequency);
        double w = frequency;
        Double o = weightOverride(name);
        if (o != null) w = o;
        String l = levelCache;
        boolean idle = IDLE.contains(name) || name.endsWith("Blush");
        if (idle) {
            if (l.equals("calm")) w *= 1.6; else if (l.equals("active")) w *= 0.5;
        }
        if (previousName != null) {
            double repeat = l.equals("calm") ? 0.6 : (l.equals("active") ? 0.35 : 0.4);
            if (name.equals(previousName)) w *= repeat;
            else if (SIT_FAMILY.contains(previousName) && SIT_FAMILY.contains(name)) w *= (1 + repeat) / 2.0;
        }
        return w;
    }

    /** Scales Stay durations (idle hold time) by activity level. */
    public static int scaleStay(int duration) {
        if (duration <= 0 || duration == Integer.MAX_VALUE) return duration;
        String l = levelCache;
        double f = l.equals("calm") ? 1.5 : (l.equals("active") ? 0.5 : 1.0);
        return Math.max(1, (int) Math.round(duration * f));
    }

    static String t(String key, String def) {
        try {
            ResourceBundle b = Main.getInstance().getLanguageBundle();
            if (b != null && b.containsKey(key)) return b.getString(key);
        } catch (Exception e) { }
        return def;
    }

    static void store() {
        try (FileOutputStream out = new FileOutputStream("./conf/settings.properties")) {
            props().store(out, "Shimeji-ee Configuration Options");
        } catch (Exception e) {
            log.log(Level.WARNING, "Failed to save settings", e);
        }
    }

    /** Called by the settings window after it saved engine keys (no "Neuro." prefix). */
    public static void engineSettingsChanged(boolean imagesChanged) {
        reload();
        boolean soundsOn = Boolean.parseBoolean(props().getProperty("Sounds", "true"));
        try {
            Main.getInstance().getSettings().sounds = soundsOn;
            if (!soundsOn) com.group_finity.mascot.sound.Sounds.stopAll();
        } catch (Throwable t) { }
        if (!Boolean.parseBoolean(props().getProperty("RememberPositions", "true"))) { props().remove("SavedPositions"); store(); }
        if (imagesChanged) Main.getInstance().neuroReloadMascots(false);
    }

    public static JPopupMenu buildMenu(final Runnable reenable) {
        JPopupMenu popup = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        String[][] levels = {
            {"calm", t("ActivityCalm", "Calm")},
            {"normal", t("ActivityNormal", "Normal")},
            {"active", t("ActivityActive", "Active")}};
        javax.swing.JLabel title = new javax.swing.JLabel("  " + t("ActivityLevel", "Activity level"));
        popup.add(title);
        for (final String[] lv : levels) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(lv[1], levelCache.equals(lv[0]));
            item.addActionListener(e -> {
                props().setProperty("ActivityLevel", lv[0]);
                reload();
                store();
                if (reenable != null) reenable.run();
            });
            group.add(item);
            popup.add(item);
        }
        popup.addSeparator();
        final JCheckBoxMenuItem ct = new JCheckBoxMenuItem(t("ClickThrough", "Click-through"), clickThroughCache);
        ct.addItemListener(e -> {
            props().setProperty("ClickThrough", Boolean.toString(ct.getState()));
            reload();
            store();
            if (reenable != null) reenable.run();
        });
        popup.add(ct);
        final JCheckBoxMenuItem rp = new JCheckBoxMenuItem(t("RememberPositions", "Remember positions"),
            Boolean.parseBoolean(props().getProperty("RememberPositions", "true")));
        rp.addItemListener(e -> {
            props().setProperty("RememberPositions", Boolean.toString(rp.getState()));
            if (!rp.getState()) props().remove("SavedPositions");
            store();
            if (reenable != null) reenable.run();
        });
        popup.add(rp);
        final JCheckBoxMenuItem tc = new JCheckBoxMenuItem(t("ThrowCollision", "Throw collision"), collisionCache);
        tc.addItemListener(e -> {
            props().setProperty("ThrowCollision", Boolean.toString(tc.getState()));
            reload();
            store();
            if (reenable != null) reenable.run();
        });
        popup.add(tc);
        try {
            popup.addSeparator();
            popup.add(com.group_finity.mascot.neuro.NeuroUi.menuHeader("對話與語音"));
            JCheckBoxMenuItem gm = com.group_finity.mascot.neuro.NeuroUi.gameModeItem();
            gm.addItemListener(e -> { if (reenable != null) reenable.run(); });
            popup.add(gm);
            JCheckBoxMenuItem tw = com.group_finity.mascot.neuro.NeuroUi.tweenItem();
            tw.addItemListener(e -> { if (reenable != null) reenable.run(); });
            popup.add(tw);
            javax.swing.JMenuItem talk = new javax.swing.JMenuItem("跟牠們說話…");
            talk.addActionListener(e -> { com.group_finity.mascot.neuro.NeuroUi.showTalk(); if (reenable != null) reenable.run(); });
            popup.add(talk);
            javax.swing.JMenuItem shut = new javax.swing.JMenuItem("閉嘴");
            shut.addActionListener(e -> { com.group_finity.mascot.neuro.Brain.shutUpAll(); if (reenable != null) reenable.run(); });
            popup.add(shut);
            javax.swing.JMenuItem cfg = new javax.swing.JMenuItem("設定…");
            cfg.addActionListener(e -> { com.group_finity.mascot.neuro.NeuroUi.showSettings(); if (reenable != null) reenable.run(); });
            popup.add(cfg);
        } catch (Throwable neuroErr) { }
        return popup;
    }

    // ---------- remembered positions ----------

    @SuppressWarnings("unchecked")
    private static List<Mascot> snapshot(Manager manager) {
        try {
            Field f = Manager.class.getDeclaredField("mascots");
            f.setAccessible(true);
            List<Mascot> list = (List<Mascot>) f.get(manager);
            return com.group_finity.mascot.neuro.Brain.copy(list);
        } catch (Exception e) {
            log.log(Level.WARNING, "Cannot read mascot list", e);
            return new ArrayList<Mascot>();
        }
    }

    private static boolean onSomeScreen(Point p) {
        try {
            for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle r = d.getDefaultConfiguration().getBounds();
                r = new Rectangle(r.x, r.y, r.width, r.height + 2);
                if (r.contains(p)) return true;
            }
        } catch (Exception e) { }
        return false;
    }

    public static void loadStartupAnchors() {
        startupAnchors.clear();
        if (!Boolean.parseBoolean(props().getProperty("RememberPositions", "true"))) return;
        String saved = props().getProperty("SavedPositions", "");
        for (String entry : saved.split("\\|")) {
            int at = entry.lastIndexOf('@');
            if (at <= 0) continue;
            try {
                String set = entry.substring(0, at);
                String[] xy = entry.substring(at + 1).split(",");
                Point p = new Point(Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim()));
                if (!onSomeScreen(p)) continue;
                Deque<Point> q = startupAnchors.get(set);
                if (q == null) { q = new ArrayDeque<Point>(); startupAnchors.put(set, q); }
                q.add(p);
            } catch (Exception e) { }
        }
    }

    /** Returns a remembered anchor for a mascot created during start-up, or null. */
    public static Point takeStartupAnchor(String imageSet) {
        if (!startupPhase) return null;
        Deque<Point> q = startupAnchors.get(imageSet);
        return q == null ? null : q.poll();
    }

    public static void startupFinished(final Manager manager) {
        startupPhase = false;
        startupAnchors.clear();
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(20000); } catch (InterruptedException e) { return; }
                savePositions(manager);
            }
        }, "NeuroExtras-positions");
        t.setDaemon(true);
        t.start();
    }

    private static final Object SAVE_LOCK = new Object();
    private static final Object COLLISION_LOCK = new Object();

    public static void savePositions(Manager manager) {
      synchronized (SAVE_LOCK) {
        try {
            if (manager == null || !Boolean.parseBoolean(props().getProperty("RememberPositions", "true"))) return;
            List<Mascot> list = snapshot(manager);
            if (list.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            for (Mascot m : list) {
                Point a = m.getAnchor();
                if (a == null || !onSomeScreen(a) || com.group_finity.mascot.neuro.Clones.isClone(m)) continue;     // a temporary clone must not take the original's place
                if (sb.length() > 0) sb.append('|');
                sb.append(m.getImageSet()).append('@').append(a.x).append(',').append(a.y);
            }
            if (sb.length() == 0) return;
            String value = sb.toString();
            if (value.equals(props().getProperty("SavedPositions"))) return;
            props().setProperty("SavedPositions", value);
            store();
        } catch (Exception e) {
            log.log(Level.WARNING, "Failed to save positions", e);
        }
      }
    }

    // ---------- throw collision ----------
    private static final int MAX_GENERATION = 2;          // user throw = 0, knocked = 1, chain = 2 (cannot knock further)
    private static final double MIN_SPEED = 7.0;          // px per tick
    private static final long PAIR_COOLDOWN_MS = 1200;
    private static final long KNOCK_IMMUNITY_MS = 700;
    private static final int MAX_KNOCKS_PER_SECOND = 8;
    private static final Map<Mascot, Integer> throwGen = new java.util.WeakHashMap<Mascot, Integer>();
    private static final Map<Mascot, double[]> pendingVelocity = new java.util.WeakHashMap<Mascot, double[]>();
    private static final Map<Mascot, Long> lastKnocked = new java.util.WeakHashMap<Mascot, Long>();
    private static final Map<String, Long> pairCooldown = new HashMap<String, Long>();
    private static final Deque<Long> recentKnocks = new ArrayDeque<Long>();

    public static void markUserThrow(Mascot m) {
        synchronized (COLLISION_LOCK) { if (collisionCache) throwGen.put(m, 0); }
        com.group_finity.mascot.neuro.Brain.onRelease(m);
    }

    public static int takeThrowGeneration(Mascot m) {
      synchronized (COLLISION_LOCK) {
        Integer g = throwGen.remove(m);
        return g == null ? -1 : g;
      }
    }

    public static double[] takePendingVelocity(Mascot m) {
      synchronized (COLLISION_LOCK) {
        double[] v = pendingVelocity.remove(m);
        if (v == null) return null;
        if (System.currentTimeMillis() - (long) v[2] > 500) return null;
        return v;
      }
    }

    /** Its next fall begins with this speed. */
    public static void flies(Mascot m, double vx, double vy) { synchronized (COLLISION_LOCK) { pendingVelocity.put(m, new double[]{vx, vy, System.currentTimeMillis()}); } }
    /** Startled: a little hop into the air. */
    public static boolean hop(Mascot m, double vx, double vy) {
        try {
            com.group_finity.mascot.config.Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            flies(m, vx, vy);
            m.setCursorPosition(null);
            m.setBehavior(c.buildBehavior(c.getSchema().getString("Thrown")));
            return true;
        } catch (Throwable t) { log.log(Level.FINE, "hop", t); return false; }
        finally { synchronized (COLLISION_LOCK) { pendingVelocity.remove(m); } }
    }

    private static Rectangle hitbox(Mascot m) {
        Rectangle b = m.getBounds();
        return new Rectangle(b.x + (int) (b.width * 0.30), b.y + (int) (b.height * 0.25),
            Math.max(1, (int) (b.width * 0.40)), Math.max(1, (int) (b.height * 0.70)));
    }

    private static String pairKey(Mascot a, Mascot b) {
        int x = System.identityHashCode(a), y = System.identityHashCode(b);
        return Math.min(x, y) + ":" + Math.max(x, y);
    }

    /** Called every tick of a user-thrown (or knocked) Fall. Returns new velocity for the thrower after a hit, or null. */
    public static double[] onThrownTick(Mascot thrower, double vx, double vy, int gen) {
        if (!collisionCache || gen < 0 || gen >= MAX_GENERATION) return null;
        Manager mgr = thrower.getManager();
        if (mgr == null) return null;
        // Lock order: manager list (held by the tick thread) -> COLLISION_LOCK. Snapshot first.
        List<Mascot> others = snapshot(mgr);
        synchronized (COLLISION_LOCK) {
            return onThrownTickLocked(thrower, vx, vy, gen, others);
        }
    }

    private static double[] onThrownTickLocked(Mascot thrower, double vx, double vy, int gen, List<Mascot> others) {
        try {
            if (!collisionCache || gen < 0 || gen >= MAX_GENERATION) return null;
            if (thrower.isDragging()) return null;
            double speed = Math.hypot(vx, vy);
            if (speed < MIN_SPEED) return null;
            long now = System.currentTimeMillis();
            while (!recentKnocks.isEmpty() && now - recentKnocks.peekFirst() > 1000) recentKnocks.pollFirst();
            if (recentKnocks.size() >= MAX_KNOCKS_PER_SECOND) return null;
            if (pairCooldown.size() > 200) pairCooldown.clear();
            Rectangle hb = hitbox(thrower);
            for (Mascot other : others) {
                if (other == thrower || other.isDragging() || other.getManager() == null) continue;
                Long lk = lastKnocked.get(other);
                if (lk != null && now - lk < KNOCK_IMMUNITY_MS) continue;
                String key = pairKey(thrower, other);
                Long pc = pairCooldown.get(key);
                if (pc != null && now - pc < PAIR_COOLDOWN_MS) continue;
                if (!hb.intersects(hitbox(other))) continue;
                com.group_finity.mascot.config.Configuration conf = Main.getInstance().getConfiguration(other.getImageSet());
                if (conf == null) continue;
                double dir = vx != 0 ? Math.signum(vx) : Math.signum(other.getAnchor().x - thrower.getAnchor().x);
                if (dir == 0) dir = Math.random() < 0.5 ? -1 : 1;
                double kvx = Math.max(-45, Math.min(45, vx * 0.85 + dir * 4));
                double kvy = Math.max(-28, Math.min(-6, Math.min(vy, 0) * 0.5 - 6 - speed * 0.25));
                String before = String.valueOf(other.getBehavior());
                pendingVelocity.put(other, new double[]{kvx, kvy, now});
                throwGen.put(other, gen + 1);
                try {
                    other.setCursorPosition(null);
                    other.setBehavior(conf.buildBehavior(conf.getSchema().getString("Thrown")));
                } catch (Exception ex) {
                    pendingVelocity.remove(other);
                    throwGen.remove(other);
                    log.log(Level.WARNING, "Collision knock failed for " + other, ex);
                    continue;
                }
                pendingVelocity.remove(other);
                throwGen.remove(other);
                pairCooldown.put(key, now);
                lastKnocked.put(other, now);
                lastKnocked.put(thrower, now);
                recentKnocks.addLast(now);
                log.log(Level.INFO, "NeuroCollision: {0}[{1}] hit {2}[{3}] was {4} speed={5} knock=({6},{7}) gen={8}",
                    new Object[]{thrower, thrower.getImageSet(), other, other.getImageSet(), before,
                        String.format("%.1f", speed), String.format("%.1f", kvx), String.format("%.1f", kvy), gen + 1});
                return new double[]{-vx * 0.3, Math.min(vy * 0.5, 0) - 3};
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Collision check failed", e);
        }
        return null;
    }

    // ---------- Neuro Combined: forms, partners, menu feedback ----------
    /** Sets that are only reached by transformation: loaded but never spawned or listed. */
    public static final List<String> FORM_SETS = Arrays.asList("Weuron");
    private static final Set<String> BREED_BEHAVIORS = new HashSet<String>(Arrays.asList(
        "SplitIntoTwo", "Gymbag", "SacrificeForInvasion", "PullUpShimeji", "Potion"));     // NewClone and EvilRepeatedlyDiesALot are animations only
    private static final Map<Mascot, Long> busyUntil = new java.util.WeakHashMap<Mascot, Long>();
    private static final Map<Mascot, Object[]> formSince = new java.util.WeakHashMap<Mascot, Object[]>();

    public static boolean isFormSet(String set) { return set != null && FORM_SETS.contains(set); }

    public static boolean isUsableSet(String set) {
        if (set == null || set.trim().isEmpty()) return false;
        return new java.io.File("./img/" + set + "/conf/actions.xml").exists()
            && new java.io.File("./img/" + set + "/conf/behaviors.xml").exists();
    }

    public static void markBusy(Mascot m, long ms) {
        synchronized (busyUntil) { busyUntil.put(m, System.currentTimeMillis() + ms); if (ms == 0) restUntil.remove(m); }
    }

    private static final Map<Mascot, Long> restUntil = new java.util.WeakHashMap<Mascot, Long>();
    /** Nobody picks it for a hug or a throw for so long. */
    public static void markRest(Mascot m, long ms) { synchronized (busyUntil) { restUntil.put(m, System.currentTimeMillis() + ms); } }
    private static boolean rests(Mascot m) { synchronized (busyUntil) { Long t = restUntil.get(m); return t != null && t > System.currentTimeMillis(); } }

    public static boolean isBusy(Mascot m) {
        synchronized (busyUntil) {
            Long t = busyUntil.get(m);
            return t != null && t > System.currentTimeMillis();
        }
    }

    private static boolean onFloor(Mascot m) {
        try { return m.getEnvironment().getFloor().isOn(m.getAnchor()); } catch (Exception e) { return false; }
    }

    private static boolean hasAffordance(Mascot m, String a) {
        try { return new ArrayList<String>(m.getAffordances()).contains(a); } catch (Exception e) { return false; }
    }

    private static boolean transformOn() {
        return Boolean.parseBoolean(props().getProperty("Transformation", "true"));
    }

    /** spec: alternatives separated by '|'. "@Set" = a free mascot of that image set standing on the same floor; otherwise an affordance name. */
    public static Mascot findTarget(Mascot self, String spec) {
        if (self == null || spec == null || spec.trim().isEmpty() || self.getManager() == null) return null;
        List<Mascot> all = snapshot(self.getManager());
        for (String alt : spec.split("\\|")) {
            alt = alt.trim();
            if (alt.isEmpty()) continue;
            boolean bySet = alt.startsWith("@");
            String key = bySet ? alt.substring(1) : alt;
            Mascot best = null;
            int bestD = Integer.MAX_VALUE;
            for (Mascot m : all) {
                try {
                    if (m == self || m.getManager() == null || m.isDragging() || isBusy(m) || rests(m) || com.group_finity.mascot.neuro.Roles.of(m) != null || com.group_finity.mascot.neuro.Cookie.dines(m) || com.group_finity.mascot.neuro.Props.busy(m)) continue;      // (nobody hugs somebody away out of a dance or a game)
                    int dy = Math.abs(m.getAnchor().y - self.getAnchor().y);
                    if (bySet) {
                        if (!key.equals(m.getImageSet()) || !onFloor(m) || dy > 4) continue;
                    } else {
                        if (!hasAffordance(m, key)) continue;
                        if (onFloor(m) && dy > 4) continue;
                    }
                    int d = Math.abs(m.getAnchor().x - self.getAnchor().x);
                    if (d < bestD) { best = m; bestD = d; }
                } catch (Exception e) { }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** Whether an already chosen target still matches the spec. */
    public static boolean stillValid(Mascot self, Mascot t, String spec) {
        if (t == null || spec == null) return false;
        for (String alt : spec.split("\\|")) {
            alt = alt.trim();
            if (alt.isEmpty()) continue;
            if (alt.startsWith("@")) {
                if (alt.substring(1).equals(t.getImageSet()) && onFloor(t)
                    && Math.abs(t.getAnchor().y - self.getAnchor().y) <= 4) return true;
            } else if (hasAffordance(t, alt)) {
                return true;
            }
        }
        return false;
    }

    private static boolean setPresent(Mascot self, String set) {
        if (self == null || self.getManager() == null) return false;
        for (Mascot m : snapshot(self.getManager())) {
            if (m != self && set.equals(m.getImageSet()) && m.getManager() != null) return true;
        }
        return false;
    }

    private static long formAge(Mascot m) {
        synchronized (formSince) {
            Object[] e = formSince.get(m);
            long now = System.currentTimeMillis();
            if (e == null || !String.valueOf(e[0]).equals(m.getImageSet())) {
                formSince.put(m, new Object[]{m.getImageSet(), now});
                return 0;
            }
            return now - (Long) e[1];
        }
    }

    private static Double partnerWeight(String name, Mascot m) {
        String l = levelCache;
        int li = l.equals("calm") ? 0 : (l.equals("active") ? 2 : 1);
        if (name.equals("HugEvil") || name.equals("HugNeuro") || name.equals("HurlEvil")) {
            boolean hurl = name.equals("HurlEvil");
            String aff = name.equals("HugNeuro") ? "CuddleNeuro" : "CuddleEvil";
            String set = name.equals("HugNeuro") ? "Neuron" : "Eviling";
            if (findTarget(m, aff) != null) return hurl ? 600.0 : 2500.0;
            if (findTarget(m, "@" + set) != null) return hurl ? new double[]{10, 25, 40}[li] : new double[]{30, 60, 100}[li];
            return 0.0;
        }
        if (name.equals("AskForHugs")) {
            String other = "Eviling".equals(m.getImageSet()) ? "Neuron" : "Eviling";
            return setPresent(m, other) ? new double[]{40, 70, 110}[li] : 0.0;
        }
        if (name.equals("NoticeFallingTutel")) {
            return findTarget(m, "SayItBack") != null ? new double[]{150, 250, 400}[li] : 0.0;
        }
        if (name.equals("ThrowTutel")) {
            if (findTarget(m, "SayItBack") != null) return 400.0;
            return findTarget(m, "@Tuteling") != null ? new double[]{15, 30, 50}[li] : 0.0;
        }
        if (name.equals("AskToBeThrown")) {
            return (setPresent(m, "Neuron") || setPresent(m, "Eviling") || setPresent(m, "Weuron")) ? new double[]{20, 40, 60}[li] : 0.0;
        }
        if (name.equals("TransformIntoWeuron")) {
            return transformOn() && Main.getInstance().getConfiguration("Weuron") != null ? new double[]{8, 15, 25}[li] : 0.0;
        }
        if (name.equals("TransformIntoNeuro")) {
            if (!transformOn()) return 0.0;
            return formAge(m) < 45000 ? 0.0 : new double[]{40, 70, 100}[li];
        }
        return null;
    }

    /** Behavior weight with partner awareness. */
    public static double weight(String name, int frequency, String previousName, Mascot m) {
        double w = weight(name, frequency, previousName);
        if (w <= 0 || m == null || name == null) return w;
        if (BREED_BEHAVIORS.contains(name) && com.group_finity.mascot.neuro.Clones.pointless(m)) return 0;
        w *= com.group_finity.mascot.neuro.Brain.weightFactor(name, m);
        try {
            if ("Weuron".equals(m.getImageSet())) formAge(m);
            Double p = partnerWeight(name, m);
            if (p != null) return p * com.group_finity.mascot.neuro.Brain.weightFactor(name, m);
        } catch (Exception e) {
            log.log(Level.FINE, "partner weight failed", e);
        }
        return w;
    }

    private static String conditionReason(String name, String c) {
        if (name.contains("ThrowIE")) return "要有一個開著的視窗在角色上方的" + (name.endsWith("Left") ? "右側" : "左側");
        if (name.equals("JumpFromBottomOfIE")) return "要站在螢幕底部、某個視窗的正下方";
        if (c.contains("totalCount")) return "角色已經有 50 隻，不能再增加";
        if (c.contains("floor.isOn")) return "要先站在地面或視窗上";
        if (c.contains("bottomBorder")) return "要站在螢幕最底部";
        if (c.contains("rightBorder") || c.contains("leftBorder") || c.contains("wall")) return "要先爬到螢幕邊的牆上";
        if (c.contains("topBorder") || c.contains("ceiling")) return "要先爬到天花板上";
        if (c.contains("activeIE")) return "需要位置剛好的視窗";
        return "目前的位置不符合條件";
    }

    /** Reason a menu entry cannot work right now, or null. Fails open (null) on any error. */
    public static String menuBlockReason(Mascot m, com.group_finity.mascot.config.Configuration conf, String name) {
        try {
            String fc = conf.failedCondition(name, m);
            if (fc != null) return conditionReason(name, fc);
            if (name.equals("HugEvil") || name.equals("HurlEvil")) {
                return findTarget(m, "CuddleEvil|@Eviling") != null ? null : "需要 Evil 站在同一層地面上（沒被拖著、沒在互動）";
            }
            if (name.equals("HugNeuro")) {
                return findTarget(m, "CuddleNeuro|@Neuron") != null ? null : "需要 Neuro 站在同一層地面上（沒被拖著、沒在互動）";
            }
            if (name.equals("AskForHugs")) {
                boolean evil = "Eviling".equals(m.getImageSet());
                return setPresent(m, evil ? "Neuron" : "Eviling") ? null : ("畫面上要有 " + (evil ? "Neuro" : "Evil"));
            }
            if (name.equals("ThrowTutel")) {
                return findTarget(m, "SayItBack|@Tuteling") != null ? null : "需要 Tuteling 站在同一層地面上";
            }
            if (name.equals("AskToBeThrown")) {
                return (setPresent(m, "Neuron") || setPresent(m, "Eviling")) ? null : "畫面上要有 Neuro 或 Evil";
            }
            if (name.equals("TransformIntoWeuron") || name.equals("TransformIntoNeuro")) {
                if (!transformOn()) return "設定裡的「變身」已關閉";
                if (name.equals("TransformIntoWeuron") && Main.getInstance().getConfiguration("Weuron") == null) return "找不到魔女形態（img\\Weuron）";
                return null;
            }
            if (BREED_BEHAVIORS.contains(name)) {
                String why = com.group_finity.mascot.neuro.Clones.blockReason(m);
                if (why != null) return why;
            }
            if (name.contains("ThrowIE") && !Boolean.parseBoolean(props().getProperty("Throwing", "true"))) {
                return "設定裡的「丟擲視窗」已關閉";
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }

    private static boolean toldLost;
    /**
     * A character that does not load because pictures of our own are not there: somebody has put the small update over a version that was too old for it, or not unzipped everything.
     * What to tell the user; "" when that has been told already; null when it is something else.
     */
    public static synchronized String filesLost(String set) {
        java.util.regex.Pattern pic = java.util.regex.Pattern.compile("Image(?:Right|Left)?=\"/?([^\"]+\\.png)\"");
        int lost = 0;
        try {
            java.io.File dir = new java.io.File("img", set), x = new java.io.File(dir, "conf/actions.xml");
            if (!java.util.Arrays.asList("Neuron", "Eviling", "Tuteling", "Weuron").contains(set) || !x.isFile()) return null;
            java.util.regex.Matcher m = pic.matcher(new String(java.nio.file.Files.readAllBytes(x.toPath()), java.nio.charset.StandardCharsets.UTF_8));
            java.util.Set<String> all = new java.util.HashSet<String>(), here = new java.util.HashSet<String>();
            String[] l = dir.list(); if (l != null) for (String f : l) here.add(f.toLowerCase(java.util.Locale.ROOT));
            while (m.find()) if (all.add(m.group(1).toLowerCase(java.util.Locale.ROOT)) && !here.contains(m.group(1).toLowerCase(java.util.Locale.ROOT)) && !new java.io.File("img", m.group(1)).isFile()) lost++;
        } catch (Exception e) { return null; }
        if (lost == 0) return null;
        if (toldLost) return "";
        toldLost = true;
        return com.group_finity.mascot.neuro.NeuroUi.filesLost(lost);
    }
}
