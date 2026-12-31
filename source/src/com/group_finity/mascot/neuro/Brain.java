package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Manager;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.config.Configuration;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Mood / boredom / affinity, speech scheduling, squabbles, quiet mode and "shut up".
 * Runs on one daemon thread once per second; LLM / NeoTTS work runs on one worker thread.
 * Every entry point catches Throwable: a feature error must never take the mascots down.
 */
public final class Brain {
    private static final Logger log = Logger.getLogger(Brain.class.getName());
    static final Random rnd = new Random();

    public static final class Life {
        public double mood = 60, boredom = 0, affinity = 50;
        public long sulkUntil = 0, cooldownUntil = 0, nextChat = 0, bubbleUntil = 0, lastTouch = System.currentTimeMillis();
        final Deque<Long> throwsAt = new ArrayDeque<Long>();
        String lastBehavior = "";
        Bubble bubble;
        volatile int gen = 0;
        /** Counts what the user asked it to do: only the last wish is still followed up. */
        volatile int order = 0;
        /** While a reaction to a poke or a pat is on screen, another click is another poke, not "be quiet". */
        volatile long pokeUntil = 0;
        volatile long lastPat = 0;
        /** Until when it is (about) talking. */
        volatile long talkUntil = 0;
        long dragSince = 0;
        boolean dragSpoke = false;
        /** What it sits on inside a full-screen window, and when it goes there again. */
        Ledges.Ledge sat = null;
        long nextVisit = 0, fell = 0;
        int falls = 0;
        public volatile String lastText = null;
        public boolean sulking() { return System.currentTimeMillis() < sulkUntil; }
    }

    private static final Map<Mascot, Life> lives = new WeakHashMap<Mascot, Life>();
    private static volatile boolean started = false;
    private static volatile long quietUntil = 0;
    private static volatile long squabbleBusyUntil = 0;
    private static ExecutorService worker;
    private static long tickNo = 0;
    /** Test hook: set to true to log every line spoken. */
    public static volatile java.util.function.BiConsumer<Mascot, String> spoken = null;

    private Brain() {}

    // ------------------------------------------------------------ lifecycle

    public static synchronized void start() {
        if (started) return;
        started = true;
        try {
            NeuroCfg.ensureDefaults();
            try { MenuAim.install(); } catch (Throwable t) { log.log(Level.WARNING, "menu aim", t); }
            LineLibrary.load();
            Lang.load();
            VoiceClips.load();
            Reminders.load();
            Memory.load();
            worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NeuroTalk"); t.setDaemon(true); return t; });
            Thread t = new Thread(() -> {
                while (true) {
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                    try { tick(); } catch (Throwable e) { log.log(Level.FINE, "brain tick", e); }
                }
            }, "NeuroBrain");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
            Ledges.start();
            Ours.settle();
            Updater.start();
            Music.start();
            Ear.changed();
            Ollama.renew();                                                                           // the small model that came with the pet
            later(3000, () -> { if (llmAllowed()) LiveVoice.warmUp(); });                      // it takes a while, and the first question often comes right after the start
            later(2500, NeuroSettings::first);                                                        // the very first time: which language?
            log.info("Neuro brain started: " + LineLibrary.size() + " lines, " + VoiceClips.count() + " voice clips, " + Lang.text() + " / voice " + Lang.voice() + (Lang.small() == null ? "" : " / small " + Lang.small()));
        } catch (Throwable e) {
            log.log(Level.WARNING, "brain start failed", e);
        }
    }

    public static void shutdown() {
        try { AudioOut.stopAll(); } catch (Throwable t) { }
        try { NeoTts.stop(); } catch (Throwable t) { }
        try { LiveVoice.stop(); } catch (Throwable t) { }
        try { Ollama.stopOwn(); } catch (Throwable t) { }
        try { Ear.end(); } catch (Throwable t) { }
    }

    /** Those who have left the screen. A line that was still being thought up, or whose voice was still being made, must not bring them back: its words stayed in the air for good. */
    private static final java.util.Set<Mascot> left = java.util.Collections.newSetFromMap(new WeakHashMap<Mascot, Boolean>());      // lock: lives
    public static boolean left(Mascot m) { synchronized (lives) { return left.contains(m); } }

    public static Life life(Mascot m) {
        synchronized (lives) {
            if (left.contains(m)) return new Life();                            // nothing of it is kept
            Life l = lives.get(m);
            if (l == null) {
                l = new Life();
                l.affinity = savedAffinity(m.getImageSet());
                l.nextChat = System.currentTimeMillis() + 15000 + rnd.nextInt(45000);
                lives.put(m, l);
            }
            return l;
        }
    }

    static double savedAffinity(String set) {
        try { return Math.max(0, Math.min(100, Double.parseDouble(NeuroCfg.get("Affinity." + base(set))))); } catch (Exception e) { return 50; }
    }

    static String base(String set) { return "Weuron".equals(set) ? "Neuron" : set; }

    // ------------------------------------------------------------ mascots

    private static Method getManager;
    private static Field mascotsField;

    @SuppressWarnings("unchecked")
    public static List<Mascot> mascots() {
        try {
            if (getManager == null) { getManager = Main.class.getDeclaredMethod("getManager"); getManager.setAccessible(true); }
            List<Mascot> l = (List<Mascot>) engineList((Manager) getManager.invoke(Main.getInstance()));
            return copy(l);
        } catch (Throwable t) { return new ArrayList<Mascot>(); }
    }
    /**
     * The list as it is now, WITHOUT waiting for the engine. The engine holds its list while it moves everybody, and they ask for things of ours meanwhile (cookies, whose turn it is);
     * whoever holds one of those and waited here for the list stopped everything for good (27 December: the cookies). Two looks that agree: not in the middle of a change.
     */
    @SuppressWarnings("unchecked")
    public static List<Mascot> copy(List<Mascot> l) {
        Object[] a = l.toArray();
        for (int i = 0; i < 1000; i++) {
            Object[] b = l.toArray();
            boolean same = Arrays.equals(a, b);
            for (int k = 0; same && k < b.length; k++) same = b[k] != null;
            if (same) break;
            a = b;
            if (i > 20) Thread.yield();
        }
        List<Mascot> r = new ArrayList<Mascot>(a.length);
        for (Object o : a) if (o != null && !r.contains(o)) r.add((Mascot) o);
        return r;
    }
    /** For the tests: called whenever somebody is about to take the lock of the engine. */
    public static volatile Runnable locking = null;

    /** The list the engine holds while it moves everybody (see Mascot.engineLock). */
    public static Object engineList(Manager mgr) {
        if (mgr == null) return null;
        try {
            if (mascotsField == null) { Field f = Manager.class.getDeclaredField("mascots"); f.setAccessible(true); mascotsField = f; }
            return mascotsField.get(mgr);
        } catch (Throwable t) { return null; }
    }

    /**
     * How many there are (of this character, or all when null), without waiting for the engine: the conditions in the behaviour files ask for it,
     * also on the event thread and while holding locks of their own.
     */
    @SuppressWarnings("unchecked")
    public static int engineCount(Manager mgr, String set) {
        List<Mascot> l = (List<Mascot>) engineList(mgr);
        if (l == null) return 0;
        if (set == null) return l.size();
        int n = 0;
        for (Object o : l.toArray()) if (o != null && set.equals(((Mascot) o).getImageSet())) n++;
        return n;
    }

    static Mascot first(String set) {
        for (Mascot m : mascots()) if (set.equals(base(m.getImageSet()))) return m;
        return null;
    }

    /** What she is really doing just now, for 「你在幹嘛？」. */
    static String state(Mascot m) {
        try {
            String b = behaviorName(m);
            if (m.isDragging() || b.equals("Dragged")) return Petting.isOn(m) ? "petted" : "dragged";
            if (Focus.on()) return "focus";
            if (Petting.isOn(m) || b.endsWith("Blush")) return "petted";
            if (b.equals("AskForHugs")) return "askhug";
            if (b.contains("Hug") || b.equals("IHugYou")) return "hug";
            if (b.contains("ThrowIE")) return "carry";
            if (b.equals("ThrowTutel") || b.equals("IThrowYou")) return "tutel";
            if (b.equals("ChaseMouse")) return "mouse";
            if (b.equals("Dance")) return "dance";
            if (b.equals("Sing") || b.equals("Ride") && Songs.on()) return "sing";
            if (b.equals("Ride") || b.equals("Carry") || b.equals("Want") || b.equals("Rps") || b.equals("Lonely") || b.equals("Photo") || b.equals("Eve") || b.equals("Drunk") || b.equals("Hide")) return "stand";
            if (b.equals("Listen")) return "sit";
            if (b.equals("Snack") || b.equals("Ram") || b.equals("Rum")) return "cookie";
            Point p = m.getAnchor();
            boolean floor = onFloor(m);
            if (!floor && m.getEnvironment().getCeiling().isOn(p)) return "ceiling";
            if (!floor && m.getEnvironment().getWall().isOn(p)) return "wall";
            if (!floor || b.equals("Thrown") || b.startsWith("Fall")) return "falling";
            if (Ledges.under(m) != null) return "perch";
            if (!m.getEnvironment().getWorkArea().getBottomBorder().isOn(p)) return "window";
            if (b.startsWith("Sit") || b.endsWith("AndSit")) return "sit";
            if (b.equals("LieDown") || b.equals("Doze") || b.contains("Sprawl")) return "lie";
            if (b.startsWith("Walk") || b.startsWith("Run") || b.startsWith("Crawl")) return "walk";
        } catch (Throwable t) { log.log(Level.FINE, "state", t); }
        return "stand";
    }

    static boolean onFloor(Mascot m) {
        try { return m.getEnvironment().getFloor().isOn(m.getAnchor()); } catch (Throwable t) { return false; }
    }

    static String behaviorName(Mascot m) {
        try { String s = m.getBehavior().toString(); return s.startsWith("Behavior(") ? s.substring(9, s.length() - 1) : s; } catch (Throwable t) { return ""; }
    }

    /**
     * Behaviours the brain must never cut short: being dragged / thrown / falling, every hug, hurl and
     * Tutel-throw (both sides of the interaction), transformations and the other one-shot animations.
     */
    static boolean protectedBehavior(String b) {
        if (b == null || b.isEmpty()) return false;
        if (b.equals("Dragged") || b.equals("Thrown") || b.startsWith("PullUp") || b.equals("Divided")) return true;
        if (b.startsWith("ThrowIE") || b.startsWith("RunAndThrowIE")) return true;
        if (b.startsWith("Fall") || b.startsWith("Hug") || b.startsWith("Hurl") || b.startsWith("Transform")) return true;
        if (b.equals("IHugYou") || b.equals("IAmHugged") || b.equals("IAmHurled") || b.equals("IHurlYou") || b.equals("IThrowYou")) return true;
        if (b.equals("TutelBeingThrown") || b.equals("AskToBeThrown") || b.equals("ThrowTutel") || b.equals("AskForHugs")) return true;
        if (b.equals("NoticeFallingTutel") || b.equals("SplitIntoTwo") || b.equals("Potion") || b.equals("NewClone")) return true;
        if (b.equals("Jumpscare") || b.equals("FrickOffAndDisappear") || b.equals("SacrificeForInvasion") || b.equals("EvilRepeatedlyDiesALot")) return true;
        return false;
    }

    /** True when the brain may replace the mascot's current behaviour. */
    public static boolean interruptible(Mascot m) {
        try {
            if (m == null || m.isDragging() || NeuroExtras.isBusy(m) || Petting.isOn(m) || Songs.sings(m) || Ledges.travels(m) || Errand.pending(m) || Errand.awaited(m)) return false;
            String b = behaviorName(m);
            return !protectedBehavior(b) && !b.equals("ChaseMouse") && !b.equals("Dance") && !b.equals("ShellSlide") && !b.equals("Snack") && !b.equals("Sing") && !b.equals("Ride") && !b.equals("Carry") && !b.equals("Want") && !b.equals("Rps") && !b.equals("Lonely") && !b.equals("Photo") && !b.equals("Eve") && !b.equals("Rum") && !b.equals("Ram") && !b.equals("Hide") && !b.equals("Listen") && !b.equals("Doze") && !b.equals("Yawn");           // on its way to the mouse, dancing or singing: no other idea of its own in between
        } catch (Throwable t) { return false; }
    }

    /** In contact with another mascot, carrying a window or changing shape: this must never be cut short. */
    static boolean contact(String b) {
        return b.equals("IHugYou") || b.equals("IAmHugged") || b.equals("IHurlYou") || b.equals("IAmHurled") || b.equals("IThrowYou") || b.equals("TutelBeingThrown")
            || b.startsWith("Transform") || b.contains("ThrowIE");
    }

    /**
     * For what the user asks for (clicks, talk box): only real contact, being held or flying can stop it.
     * act() below is for the brain's own ideas and also leaves alone asking for a hug or running to somebody, which they do much of the time.
     */
    static boolean actNow(Mascot m, String name) {
        try {
            if (m == null || NeuroExtras.isBusy(m) || Petting.isDown(m)) return false;
            String b = behaviorName(m);
            if (b.equals("Dragged") || contact(b) || (b.equals("Thrown") || b.startsWith("Fall")) && !onFloor(m)) return false;
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            if (c == null || !c.getBehaviorNames().contains(name) || NeuroExtras.menuBlockReason(m, c, name) != null) return false;
            m.setBehavior(c.buildBehavior(name));
            return true;
        } catch (Throwable t) {
            log.log(Level.FINE, "actNow " + name, t);
            return false;
        }
    }

    /** Something the user asked for: at once if possible, otherwise as soon as it is free. Comes down from a wall when it has to. False when it cannot do that at all. */
    static boolean go(Mascot m, String... names) {
        Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
        boolean knows = false;
        if (c != null) for (String n : names) knows |= c.getBehaviorNames().contains(n);
        if (!knows) return false;
        goSoon(m, ++life(m).order, 60, names);
        return true;
    }

    private static void goSoon(final Mascot m, final int order, final int tries, final String... names) {
        if (life(m).order != order) return;
        for (String n : names) if (actNow(m, n)) return;
        letGo(m);
        if (tries > 1) later(300, () -> goSoon(m, order, tries - 1, names));
    }

    /** Starts a behavior if the character has it and nothing blocks it (never cuts a hug / throw / fall short). */
    public static boolean act(Mascot m, String name) {
        try {
            if (m == null || m.isDragging()) return false;
            if (!interruptible(m)) return false;
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            if (c == null || !c.getBehaviorNames().contains(name)) return false;
            if (NeuroExtras.menuBlockReason(m, c, name) != null) return false;
            m.setBehavior(c.buildBehavior(name));
            return true;
        } catch (Throwable t) {
            log.log(Level.FINE, "act " + name, t);
            return false;
        }
    }

    // ------------------------------------------------------------ state queries

    public static boolean gameMode() { return NeuroCfg.on("GameMode"); }
    /** 「效能模式」: everything that costs much is off, whatever its own switch says. They go on playing, singing and talking with what is recorded. */
    public static boolean eco() { return NeuroCfg.on("PerfMode"); }
    static boolean spare() { return gameMode() || eco(); }
    public static boolean busy() { return spare() || Perf.isBusy(); }
    public static boolean quiet() { return System.currentTimeMillis() < quietUntil || Focus.on(); }
    public static long quietUntil() { return quietUntil; }
    public static void setQuiet(int minutes) { quietUntil = minutes <= 0 ? 0 : System.currentTimeMillis() + minutes * 60000L; }
    static boolean llmAllowed() { return NeuroCfg.on("Llm") && (Online.on() ? !gameMode() : !busy()); }
    /** For what they say by themselves. */
    static boolean llmSelf() { return llmAllowed() && Online.self(); }

    // ------------------------------------------------------------ the tick

    static void tick() {
        tickNo++;
        long now = System.currentTimeMillis();
        if (tickNo % 3 == 1) { try { Perf.sample(); } catch (Throwable t) { } }
        try { Desktop.noteForeground(); } catch (Throwable t) { }
        try { NeoTts.idleCheck(busy()); } catch (Throwable t) { }
        try { LiveVoice.check(busy()); } catch (Throwable t) { }
        if (Hush.look()) return;                                                   // the screen is locked: they rest
        boolean lifeOn = NeuroCfg.on("Life");
        double boredomPerSec = 100.0 / Math.max(1, NeuroCfg.d("LonelyMinutes") * 60);
        Point cursor = null;
        try { PointerInfo pi = MouseInfo.getPointerInfo(); if (pi != null) cursor = pi.getLocation(); } catch (Throwable t) { }
        try { Bubble.sweep(); } catch (Throwable t) { }
        List<Mascot> all = mascots();
        for (Mascot m : all) {
            try {
                Life l = life(m);
                // bubbles: expire when time is up and audio finished
                if (l.bubble != null && l.bubble.isShowing() && now > l.bubbleUntil && !AudioOut.isPlaying(m)) l.bubble.hide();
                String b = behaviorName(m);
                if (!b.equals(l.lastBehavior)) {
                    if (b.equals("IAmHugged") || b.equals("IHugYou")) l.mood = Math.min(100, l.mood + 4);
                    l.lastBehavior = b;
                }
                if (b.endsWith("Blush") || Petting.isDown(m)) onPetted(m);       // still being rubbed (each press already counted as a pat)
                if (m.isDragging()) {
                    touch(l);
                    if (l.dragSince == 0) l.dragSince = now;
                    else if (!l.dragSpoke && now - l.dragSince >= 1000) {
                        l.dragSpoke = true;
                        if (NeuroCfg.on("PokeReact") && !quiet() && rnd.nextDouble() < 0.7) aside(m, "dragged");
                    }
                } else { l.dragSince = 0; l.dragSpoke = false; }
                if (!lifeOn) continue;
                l.boredom = Math.min(100, l.boredom + boredomPerSec);
                double target = 55 + (l.affinity - 50) * 0.3;
                l.mood += (target - l.mood) * 0.004;
                if (l.sulking() && cursor != null) avoidCursor(m, cursor);
                if (Focus.on()) l.boredom = Math.min(l.boredom, 30);
                if (l.boredom >= 100 && !l.sulking() && !m.isDragging() && !NeuroExtras.isBusy(m) && takeFloor(m)) lonely(m, l, all);
                if (now >= l.nextChat) {
                    if (floorTaken() || NewYear.busy()) l.nextChat = now + 1500 + rnd.nextInt(3000);         // somebody is talking: wait for its turn
                    else {
                        l.nextChat = now + (long) (NeuroCfg.d("ChatIntervalSeconds") * 1000 * (0.6 + rnd.nextDouble() * 0.8));
                        spontaneous(m, l);
                    }
                }
            } catch (Throwable t) { log.log(Level.FINE, "life", t); }
        }
        if (lifeOn && now > squabbleBusyUntil && !NewYear.close() && rnd.nextDouble() < NeuroCfg.d("SquabblePerHour") / 3600.0) {
            try { squabble(false); } catch (Throwable t) { }
        }
        if (tickNo % 60 == 0) saveAffinity(all);
        try { noticeWindow(now, all); } catch (Throwable t) { log.log(Level.FINE, "notice window", t); }
        try { presence(now, mockCursor != null ? mockCursor : cursor, all); } catch (Throwable t) { log.log(Level.FINE, "presence", t); }
        try { perch(now, all); } catch (Throwable t) { log.log(Level.FINE, "perch", t); }
        try { Reminders.tick(now); } catch (Throwable t) { log.log(Level.FINE, "reminders", t); }
        try { HeadSeat.tick(now); } catch (Throwable t) { log.log(Level.FINE, "head", t); }
        try { Rps.tick(now); } catch (Throwable t) { log.log(Level.FINE, "rps", t); }
        try { Lonely.tick(now); } catch (Throwable t) { log.log(Level.FINE, "lonely", t); }
        try { Weather.tick(now); } catch (Throwable t) { log.log(Level.FINE, "weather", t); }
        try { Hide.tick(); } catch (Throwable t) { log.log(Level.FINE, "hide", t); }
        try { Whim.tick(now); } catch (Throwable t) { log.log(Level.FINE, "whim", t); }
        try { NewYear.tick(now); } catch (Throwable t) { log.log(Level.FINE, "new year", t); }
        try { Bank.tick(now); } catch (Throwable t) { log.log(Level.FINE, "bank", t); }
        try { Bed.tick(now); } catch (Throwable t) { log.log(Level.FINE, "bed", t); }
        try { Diary.tick(now); } catch (Throwable t) { log.log(Level.FINE, "diary", t); }
        try { Wear.tick(); } catch (Throwable t) { log.log(Level.FINE, "wear", t); }
        try { Focus.tick(now); } catch (Throwable t) { log.log(Level.FINE, "focus", t); }
        try { Clones.tick(now); } catch (Throwable t) { log.log(Level.FINE, "clones", t); }
        try { llmNotice(now); } catch (Throwable t) { log.log(Level.FINE, "llm notice", t); }
    }

    // ------------------------------------------------------------ inside a window that fills the screen

    private static final Map<String, Long> perchTold = new java.util.HashMap<String, Long>();

    /** A web page or a game fills the screen: now and then they go and sit on something in it (see Ledges), and say so. */
    private static void perch(long now, List<Mascot> all) {
        boolean any = Ledges.any();
        int n = 0;
        for (Mascot m : all) {
            Life l = life(m);
            Long d = Ledges.dropped.remove(m);
            if (d != null && now - d < 4000) {
                l.falls = now - l.fell > 180000 ? 1 : l.falls + 1;                  // a film, or somebody who scrolls all the time: it takes longer and longer until they try again
                l.fell = now; l.sat = null;
                l.nextVisit = now + (6000 + rnd.nextInt(9000)) * (1L << Math.min(5, l.falls - 1));
                perchSay(m, "perch.gone", now, 60000, 0.7);
            }
            d = Ledges.gaveWay.remove(m);
            if (d != null && now - d < 4000) { l.nextVisit = now + 20000 + rnd.nextInt(20000); perchSay(m, "perch.way", now, 90000, 0.6); }
            if (!any) { l.sat = null; if (l.falls == 0 || now - l.fell > 180000) l.nextVisit = 0; continue; }
            Ledges.Ledge on = Ledges.under(m);
            if (on == null) l.sat = null; else if (l.sat != on) { l.sat = on; perchSay(m, "perch." + Ledges.kind(), now, 180000, 0.8); }
            if (l.nextVisit == 0) { l.nextVisit = now + 800 + 4500L * n++ + rnd.nextInt(3500); continue; }
            if (now < l.nextVisit || l.sulking()) continue;
            if (on != null) { l.nextVisit = now + 25000 + rnd.nextInt(35000); if (rnd.nextDouble() < 0.35) Ledges.visit(m); }
            else l.nextVisit = now + (Ledges.visit(m) ? 25000 + rnd.nextInt(25000) : 2000 + rnd.nextInt(3000));
        }
    }

    private static void perchSay(Mascot m, String cat, long now, long pause, double chance) {
        String set = base(m.getImageSet());
        Long told = perchTold.get(set + cat);
        if (told != null && now - told < pause || !NeuroCfg.on("Speech") || quiet() || rnd.nextDouble() >= chance || !LineLibrary.hasFresh(set, cat) || !takeFloor(m)) return;
        if (sayCategory(m, cat, false)) perchTold.put(set + cat, now);
    }

    // ------------------------------------------------------------ "small model paused / back" notice

    private static Boolean llmShown = null;
    private static long llmPendingSince = 0;
    private static boolean llmOffManual = false;

    /** Shows a corner notice when the small model gets switched off or comes back (busy changes must hold for 6 s). */
    static void llmNotice(long now) {
        boolean on = NeuroCfg.on("Llm") && !busy();
        if (llmShown == null) { llmShown = on; return; }          // no notice at start-up
        if (on == llmShown) { llmPendingSince = 0; return; }
        // a switch the user flipped shows at once; a change caused by load must hold for 6 s (no flicker on short spikes)
        boolean manual = on ? llmOffManual : (!NeuroCfg.on("Llm") || spare());
        if (llmPendingSince == 0) llmPendingSince = now;
        if (!manual && now - llmPendingSince < 6000) return;
        llmShown = on;
        llmOffManual = !on && manual;
        llmPendingSince = 0;
        if (!NeuroCfg.on("LlmNotice") || eco() || !Ollama.available()) return;
        if (on) Toast.show("avatar_neuro_chick", "小模型回來了", "電腦不忙了，牠們又會自己想新台詞。", NeuroSettings.ACCENT);
        else Toast.show("avatar_evil_pout", "小模型先休息一下", llmOffReason() + "。牠們改講台詞庫，預錄語音照常播放。", new java.awt.Color(0xE0, 0x5A, 0x6A));
    }

    static String llmOffReason() {
        if (!NeuroCfg.on("Llm")) return "你在設定裡關掉了小模型";
        if (gameMode()) return "遊戲模式開著";
        if (eco()) return "效能模式開著";
        String r = Perf.reason();
        if (r == null || r.isEmpty()) return "電腦有點忙";
        if (r.startsWith("CPU")) return "CPU 使用率 " + r.substring(3).trim();
        if (r.startsWith("GPU")) return "顯示卡使用率 " + r.substring(3).trim();
        if (r.equals("全螢幕程式")) return "偵測到全螢幕程式";
        if (r.equals("ComfyUI")) return "ComfyUI 正在執行";
        if (r.startsWith("port ")) return "連接埠 " + r.substring(5) + " 有程式在用";
        String f = NeuroSettings.FRIENDLY.get(r.toLowerCase(java.util.Locale.ROOT));
        return "偵測到 " + (f != null ? f : r.replaceAll("(?i)\\.exe$", "")) + " 正在執行";
    }

    static void saveAffinity(List<Mascot> all) {
        boolean ch = false;
        for (Mascot m : all) {
            if (Clones.isClone(m)) continue;          // only the original's affinity is remembered
            Life l = life(m);
            String k = "Affinity." + base(m.getImageSet()), v = String.valueOf(Math.round(l.affinity));
            if (!v.equals(NeuroCfg.get(k))) { NeuroCfg.set(k, v); ch = true; }
        }
        if (ch) NeuroCfg.store();
    }

    static void touch(Life l) { l.boredom = 0; l.lastTouch = System.currentTimeMillis(); }

    private static final Map<Mascot, Long> lastAvoid = new WeakHashMap<Mascot, Long>();

    static void avoidCursor(Mascot m, Point c) {
        if (m.isDragging() || !onFloor(m) || !interruptible(m)) return;
        long now = System.currentTimeMillis();
        synchronized (lastAvoid) {
            Long t = lastAvoid.get(m);
            if (t != null && now - t < 4000) return;   // at most once every 4 s, so it never fights other animations
            lastAvoid.put(m, now);
        }
        int dx = c.x - m.getAnchor().x, dy = c.y - m.getAnchor().y;
        if (Math.abs(dx) > 180 || dy > 60 || dy < -260) return;
        String b = behaviorName(m);
        if (b.startsWith("WalkLeftAlongFloor") || b.startsWith("WalkRightAlongFloor")) return;
        act(m, dx > 0 ? "WalkLeftAlongFloorAndSit" : "WalkRightAlongFloorAndSit");
    }

    // ------------------------------------------------------------ events from the engine

    /**
     * Left button pressed on a mascot, called after the engine handled the press (so its behaviour already tells head from body).
     * Head = a pat. Clicked on the body while it is talking = "be quiet" (when the button is let go). Body otherwise = the start of a click or a drag.
     */
    public static void onMousePressed(Mascot m) {
        try {
            Life l = life(m);
            touch(l);
            long now = System.currentTimeMillis();
            boolean head = Petting.isDown(m) || behaviorName(m).endsWith("Blush"), hush = !head && now >= l.pokeUntil && speaking(m, l);      // only when it turns out to be a click: who is picked up goes on talking
            Point c = cursorNow();
            synchronized (presses) { presses.put(m, new long[]{now, c == null ? 0 : c.x, c == null ? 0 : c.y, hush ? 2 : head ? 1 : 0}); }
            if (head) onPetted(m);
        } catch (Throwable t) { }
    }

    private static final Map<Mascot, Object[]> beforePress = new WeakHashMap<Mascot, Object[]>();

    /** Before the engine picks the mascot up: remember where it was and what it was doing. */
    public static void beforeMousePressed(Mascot m) {
        try { synchronized (beforePress) { beforePress.put(m, new Object[]{new Point(m.getAnchor()), behaviorName(m)}); } } catch (Throwable t) { }
    }

    /**
     * After the engine let go of a mascot that was only clicked. The engine would drop it: fall, bounce and then stand dazed for 4-8 s,
     * with no chance to react. So put it back and let it carry on; real drags and throws still fall.
     */
    public static void afterClick(Mascot m) {
        try {
            Object[] b;
            synchronized (beforePress) { b = beforePress.remove(m); }
            Object drop = m.getBehavior();
            if (b == null || drop == null) return;
            synchronized (m.engineLock()) {                                                    // the engine moves it under this lock
                if (!behaviorName(m).equals("Thrown")) return;                                 // a pat: nothing was picked up
                String was = (String) b[1];
                Point dropped = m.getAnchor();
                m.setAnchor((Point) b[0]);
                boolean floor = onFloor(m), held = floor || m.getEnvironment().getWall().isOn(m.getAnchor()) || m.getEnvironment().getCeiling().isOn(m.getAnchor());
                if (floor && protectedBehavior(was) && !contact(was)) was = "StandUp";         // it had already landed, or was only asking for a hug or running to somebody
                Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
                if (held && c != null && !protectedBehavior(was) && c.getBehaviorNames().contains(was)) {
                    NeuroExtras.takeThrowGeneration(m);                                        // forget the "thrown by the user" mark as well
                    m.setBehavior(c.buildBehavior(was));
                } else m.setAnchor(dropped);                                                   // clicked in mid-air or during a hug: it falls as before
            }
        } catch (Throwable t) { log.log(Level.FINE, "after click", t); }
    }

    static boolean speaking(Mascot m, Life l) { return (l.bubble != null && l.bubble.isShowing()) || AudioOut.isPlaying(m); }

    // ------------------------------------------------------------ poke / double-click

    /** Clicks closer together than this belong together: two open the talk box, three or more are poking. */
    static final int CLICK_GAP_MS = 350;
    private static final class Clicks { int burst; java.util.TimerTask pending; }

    private static final Map<Mascot, long[]> presses = new WeakHashMap<Mascot, long[]>();
    private static final Map<Mascot, Long> clickedAt = new WeakHashMap<Mascot, Long>();
    private static final Map<Mascot, Clicks> clicks = new WeakHashMap<Mascot, Clicks>();
    private static final Map<Mascot, Deque<Long>> pokes = new WeakHashMap<Mascot, Deque<Long>>();
    /** Test hook: replaces the real pointer position. */
    public static volatile Point mockCursor = null;

    static Point cursorNow() {
        if (mockCursor != null) return mockCursor;
        try { PointerInfo pi = MouseInfo.getPointerInfo(); return pi == null ? null : pi.getLocation(); } catch (Throwable t) { return null; }
    }

    /** Left button released on a mascot (before the engine handles it). True for a click: a short press without moving. */
    public static boolean onMouseReleased(final Mascot m) {
        try {
            long[] p;
            synchronized (presses) { p = presses.remove(m); }
            if (p == null) return false;
            long now = System.currentTimeMillis();
            Point c = cursorNow();
            if (now - p[0] > 400 || c != null && Math.abs(c.x - p[1]) + Math.abs(c.y - p[2]) > 8) return false;   // held or dragged
            synchronized (clickedAt) { clickedAt.put(m, now); }        // the engine ends every press with a "throw"; onRelease() skips this one
            if (p[3] == 2) shutUp(m);
            if (!NeuroCfg.on("PokeReact")) return true;
            final boolean poke = p[3] == 0;                            // not a pat, and not the click that hushed it
            final boolean pat = Petting.isOn(m) || behaviorName(m).endsWith("Blush");
            int n = 0, burst;
            synchronized (clicks) {
                Clicks k = clicks.get(m);
                if (k == null) clicks.put(m, k = new Clicks());
                if (k.pending != null) k.pending.cancel(); else k.burst = 0;
                burst = ++k.burst;
                if (poke) n = countPokes(m, now, true);
                final Clicks fk = k;
                k.pending = new java.util.TimerTask() {
                    @Override public void run() {
                        int b;
                        synchronized (clicks) { if (fk.pending != this) return; fk.pending = null; b = fk.burst; }
                        try {
                            if (b == 1 && poke) onPoke(m);
                            else if (b == 1 && pat && rnd.nextDouble() < 0.4) actSoon(m, 3, "HeartHeartHeart");
                            else if (b == 2) {
                                synchronized (pokes) { pokes.remove(m); }
                                TalkBox.open(base(m.getImageSet()), m);
                                lookAtUser(m);
                            }
                        } catch (Throwable t) { log.log(Level.FINE, "click", t); }
                    }
                };
                timer.schedule(k.pending, CLICK_GAP_MS);
            }
            if (burst >= 3 && (n == 3 || n >= 5)) later(0, () -> onPoke(m));   // fast poking: react while it is still going on
            return true;
        } catch (Throwable t) { return false; }
    }

    /** Sits down and follows the pointer with its eyes (only where it can sit; Tutel has no such animation). */
    static void lookAtUser(Mascot m) { if (onFloor(m)) actSoon(m, 3, "SitAndFaceMouse"); }

    /** How often it was poked in the last 6 s (optionally counting one more). */
    private static int countPokes(Mascot m, long now, boolean add) {
        synchronized (pokes) {
            Deque<Long> d = pokes.get(m);
            if (d == null) pokes.put(m, d = new ArrayDeque<Long>());
            while (!d.isEmpty() && now - d.peekFirst() > 6000) d.pollFirst();
            if (add) d.addLast(now);
            return d.size();
        }
    }

    /** Test hook: last poke reaction level (1 = poke, 2 = annoyed, 3 = angry). */
    public static volatile int lastPokeLevel = 0;

    static void onPoke(final Mascot m) {
        final Life l = life(m);
        touch(l);
        final long now = System.currentTimeMillis();
        int n = countPokes(m, now, false);
        final int level = n >= 5 ? 3 : n >= 3 ? 2 : 1;
        final boolean grumpy = l.sulking();
        if (level == 3) {
            synchronized (pokes) { pokes.remove(m); }
            l.mood = Math.max(0, l.mood - 6);
            l.sulkUntil = Math.max(l.sulkUntil, now + 25000);
        } else if (level == 2) l.mood = Math.max(0, l.mood - 2);
        else if (!grumpy) { l.mood = Math.min(100, l.mood + 1.5); l.affinity = Math.min(100, l.affinity + 0.3); }
        if (!quiet()) sayCategory(m, level == 3 ? "poke.angry" : level == 2 ? "poke.annoyed" : grumpy ? "sulk" : "poke", true);   // asked to be quiet: react without words
        l.pokeUntil = Math.max(now + 6000, l.bubbleUntil);
        lastPokeLevel = level;
        if (level == 3) {
            Point c = cursorNow();
            String away = c != null && c.x > m.getAnchor().x ? "WalkLeftAlongFloorAndSit" : "WalkRightAlongFloorAndSit";
            if (!onFloor(m)) { }
            else if ("Eviling".equals(base(m.getImageSet())) && rnd.nextBoolean()) actSoon(m, 3, "FrickYou", away);
            else actSoon(m, 3, away);
        } else if (level == 1 && !grumpy && rnd.nextDouble() < 0.4 && onFloor(m)) actSoon(m, 3, "Wink", "SitAndFaceMouse");
        else if (!grumpy) lookAtUser(m);
        // someone else sometimes comments
        if (level >= 2 && !quiet() && rnd.nextDouble() < 0.5) {
            final Mascot o = other(m);
            if (o != null) afterSpeaking(m, 1500, () -> { if (level == 3) sayCategory(o, "poke.tease", false); else react(o, m, true); });
        }
    }

    static void later(long ms, final Runnable r) {
        timer.schedule(new java.util.TimerTask() { @Override public void run() { try { r.run(); } catch (Throwable t) { } } }, ms);
    }

    /** Starts the first animation that is possible; keeps trying (every 0.3 s) while the mascot is in the middle of something. */
    static void actSoon(final Mascot m, final int tries, final String... names) {
        if (Songs.sings(m)) return;                                    // she goes on singing
        for (String n : names) if (actNow(m, n)) return;
        if (tries > 1) later(300, () -> actSoon(m, tries - 1, names));
    }

    /** Runs r after the delay, once m's voice clip has ended; dropped when m was hushed or said something else meanwhile. */
    static void afterSpeaking(final Mascot m, long delay, final Runnable r) { afterSpeaking(m, delay, life(m).gen, 30, r); }

    private static void afterSpeaking(final Mascot m, long delay, final int gen, final int tries, final Runnable r) {
        later(delay, () -> {
            if (quiet() || life(m).gen != gen) return;
            if (tries > 0 && AudioOut.isPlaying(m)) afterSpeaking(m, 300, gen, tries - 1, r); else r.run();
        });
    }

    /** Another mascot to answer (Neuro <-> Evil preferred, Tutel sometimes). */
    static Mascot other(Mascot m) {
        String set = base(m.getImageSet());
        List<Mascot> pref = new ArrayList<Mascot>(), rest = new ArrayList<Mascot>();
        for (Mascot o : mascots()) {
            if (o == m || base(o.getImageSet()).equals(set) || o.isDragging()) continue;
            if ("Tuteling".equals(base(o.getImageSet()))) rest.add(o); else pref.add(o);
        }
        if (!pref.isEmpty() && (rest.isEmpty() || rnd.nextDouble() < 0.85)) return pref.get(rnd.nextInt(pref.size()));
        return rest.isEmpty() ? null : rest.get(rnd.nextInt(rest.size()));
    }

    // ------------------------------------------------------------ banter: another one answers a spontaneous line

    /** Test hook: the last banter reply (who + text). */
    public static volatile String lastBanter = null;

    /** {@code doing}: what the user is doing, when the line is about that; else null. */
    static void chatLine(final Mascot m, final String line, final boolean live, final String doing) {
        final long since = System.currentTimeMillis();
        inTurn(m, 30, () -> {
            if (askedAt > since) return;                               // the user has said something meanwhile
            int g = life(m).gen;
            say(m, line, live);
            if (life(m).gen != g) maybeBanter(m, line, doing, doing != null || Who.toUser(line));
        });
    }

    static void chatCategory(final Mascot m, final String cat) {
        final long since = System.currentTimeMillis();
        inTurn(m, 30, () -> { if (askedAt <= since && sayCategory(m, cat, false)) maybeBanter(m, life(m).lastText, null, !cat.matches("idle|happy|sad|when\\..*") || Who.toUser(life(m).lastText)); });
    }

    // ------------------------------------------------------------ taking turns

    private static final Object FLOOR = new Object();

    /** The user typed something: until it is answered (at most until answerBy) the others keep quiet. */
    private static volatile long askedAt = 0, answerBy = 0;
    static boolean answering() { return System.currentTimeMillis() < answerBy; }

    /** Somebody is talking right now, or about to answer the user. */
    static boolean floorTaken() { return Ear.busy() || answering() || talking(null) || talkers.length > 0 || Songs.sounding(); }         // nobody talks into a song, nor between two lines of a talk
    static boolean talking() { return talking(null); }

    /** Is anybody (except me) in the middle of a sentence? (A clip that hangs does not silence everybody for good.) */
    private static boolean talking(Mascot me) {
        long now = System.currentTimeMillis();
        for (Mascot o : mascots()) { long until = life(o).talkUntil; if (o != me && (now < until || now < until + 20000 && AudioOut.isPlaying(o))) return true; }
        return false;
    }

    /** Nobody is talking: m may, and the others wait. What it then says decides how long. */
    static boolean takeFloor(Mascot m) { return takeFloor(m, false); }

    /** cut: m may interrupt itself (only itself). */
    static boolean takeFloor(Mascot m, boolean cut) {
        synchronized (FLOOR) {
            Life l = life(m);
            long was = l.talkUntil;
            if (cut) l.talkUntil = 0;
            if (cut ? Ear.busy() || answering() || talking(null) || Songs.sounding() : floorTaken()) { l.talkUntil = was; return false; }
            l.talkUntil = System.currentTimeMillis() + 1000;
            return true;
        }
    }

    /** Runs r now, or when the others have finished. After tries x 0.5 s the moment has passed: better nothing than two voices at once. */
    static void inTurn(final Mascot m, final int tries, final Runnable r) {
        if (left(m)) return;                                           // it has gone meanwhile
        if (takeFloor(m)) r.run();
        else if (tries > 0) later(500, () -> inTurn(m, tries - 1, r));
    }

    /** Nobody played with them for a while: one of them comes to the mouse and complains; the others wait their turn. */
    private static void lonely(Mascot m, Life l, List<Mascot> all) {
        if (!act(m, "ChaseMouse")) { l.boredom = 92; return; }         // in the middle of something: a little later
        l.boredom = 40 + rnd.nextInt(20);
        sayCategory(m, "lonely", false);
        for (Mascot o : all) if (o != m) life(o).boredom = Math.min(life(o).boredom, 45 + rnd.nextInt(20));
    }

    // ------------------------------------------------------------ the window the user works in

    static final int SWITCH_SETTLE_MS = 3500;                          // flicking through windows is no news
    static final long SWITCH_GAP_MS = 40000, TOPIC_GAP_MS = 15 * 60000L;
    private static String topicSeen = null, topicNow = null;
    private static long topicSeenAt = 0, lastSwitchTalk = 0;
    private static volatile int topicTalk = 0;
    private static final Map<String, Long> topicTold = new java.util.HashMap<String, Long>();
    /** Test hook: topic of the last reaction to a newly opened program. */
    public static volatile String lastNotice = null;

    /** The longer the same program stays in front, the less they talk about it. */
    static double peekChance() { return !NeuroCfg.on("DesktopPeek") ? 0 : NeuroCfg.d("DesktopPeekChance") * Math.max(0.3, Math.pow(0.88, topicTalk)); }

    /** Once a second: when another kind of program came to the front and stayed, one of them says something about it straight away. */
    static void noticeWindow(long now, List<Mascot> all) {
        String[] w = Desktop.inFront();
        if (w == null) return;                                         // desktop, our own windows, private ones: nothing changes
        String key = LineLibrary.topicKey(w[0], w[1]);
        if (!key.equals(topicSeen)) { topicSeen = key; topicSeenAt = now; return; }
        if (key.equals(topicNow) || now - topicSeenAt < SWITCH_SETTLE_MS) return;
        boolean first = topicNow == null;
        Long told = topicTold.get(key);
        if (first || !NeuroCfg.on("SwitchReact") || !NeuroCfg.on("Speech") || quiet() || told != null && now - told < TOPIC_GAP_MS || now - lastSwitchTalk < SWITCH_GAP_MS) {
            topicNow = key; topicTalk = 0;
            if (first) topicTold.put(key, now);                        // what was open when they started is no news
            return;
        }
        List<Mascot> can = new ArrayList<Mascot>();
        for (Mascot m : all) if (!"Tuteling".equals(base(m.getImageSet())) && !m.isDragging() && now >= life(m).cooldownUntil && !Clones.isClone(m)) can.add(m);
        if (can.isEmpty()) { topicNow = key; topicTalk = 0; return; }
        final Mascot m = can.get(rnd.nextInt(can.size()));
        if (floorTaken() && now - topicSeenAt < 12000) return;         // lets the others finish first
        topicNow = key; topicTalk = 0;
        topicTold.put(key, now);
        lastSwitchTalk = now;
        lastNotice = key;
        life(m).nextChat = Math.max(life(m).nextChat, now + 25000);
        final String[] fw = w;
        if (rnd.nextDouble() < 1.5 * talkChance() && NeuroCfg.on("DesktopPeek") && talk(LineLibrary.topic(w[0], w[1]), true, false)) return;      // both of them
        worker.submit(() -> comment(m, fw, true));
        if (rnd.nextDouble() < 0.5) act(m, "SitAndFaceMouse");
    }

    /**
     * Says something about the window. {@code atOnce}: it was opened just now, so one of the recorded lines (they are there immediately and have a voice).
     * False when nothing new came to mind; then the caller talks about something else.
     */
    private static boolean comment(Mascot m, String[] w, boolean atOnce) {
        if (answering()) return true;                                  // the user waits for an answer
        String set = base(m.getImageSet());
        topicTalk++;
        boolean model = llmSelf() && Online.titles() && Lang.free() && Ollama.available() && (!atOnce || Ollama.loaded());
        boolean modelFirst = model && !atOnce && rnd.nextDouble() < NeuroCfg.d("LlmChance") && LiveVoice.can(set);
        String line = modelFirst ? aboutWindow(set, w) : null;
        String doing = Ask.activity(w[0], w[1]);
        if (line != null) { chatLine(m, line, true, doing); return true; }
        String own = LineLibrary.desktopLine(set, w[0], w[1]);
        if (own != null) { chatLine(m, own, false, doing); return true; }
        line = model && !modelFirst && LiveVoice.can(set) ? aboutWindow(set, w) : null;
        if (line != null) { chatLine(m, line, true, doing); return true; }
        return false;
    }

    private static String aboutWindow(String set, String[] w) {
        String line = Ask.window(set, w[0], w[1]);
        return voiced(set, line) ? line : null;
    }

    /** A line the small model made up that can be said: it makes sense and has got its voice. (Otherwise a recorded one is better.) */
    private static boolean voiced(String set, String line) { return meaningful(line) && !answering() && Ask.translated(set, line, false) && LiveVoice.prepare(set, line, false, 0, 9000); }

    static void maybeBanter(final Mascot m, final String line, final String doing, final boolean toUser) {
        if (!NeuroCfg.on("Banter") || quiet() || line == null || rnd.nextDouble() >= NeuroCfg.d("BanterChance")) return;
        final Mascot o = other(m);
        if (o == null) return;
        final String set = base(m.getImageSet()), oset = base(o.getImageSet());
        final int gen = life(m).gen;
        final long since = System.currentTimeMillis();
        final String[] reply = new String[1];
        java.util.concurrent.Future<?> thinking = null;
        if (!"Tuteling".equals(oset) && !"Tuteling".equals(set) && llmSelf() && (doing == null || Online.titles()) && Lang.free() && rnd.nextDouble() < 0.5) {
            Runnable job = () -> {                                         // while the first one is still talking
                if (answering() || !Ollama.available() || !Ollama.loaded() || !LiveVoice.can(oset)) return;       // not in memory: answer from the library instead of 10 s late
                String r = Ask.reply(oset, set, line, toUser, doing);
                if (voiced(oset, r)) reply[0] = r;
            };
            if (worker != null) thinking = worker.submit(job); else job.run();
        }
        final java.util.concurrent.Future<?> t = thinking;
        afterSpeaking(m, Math.min(6500, 1600 + Lang.weight(set, line) * 130L), () -> whenDone(t, 25, () -> {
            if (quiet() || life(m).gen != gen || askedAt > since) return;  // hushed, or the user has said something
            inTurn(o, 6, () -> {
                int g = life(o).gen;
                if (reply[0] != null) say(o, reply[0], true); else react(o, m, toUser);
                if (life(o).gen != g) lastBanter = oset + ":" + life(o).lastText;
            });
        }));
    }

    /** A recorded answer of o to what m has just said. It has to fit whoever that was said to: 「我也是！」 after 「你又在摸魚了」 made nobody understand who was meant. */
    static boolean react(Mascot o, Mascot m, boolean toUser) {
        String set = base(o.getImageSet()), cat = "Tuteling".equals(base(m.getImageSet())) ? "interject.tutel" : toUser ? "interject.user" : "interject.self";
        if (rnd.nextDouble() < 0.25 || !LineLibrary.hasFresh(set, cat)) cat = "interject";
        return sayCategory(o, cat, false);
    }

    /** Runs r when f is finished, at the latest after tries x 0.3 s. */
    private static void whenDone(final java.util.concurrent.Future<?> f, final int tries, final Runnable r) {
        if (f == null || f.isDone() || tries <= 0) r.run(); else later(300, () -> whenDone(f, tries - 1, r));
    }

    // ------------------------------------------------------------ presence: welcome back, morning, late night, staring

    private static long lastActive = System.currentTimeMillis(), lastNight = 0, lastStare = 0;
    private static Point lastCursor = null;
    private static boolean stareDone = false;
    private static final Map<Mascot, Long> hoverSince = new WeakHashMap<Mascot, Long>();
    /** Test hook: replaces the clock hour (0-23). */
    public static volatile Integer mockHour = null;
    /** Test hook: last presence event ("welcome", "morning", "night", "stare"). */
    public static volatile String lastPresence = null;

    static Mascot greeter() {
        List<Mascot> c = new ArrayList<Mascot>();
        for (Mascot m : mascots()) if (!"Tuteling".equals(base(m.getImageSet())) && !m.isDragging()) c.add(m);
        return c.isEmpty() ? null : c.get(rnd.nextInt(c.size()));
    }

    static void presence(long now, Point cursor, List<Mascot> all) {
        if (!NeuroCfg.on("Speech")) return;
        boolean moved = cursor != null && (lastCursor == null || Math.abs(cursor.x - lastCursor.x) + Math.abs(cursor.y - lastCursor.y) > 3);
        if (cursor != null) lastCursor = cursor;
        if (moved) { hoverSince.clear(); stareDone = false; }
        else if (cursor != null) stare(now, cursor, all);

        if (Desktop.locked()) return;                                  // greet once the desktop is back, not on the lock screen
        long idle = Desktop.idleMillis();                              // keyboard counts too: typing is not "away"
        if (idle >= 0 ? idle >= 1500 : !moved) {
            if (Desktop.foregroundFullscreen()) lastActive = now;      // watching a film or playing with a gamepad is not "away" either
            return;
        }
        long away = now - lastActive;
        lastActive = now;
        if (!NeuroCfg.on("Greetings") || gameMode() || quiet() || Desktop.foregroundFullscreen()) return;
        int hour = mockHour != null ? mockHour : java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date());
        boolean back = away >= NeuroCfg.d("AwayMinutes") * 60000, morning = hour >= 5 && hour < 11 && !day.equals(NeuroCfg.get("GreetedDay"));
        boolean night = hour >= 1 && hour < 5 && now - lastNight > 75 * 60000L;
        if (now < greetingUntil || birthday(new java.text.SimpleDateFormat("yyyy-MM-dd").format(Days.now().getTime()))) return;
        if (!back && !morning && !night) return;
        final Mascot g = greeter();
        String what = morning ? "morning" : back ? "welcome" : "night";
        if (g == null) return;
        greetingUntil = now + 20000;
        named(base(g.getImageSet()), what, line -> inTurn(g, 12, () -> {
            greetingUntil = 0;
            if (!greet(g, what, line)) return;                         // told to shut up a moment ago: no greeting
            lastPresence = what;
            if (morning) NeuroCfg.setAndStore("GreetedDay", day);      // once a day, also after a restart
            if (night) lastNight = now;
            if (!back) return;
            actSoon(g, 5, "ChaseMouse");
            final Mascot o = other(g);
            if (o != null && rnd.nextDouble() < 0.5) afterSpeaking(g, 1800, () -> inTurn(o, 6, () -> react(o, g, true)));
        }));
    }

    /** One is on its way: making the voice for a name takes a moment, and it only counts when it has been said. */
    private static long greetingUntil = 0;
    /** Hands over a greeting with the name of the user when it is known and the voice can be made at once; else null (then one of the recorded ones). */
    private static void named(final String set, final String what, final java.util.function.Consumer<String> then) {
        if (Memory.name() == null || worker == null || rnd.nextDouble() > 0.65 && !what.equals("birthday")) { then.accept(null); return; }
        worker.submit(() -> {
            String line = null;
            try { if (LiveVoice.can(set)) line = Memory.greeting(set, what); if (line != null && !LiveVoice.prepare(set, line, false, 0, 9000)) line = null; } catch (Throwable t) { log.log(Level.FINE, "greeting", t); }
            then.accept(line);
        });
    }
    private static boolean greet(Mascot m, String what, String line) {
        if (line == null) return sayCategory(m, what.equals("birthday") ? "when.birthday" : what, false);
        int g = life(m).gen;
        say(m, line, line, false);
        return life(m).gen != g;
    }

    /** The user's birthday: once on that day both of them come and congratulate, and dance. */
    private static boolean birthday(String day) {
        if (day.equals(NeuroCfg.get("BirthdayDay")) || !Memory.birthday(Days.now())) return false;
        final Mascot g = greeter();
        if (g == null) return false;
        NeuroCfg.setAndStore("BirthdayDay", day);
        greetingUntil = System.currentTimeMillis() + 60000;             // that is greeting enough
        named(base(g.getImageSet()), "birthday", line -> inTurn(g, 40, () -> {
            if (!greet(g, "birthday", line)) return;
            lastPresence = "birthday";
            actSoon(g, 5, "ChaseMouse");
            final Mascot sis = first("Eviling".equals(base(g.getImageSet())) ? "Neuron" : "Eviling"), o = sis != null && sis != g && !sis.isDragging() ? sis : other(g);
            if (o != null) { actSoon(o, 8, "ChaseMouse"); afterSpeaking(g, 900, () -> inTurn(o, 12, () -> sayCategory(o, "when.birthday", false))); }
            later(9000, () -> { if (!Party.begin(g)) for (Mascot m : mascots()) dance(m); });
        }));
        return true;
    }

    /** The pointer rests on a mascot for 3 s: it notices, once per rest and at most every 90 s. */
    private static void stare(long now, Point cursor, List<Mascot> all) {
        if (stareDone || !NeuroCfg.on("PokeReact") || quiet() || now - lastStare < 90000) return;
        for (Mascot m : all) {
            if (m.isDragging() || !m.getBounds().contains(cursor)) { hoverSince.remove(m); continue; }
            Long s = hoverSince.get(m);
            if (s == null) hoverSince.put(m, now);
            else if (now - s >= 3000 && !speaking(m, life(m)) && !floorTaken()) {
                hoverSince.clear();
                stareDone = true;
                lastStare = now;
                if (rnd.nextDouble() < 0.7 && sayCategory(m, "stared", false)) lastPresence = "stare";
                return;
            }
        }
    }

    private static final java.util.Timer timer = new java.util.Timer("NeuroTimer", true);

    /** Drag released. Whether that was a throw or she was put down gently turns out on the way down (PutDown). */
    public static void onRelease(final Mascot m) {
        try {
            synchronized (clickedAt) {
                Long t = clickedAt.get(m);
                if (t != null && System.currentTimeMillis() - t < 300) { touch(life(m)); return; }     // a click, not a throw
            }
            PutDown.begin(m);
        } catch (Throwable t) { }
    }

    public static void onUserThrow(Mascot m) {
        try {
            Life l = life(m);
            touch(l);
            long now = System.currentTimeMillis();
            l.mood = Math.max(0, l.mood - 8);
            l.affinity = Math.max(0, l.affinity - 1.5);
            l.throwsAt.addLast(now);
            long win = NeuroCfg.i("SulkWindowSeconds") * 1000L;
            while (!l.throwsAt.isEmpty() && now - l.throwsAt.peekFirst() > win) l.throwsAt.removeFirst();
            if (NeuroCfg.on("Life") && l.throwsAt.size() >= Math.max(1, NeuroCfg.i("SulkThrows"))) {
                l.throwsAt.clear();
                l.sulkUntil = now + NeuroCfg.i("SulkSeconds") * 1000L;
                l.mood = Math.max(0, l.mood - 15);
                aside(m, "sulk");
            } else if (rnd.nextDouble() < 0.4) {
                aside(m, "thrown");
            }
        } catch (Throwable t) { }
    }

    public static void onPetted(Mascot m) {
        try {
            Life l = life(m);
            touch(l);
            long now = System.currentTimeMillis();
            if (now - l.lastPat < 2500) return;              // one long rub counts again every 2.5 s
            l.lastPat = now; Diary.count("pat");
            l.mood = Math.min(100, l.mood + 6);
            l.affinity = Math.min(100, l.affinity + 1);
            if (l.sulking()) l.sulkUntil -= 20000;
            if (!quiet() && !speaking(m, l) && rnd.nextDouble() < 0.75) aside(m, "petted");
            l.pokeUntil = Math.max(now + 6000, l.bubbleUntil);
        } catch (Throwable t) { }
    }

    /** Keeps the bubble above the mascot; called from Mascot.apply (cheap when no bubble). */
    public static void follow(Mascot m) {
        try {
            Life l;
            synchronized (lives) { l = lives.get(m); }
            if (l != null && l.bubble != null && l.bubble.isShowing()) l.bubble.follow(m);
        } catch (Throwable t) { }
    }

    public static void disposed(Mascot m) {
        try {
            Life l;
            synchronized (lives) { left.add(m); l = lives.remove(m); }
            if (l != null && l.bubble != null) l.bubble.dispose();
            AudioOut.stop(m);
        } catch (Throwable t) { }
    }

    /** Behaviour weight multiplier from the stats. */
    public static double weightFactor(String name, Mascot m) {
        try {
            double f = 1.0;
            if (name != null && Focus.on()) { double w = Focus.weight(name); if (w <= 0) return 0; f = w; }
            if (name != null && Songs.on() && NeuroCfg.on("SongListen") && (protectedBehavior(name) || name.equals("ChaseMouse"))) return 0;      // while there is a song nobody begins something long: they sit down and listen
            if (m != null && name != null && Frames.high(m)) {                   // on top of something: she cannot crawl there, or pull anything out of the floor (the pictures end at the floor)
                if (name.startsWith("Crawl") || name.equals("PullUpShimeji") || name.equals("Gymbag") || name.equals("Potion")) return 0;
            }
            if (m != null && name != null && (Ledges.active() || Ledges.under(m) != null)) {                  // inside a full-screen window
                if (name.contains("ThrowIE")) return 0;                             // nothing there can be carried away
                if (name.equals("JumpFromBottomOfIE") && m.getEnvironment().getActiveIE().getHeight() < 60) return 0;       // nothing to hang from
                if (Ledges.under(m) != null) {                                      // she has just climbed up there: mostly sit, not run off to somebody at once
                    if (name.startsWith("Sit") || name.equals("LieDown")) f = 5;
                    else if (name.endsWith("AndJump") || name.startsWith("JumpFrom")) f = 0.3;
                    else if (name.startsWith("Hug") || name.startsWith("Hurl") || name.equals("AskForHugs") || name.equals("ThrowTutel") || name.equals("AskToBeThrown") || name.equals("ChaseMouse")) f = 0.06;
                }
            }
            if (m == null || name == null || !NeuroCfg.on("Life") || Focus.on()) return f;
            Life l = life(m);
            if (l.sulking()) {
                if (name.equals("ChaseMouse") || name.equals("SitAndFaceMouse") || name.equals("AskForHugs") || name.startsWith("Hug")) return 0.05;
            }
            if (name.equals("SitAndFaceMouse")) f *= 0.5 + l.affinity / 50.0;
            if (name.equals("HeartHeartHeart") || name.equals("Wink") || name.equals("MagicTrick")) f *= l.mood > 70 ? 1.6 : (l.mood < 35 ? 0.4 : 1.0);
            if (name.equals("LieDown") || name.equals("SitDown") || name.equals("SitWhileDanglingLegs")) f *= l.mood < 35 ? 1.6 : 1.0;
            if (name.startsWith("Run") || name.startsWith("Climb") || name.startsWith("Jump")) f *= 1.0 + l.boredom / 250.0;
            if (name.startsWith("Hug") || name.equals("AskForHugs")) f *= 0.6 + l.mood / 100.0;
            return f;
        } catch (Throwable t) { return 1.0; }
    }

    // ------------------------------------------------------------ speech

    static void spontaneous(final Mascot m, Life l) {
        long now = System.currentTimeMillis();
        if (!NeuroCfg.on("Speech") || quiet() || now < l.cooldownUntil || m.isDragging() || Hide.in(m)) return;
        final String set = base(m.getImageSet());
        String cat = l.sulking() ? "sulk" : l.mood < 35 ? "sad" : (l.mood > 75 && rnd.nextDouble() < 0.4) ? "happy" : "idle";
        if (!cat.equals("sulk") && !LineLibrary.hasFresh(set, cat)) cat = "idle";      // there are only a few happy and sad ones
        boolean tutel = "Tuteling".equals(set);
        if (!cat.matches("sulk|sad")) {
            if (!tutel && rnd.nextDouble() < talkChance()) {
                String[] w = rnd.nextDouble() < peekChance() ? Desktop.inFront() : null;
                if (talk(w == null ? null : LineLibrary.topic(w[0], w[1]), false, false)) return;
            }
            if (!tutel && rnd.nextDouble() < 0.12 && Favourites.offer(m)) return;
            if (!tutel && worker != null && rnd.nextDouble() < Quotes.chance && !Quotes.of(set).isEmpty()) { worker.submit(() -> { if (!answering()) Quotes.say(m); }); return; }
            String today = occasion(set, l);
            if (today != null) { chatCategory(m, today); return; }
            if (!tutel && worker != null && rnd.nextDouble() < 0.05 && Memory.likes()) {
                final String fcat = cat;
                worker.submit(() -> {                                      // something the user has told about himself
                    String line = answering() || !LiveVoice.can(set) ? null : Memory.think(set);
                    if (line != null && LiveVoice.prepare(set, line, false, 0, 9000)) chatLine(m, line, true, null); else chatCategory(m, fcat);
                });
                return;
            }
        }
        if (!tutel && rnd.nextDouble() < peekChance()) {
            final String[] w = Desktop.inFront();
            if (w != null) {
                final String fcat = cat;
                worker.submit(() -> { if (!comment(m, w, false)) chatCategory(m, fcat); });
                return;
            }
        }
        if (!tutel && llmSelf() && Lang.free() && rnd.nextDouble() < NeuroCfg.d("LlmChance")) {
            final String fcat = cat;
            final double mood = l.mood;
            worker.submit(() -> {
                if (answering()) return;
                String line = null;
                if (Ollama.available() && LiveVoice.can(set)) line = Ask.alone(set, mood);
                if (voiced(set, line)) chatLine(m, line, true, null); else chatCategory(m, fcat);
            });
            return;
        }
        chatCategory(m, cat);
    }

    /** From this affinity on she says it: that she likes the user. */
    static final double CLOSE = 70;

    /** Now and then something about this day or this hour, or something nice to somebody she likes; mostly null. */
    private static String occasion(String set, Life l) {
        double r = rnd.nextDouble();
        if (r < 0.08 && l.affinity >= CLOSE && LineLibrary.hasFresh(set, "close")) return "close";
        List<String> now = new ArrayList<String>();
        java.util.Calendar c = Days.now();
        if (r < 0.26 && Memory.birthday(c)) now.add("birthday");
        if (r < 0.26) now.addAll(Days.special(c));                     // a special day comes first, and more often
        if (r < 0.17) { List<String> usual = Days.usual(c); java.util.Collections.shuffle(usual, rnd); now.addAll(usual); }
        for (String d : now) if (LineLibrary.hasFresh(set, "when." + d)) return "when." + d;
        return null;
    }

    /** Those who are just now talking with each other. */
    private static volatile Mascot[] talkers = {};
    /** In the middle of a sentence, or of a talk with the other one. */
    static boolean midTalk(Mascot m) { for (Mascot x : talkers) if (x == m) return true; return AudioOut.isPlaying(m) || System.currentTimeMillis() < life(m).talkUntil; }
    /** Something it says because it was picked up, thrown or patted: only when it is not talking already. What it has begun to say it says to the end. */
    static boolean aside(Mascot m, String cat) { return !midTalk(m) && sayCategory(m, cat, false); }

    public static boolean sayCategory(Mascot m, String cat, boolean force) {
        String line = LineLibrary.pick(base(m.getImageSet()), cat);
        if (line == null) return false;
        int g = life(m).gen;
        say(m, line, false, force);
        if (life(m).gen == g) return false;       // a cool-down swallowed the line
        LiveVoice.record(m.getImageSet(), line);
        return true;
    }

    public static void say(Mascot m, String text, boolean live) { say(m, text, live, false); }

    /** Shows a bubble and plays the voice. live = made up by the small model; its voice was made before (LiveVoice.prepare). */
    public static void say(Mascot m, String text, boolean live, boolean force) { say(m, text, text, force); }

    /** {@code text}: the line as the program knows it (see Lang). {@code recorded}: the line whose recording is played when no voice was made for the text itself. */
    static void say(final Mascot m, final String text, String recorded, boolean force) {
        try {
            if (m == null || text == null || text.trim().isEmpty()) return;
            if (!NeuroCfg.on("Speech") || left(m) || Hush.asleep()) return;
            final Life l = life(m);
            if (!force && (System.currentTimeMillis() < l.cooldownUntil || Bed.asleep(m))) return;
            ++l.gen;
            l.lastText = text;
            if (spoken != null) spoken.accept(m, text);
            String set = base(m.getImageSet()), shown = Lang.shown(set, text), under = Lang.under(set, text);
            int length = Math.max(Lang.weight(shown), Lang.weight(under));
            long ms = (long) Math.max(NeuroCfg.d("BubbleSeconds") * 1000, 1500 + length * 220);
            // voice length, so the text types itself out together with the voice
            long speakMs = 0;
            File clip = null;
            byte[] made = null;
            if (NeuroCfg.on("Voice") && !Hush.muted() && !"Tuteling".equals(set)) {
                if (NeuroCfg.on("ClipVoice") && (!busy() || NeuroCfg.on("ClipsWhenBusy"))) clip = VoiceClips.find(set, Lang.spoken(set, text));
                if (clip == null && LiveVoice.wanted()) made = LiveVoice.of(set, text);
                if (clip == null && made == null && NeuroCfg.on("ClipVoice") && (!busy() || NeuroCfg.on("ClipsWhenBusy"))) clip = VoiceClips.find(set, Lang.spoken(set, recorded));
                speakMs = made != null ? LiveVoice.millis(made) : clip != null ? wavMillis(clip) : 0;
            }
            ms = Math.max(ms, speakMs + 1800);
            l.talkUntil = System.currentTimeMillis() + 300 + (speakMs > 0 ? speakMs : Math.min(3200, 500 + 110L * length));
            l.bubbleUntil = System.currentTimeMillis() + ms;
            if (NeuroCfg.on("Bubble")) {
                if (l.bubble == null) l.bubble = new Bubble(() -> shutUp(m));
                l.bubble.show(shown, under, m, m.getBounds(), speakMs);
            }
            if (!NeuroCfg.on("Voice") || Hush.muted()) return;
            if ("Tuteling".equals(set)) {
                if (NeuroCfg.on("TutelSqueak")) AudioOut.turtle(m);
                return;
            }
            if (made != null) AudioOut.playWavBytes(m, made);
            else if (clip != null) AudioOut.playFile(m, clip);
        } catch (Throwable t) {
            log.log(Level.WARNING, "say", t);
        }
    }

    /** Only to read: what she sings. */
    static void sign(Mascot m, String text) {
        try {
            if (!NeuroCfg.on("Bubble") || left(m)) return;
            Life l = life(m);
            if (l.bubble == null) l.bubble = new Bubble(() -> shutUp(m));
            l.bubbleUntil = System.currentTimeMillis() + 5000;
            l.bubble.show(text, null, m, m.getBounds(), 0);
        } catch (Throwable t) { log.log(Level.FINE, "sign", t); }
    }

    static long wavMillis(File f) {
        try {
            if (f.getName().endsWith(".m4a")) { javax.sound.sampled.AudioInputStream a = Score.clip(f); return (long) (a.getFrameLength() * 1000.0 / a.getFormat().getFrameRate()); }
            javax.sound.sampled.AudioFileFormat ff = javax.sound.sampled.AudioSystem.getAudioFileFormat(f);
            float rate = ff.getFormat().getFrameRate();
            return ff.getFrameLength() > 0 && rate > 0 ? (long) (ff.getFrameLength() * 1000.0 / rate) : 0;
        } catch (Throwable t) { return 0; }
    }

    public static boolean isSpeaking(Mascot m) {
        Life l;
        synchronized (lives) { l = lives.get(m); }
        return l != null && ((l.bubble != null && l.bubble.isShowing()) || AudioOut.isPlaying(m));
    }

    /** Stops the bubble and audio now, then a short cooldown. */
    public static void shutUp(Mascot m) {
        try {
            Life l = life(m);
            l.gen++;
            if (l.bubble != null) l.bubble.hide();
            AudioOut.stop(m);
            l.talkUntil = 0;
            l.cooldownUntil = System.currentTimeMillis() + NeuroCfg.i("ShutUpCooldownSeconds") * 1000L;
            l.nextChat = Math.max(l.nextChat, l.cooldownUntil);
        } catch (Throwable t) { }
    }

    /** The microphone is open: nobody talks into it, and nobody begins to. */
    static void hearing(boolean on) {
        if (!on) return;
        for (Mascot m : mascots()) try {
            Life l = life(m);
            if (speaking(m, l)) { l.gen++; if (l.bubble != null) l.bubble.hide(); AudioOut.stop(m); l.talkUntil = 0; }
            l.nextChat = Math.max(l.nextChat, System.currentTimeMillis() + 15000);
        } catch (Throwable t) { }
    }

    public static void shutUpAll() { NewYear.stop(); Songs.stop(); for (Mascot m : mascots()) shutUp(m); }

    // ------------------------------------------------------------ singing (see Songs)

    /** 「唱歌」, 「Evil 唱 BOOM」 typed in the talk box. */
    private static void singCommand(Intent in, Mascot speaker) {
        if (Encore.same(in.text)) { Encore.again(speaker); return; }
        if (Encore.wish(in.text)) { Encore.more(speaker); return; }
        if (Favourites.command(in.text, speaker) || Playlist.command(in.text, speaker)) return;
        Songs.Song s = Songs.wished(in.text);
        boolean all = "all".equals(in.who);
        if (s == null && Karaoke.on()) {                                                              // not one of ours: the site may have it
            String name = Karaoke.wished(in.text);
            if (name != null) { Karaoke.ask(name, all ? null : speaker, speaker); return; }
            if (S2T.convert(in.text).matches("\\s*(?:點歌|卡拉ok|(?i:karaoke))[吧啊呀啦嘛喔！!。~～\\s]*")) { Karaoke.open(speaker, null); return; }
        }
        if (s == null) s = Songs.any(all ? null : in.who);
        else if (!all && !s.by(in.who) && !s.who.isEmpty()) all = true;                               // that one is the sister's
        sing(s, all ? null : speaker, speaker);
    }

    /** From the menu and the talk box: they say something about it, and then they sing it. Null: any song. {@code asked}: who is to sing (null: whoever sings it). */
    static void sing(Songs.Song s, Mascot asked, Mascot near) { sing(s, asked, near, false); }
    /** {@code goesOn}: the next one of a list, about which nothing is said. */
    static void sing(Songs.Song s, Mascot asked, Mascot near, boolean goesOn) { if (s != null && !goesOn) Favourites.chose(s); sing(s, asked, near, goesOn ? null : "reply.sing"); }
    /** {@code line}: from which lines she says something first (null: nothing). */
    static void sing(Songs.Song s, Mascot near, String line) { sing(s, null, near, line); }
    private static void sing(Songs.Song s, Mascot asked, Mascot near, String line) {
        if (line != null) setQuiet(0);
        if (s == null) s = Songs.any(asked == null ? null : base(asked.getImageSet()));
        List<Mascot> all = mascots();
        if (near == null && !all.isEmpty()) near = all.get(0);
        if (near == null) return;
        if (Songs.all().isEmpty() || s == null) { life(near).cooldownUntil = 0; sayCategory(near, "song.none", true); return; }
        Mascot first = null;
        for (String w : s.who) if (first == null) first = asked != null && w.equals(base(asked.getImageSet())) ? asked : first(w);
        if (first == null && s.who.isEmpty()) first = "Tuteling".equals(base(near.getImageSet())) ? null : near;
        if (first == null && !s.who.isEmpty() || !Songs.any(s)) { life(near).cooldownUntil = 0; sayCategory(near, "song.away", true); return; }
        if (first == null) first = near;
        if (!Songs.playbackAvailable()) return;
        Songs.cut();
        if (line != null) { life(first).cooldownUntil = 0; if (!sayCategory(first, line.equals("reply.sing") && s.inst() && !"Tuteling".equals(base(first.getImageSet())) ? "song.inst" : line, true)) sayCategory(first, "reply.sing", true); }
        Songs.sing(s, asked != null ? asked : first);
    }
    /** The audio player could not open the file. */
    static void songFails(Mascot m) { sayCategory(m, "song.fails", true); }

    // ------------------------------------------------------------ dialogues: talks and squabbles of Neuro and Evil

    /** One line of a dialogue; comes back when it has been said and {@code gap} ms more have passed. Nobody chats in between. Returns its number (Life.gen): when that has changed, she has said something else. */
    private static int sayAndWait(Mascot m, String line, long gap) throws InterruptedException {
        say(m, line, false, true);
        Life l = life(m);
        int gen = l.gen;
        long end = Math.max(l.talkUntil, System.currentTimeMillis() + 700) + gap;
        l.talkUntil = Math.max(l.talkUntil, end + 400);
        LiveVoice.record(m.getImageSet(), line);
        while (l.gen == gen && (System.currentTimeMillis() < end || AudioOut.isPlaying(m) && System.currentTimeMillis() < end + 9000)) Thread.sleep(50);      // not before the voice has finished
        return gen;
    }

    /**
     * Says the lines one after the other. False when they broke off: they were told to be quiet, the user has said or done something, or one of them has gone.
     * {@code anyway}: also while it should be quiet (it was asked for in the menu).
     */
    private static boolean play(List<String[]> lines, long gap, boolean anyway, Mascot... cast) throws InterruptedException {
        talkers = cast;
        try { return playAll(lines, gap, anyway, cast); } finally { talkers = new Mascot[0]; }
    }
    private static boolean playAll(List<String[]> lines, long gap, boolean anyway, Mascot... cast) throws InterruptedException {
        long since = System.currentTimeMillis(), hushed = hushed(cast);
        int[] gen = new int[cast.length];
        for (int i = 0; i < cast.length; i++) if (cast[i] != null) gen[i] = life(cast[i]).gen;
        for (String[] step : lines) {
            if (askedAt > since || quiet() && !anyway || hushed(cast) > hushed || !NeuroCfg.on("Speech")) return false;
            int who = -1;
            for (int i = 0; i < cast.length; i++) {
                if (cast[i] == null) continue;
                if (left(cast[i]) || life(cast[i]).gen != gen[i]) return false;                     // carried around they go on talking
                if (step[0].equals(base(cast[i].getImageSet()))) who = i;
            }
            if (who >= 0) gen[who] = sayAndWait(cast[who], step[1], gap);
        }
        return true;
    }
    /** Grows when one of them is told to be quiet. */
    private static long hushed(Mascot... cast) {
        long h = 0;
        for (Mascot m : cast) if (m != null) h += life(m).cooldownUntil;
        return h;
    }

    /** Both on the floor and free: they stop and look at each other. */
    private static void faceEachOther(Mascot n, Mascot e) {
        String how = rnd.nextBoolean() ? "SitDown" : "StandUp";
        for (Mascot m : new Mascot[]{n, e}) if (onFloor(m)) act(m, how);
        turn(n, e); turn(e, n);
    }
    private static void turn(Mascot m, Mascot to) { if (onFloor(m) && !contact(behaviorName(m))) m.setLookRight(to.getAnchor().x > m.getAnchor().x); }

    static final long TALK_GAP_MS = 4 * 60000L;
    private static volatile long lastTalkAt = 0;
    /** Test hook: what kind the last talk was ("Chat", "Chat.desktop.youtube", "Chat.when.xmas"). */
    public static volatile String lastTalk = null;

    /** How often something one of them would say becomes a talk of both. */
    private static double talkChance() { return NeuroCfg.on("Banter") ? 0.6 * NeuroCfg.d("BanterChance") * (busy() ? 0.5 : 1) : 0; }
    private static boolean canTalk(Mascot m) { Life l = life(m); return !m.isDragging() && !Petting.isOn(m) && !l.sulking() && l.mood >= 35 && System.currentTimeMillis() >= l.cooldownUntil; }

    /**
     * Neuro and Evil talk with each other for a few lines; when the turtle is there it sometimes has its say too.
     * {@code topic}: what kind of window is in front, or null; {@code only}: about nothing else than that. {@code asked}: the user wants to hear it. False when this is not the moment.
     */
    static boolean talk(String topic, boolean only, boolean asked) {
        final Mascot n = first("Neuron"), e = first("Eviling"), t = first("Tuteling");
        long now = System.currentTimeMillis();
        if (n == null || e == null || !NeuroCfg.on("Speech")) return false;
        if (!asked && (quiet() || floorTaken() || now < squabbleBusyUntil || now - lastTalkAt < TALK_GAP_MS || !canTalk(n) || !canTalk(e))) return false;
        List<String> about = new ArrayList<String>();
        if (topic != null && (only || rnd.nextDouble() < 0.6)) about.add("Chat.desktop." + topic);
        if (!only) {
            java.util.Calendar c = Days.now();
            for (String d : Days.special(c)) if (rnd.nextDouble() < 0.4) about.add(0, "Chat.when." + d);
            if (Memory.birthday(c) && rnd.nextDouble() < 0.5) about.add(0, "Chat.when.birthday");
            for (String d : Days.usual(c)) if (rnd.nextDouble() < 0.15) about.add("Chat.when." + d);
        }
        List<String[]> lines = new ArrayList<String[]>();
        String kind = null;
        for (String a : about) if (lines.isEmpty()) lines = LineLibrary.script(kind = a, t != null, true);
        if (lines.isEmpty() && !only) lines = LineLibrary.script(kind = "Chat", t != null, false);
        if (lines.isEmpty() || !asked && !takeFloor(n)) return false;
        lastTalkAt = now; lastTalk = kind;
        squabbleBusyUntil = Math.max(squabbleBusyUntil, now + 60000);
        final List<String[]> all = lines;
        final Mascot turtle = lines.stream().anyMatch(s -> s[0].equals("Tuteling")) ? t : null;
        Thread th = new Thread(() -> {
            try {
                while (asked && talking(null) && System.currentTimeMillis() - now < 6000) Thread.sleep(50);       // whoever is talking finishes the sentence
                faceEachOther(n, e);
                boolean whole = play(all, 250, false, n, e, turtle);
                for (Mascot m : new Mascot[]{n, e, turtle}) {
                    if (m == null) continue;
                    Life l = life(m);
                    if (whole) l.mood = Math.min(100, l.mood + 3);
                    l.nextChat = Math.max(l.nextChat, System.currentTimeMillis() + 15000 + rnd.nextInt(15000));
                }
            } catch (Throwable x) { log.log(Level.FINE, "talk", x); }
        }, "NeuroChat");
        th.setDaemon(true);
        th.start();
        return true;
    }

    /** One of the short talks of this kind (Cookie), right where they are; whatever their hands do goes on. */
    static boolean chat(final String kind) {
        final Mascot n = first("Neuron"), e = first("Eviling");
        long now = System.currentTimeMillis();
        if (n == null || e == null || !NeuroCfg.on("Speech") || quiet() || floorTaken() || Songs.on() || now < squabbleBusyUntil || midTalk(n) || midTalk(e) || !canTalk(n) || !canTalk(e)) return false;
        final List<String[]> lines = LineLibrary.script(kind, true, true);
        if (lines.isEmpty() || !takeFloor(n)) return false;
        lastTalkAt = now; lastTalk = kind; squabbleBusyUntil = Math.max(squabbleBusyUntil, now + 30000);
        Thread th = new Thread(() -> {
            try { for (Mascot m : new Mascot[]{n, e}) if (onFloor(m) && interruptible(m) && !behaviorName(m).equals("Snack")) { act(m, "SitDown"); turn(m, m == n ? e : n); } play(lines, 250, false, n, e); } catch (Throwable x) { log.log(Level.FINE, "chat", x); }
        }, "NeuroChat");
        th.setDaemon(true); th.start();
        return true;
    }

    /** Neuro and Evil argue a bit, Neuro maybe hurls Evil, then they make up with a hug. */
    public static boolean squabble(boolean force) {
        final Mascot n = first("Neuron"), e = first("Eviling");
        if (n == null || e == null || "Weuron".equals(n.getImageSet())) return false;
        if (!force && (quiet() || floorTaken() || n.isDragging() || e.isDragging() || NeuroExtras.isBusy(n) || NeuroExtras.isBusy(e) || !onFloor(n) || !onFloor(e))) return false;
        squabbleBusyUntil = System.currentTimeMillis() + 60000;
        lastTalkAt = System.currentTimeMillis();                       // no friendly talk right after it
        final boolean anyway = quiet();
        Thread t = new Thread(() -> {
            try {
                turn(n, e); turn(e, n);
                if (!play(LineLibrary.script("Squabble"), 350, anyway, n, e)) return;
                life(n).mood -= 6; life(e).mood -= 6;
                if (rnd.nextBoolean() && act(n, "HurlEvil")) Thread.sleep(6000);
                Thread.sleep(1200);
                play(LineLibrary.script("Makeup"), 350, anyway, n, e);
                act(n, "HugEvil");
                life(n).mood = Math.min(100, life(n).mood + 18);
                life(e).mood = Math.min(100, life(e).mood + 18);
            } catch (Throwable x) { }
        }, "NeuroSquabble");
        t.setDaemon(true);
        t.start();
        return true;
    }

    // ------------------------------------------------------------ talking to them

    /** Handles a line typed into 「跟牠們說話」. Runs the parse on the worker thread. */
    public static void userSays(final String text, final java.util.function.Consumer<Intent> done) { userSays(text, null, done); }

    /**
     * {@code to}: who the talk box is aimed at (Neuron / Eviling / Tuteling), or null / "all" for everyone.
     * A name typed in the text wins when she is the one who is called or told to do something (「叫 Evil 過來」 while talking to Neuro), see Intent.addressed.
     */
    public static void userSays(final String typed, final String to, final java.util.function.Consumer<Intent> done) {
        if (typed == null || typed.trim().isEmpty()) return;
        final String text = Intent.meant(typed);
        final long at = askedAt = System.currentTimeMillis();
        answerBy = at + 30000;
        final boolean[] shown = {false};
        Runnable job = () -> {
            try {
                boolean llm = llmAllowed() && Ollama.available();
                Intent in = Intent.parse(text, llm);
                Intent.addressed(in, text, to);
                in.at = at;
                log.info("talk: " + in + (to != null ? " (to " + to + ")" : ""));
                Map<Mascot, String> before = new java.util.IdentityHashMap<Mascot, String>();
                for (Mascot m : mascots()) before.put(m, life(m).lastText);
                execute(in, llm);
                if (in.reply == null) {
                    List<Mascot> asked = targets(in.who);
                    for (Mascot m : mascots()) {
                        String now = life(m).lastText;
                        if (now != null && now != before.get(m) && (in.reply == null || asked.contains(m))) { in.reply = now; in.replier = base(m.getImageSet()); }
                    }
                }
                Runnable show = () -> { shown[0] = true; if (done != null) done.accept(in); };
                if (in.then == null) show.run(); else { answerBy = Math.max(answerBy, System.currentTimeMillis() + 70000); in.then.accept(show); }
            } catch (Throwable t) {
                log.log(Level.WARNING, "talk", t);
                if (!shown[0] && done != null) { Intent in = new Intent(); in.text = text; in.type = "chat"; done.accept(in); }      // the talk box must not wait for ever
            }
            finally { voicing = false; if (askedAt == at) answerBy = 0; }
        };
        if (worker != null) worker.submit(job); else job.run();
    }

    /** From the menu: everybody dances. */
    static void danceAll() { Intent in = new Intent(); in.type = "dance"; in.who = "all"; execute(in, false); }
    static boolean dance(Mascot m) { return go(m, "Dance") || go(m, "HeartHeartHeart", "Wink", "MagicTrick"); }

    /** Does anybody dance? */
    static boolean dancing() { for (Mascot m : mascots()) if (behaviorName(m).equals("Dance")) return true; return false; }

    /** The PC plays music (see Music): everybody who is free dances to it, for so many beats. {@code word}: one of them says something about it. Returns how many dance. */
    static int dance(boolean word, final int beats) {
        List<Mascot> free = new ArrayList<Mascot>();
        for (Mascot m : mascots()) {
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            if (c != null && c.getBehaviorNames().contains("Dance") && onFloor(m) && interruptible(m) && !life(m).sulking()) free.add(m);
        }
        java.util.Collections.shuffle(free, rnd);
        Mascot says = null;
        for (Mascot m : free) if (says == null || "Tuteling".equals(base(says.getImageSet()))) says = m;
        if (says == null) return 0;
        free.remove(says);
        free.add(0, says);
        int n = 0;
        long wait = 0;
        for (final Mascot m : free) {
            if (n == 0) { com.group_finity.mascot.action.Dance.beats(m, beats); if (!act(m, "Dance")) return 0; }
            else if (rnd.nextDouble() < 0.88) later(wait, () -> { if ((Music.playing || Songs.sounding()) && onFloor(m)) { com.group_finity.mascot.action.Dance.beats(m, beats); act(m, "Dance"); } });
            n++;
            wait += 500 + rnd.nextInt(1500);
        }
        final Mascot one = says;
        if (word && NeuroCfg.on("Speech") && !quiet()) inTurn(one, 4, () -> { if (Music.playing) sayMusic(one); });
        return n;
    }

    /** Something about the music; not about a sister who is not there. */
    private static void sayMusic(Mascot m) {
        String set = base(m.getImageSet());
        if (!LineLibrary.hasFresh(set, "music")) return;
        boolean both = first("Neuron") != null && first("Eviling") != null;
        for (int i = 0; i < 6; i++) {
            String line = LineLibrary.pick(set, "music");
            if (line == null) return;
            if (!both && (line.contains("Evil") || line.contains("Neuro"))) continue;
            say(m, line, false);
            return;
        }
    }

    /** The music has stopped: so do they, at the next beat. */
    static void stopDancing() { com.group_finity.mascot.action.Dance.stop(); }

    /** Something that was chosen in a menu, as if it had been typed. */
    static void order(final Intent in) {
        Runnable job = () -> {
            try { execute(in, false); if (in.then != null) in.then.accept(() -> { }); }
            catch (Throwable t) { log.log(Level.FINE, "order", t); }
            finally { voicing = false; }
        };
        if (worker != null) worker.submit(job); else job.run();
    }

    /** Drops from a wall or the ceiling (the engine's own FallFromWall does not move away from the wall, so it grabs it again). */
    static void letGo(Mascot m) {
        try {
            String b = behaviorName(m);
            if (onFloor(m) || NeuroExtras.isBusy(m) || contact(b) || b.equals("Dragged") || b.equals("Thrown") || b.startsWith("Fall")) return;
            Point p = m.getAnchor();
            boolean wall = m.getEnvironment().getWall().isOn(p);
            m.setAnchor(new Point(p.x + (wall ? (m.isLookRight() ? -2 : 2) : 0), p.y + (wall ? 0 : 2)));
            m.setBehavior(Main.getInstance().getConfiguration(m.getImageSet()).buildBehavior("Fall"));
        } catch (Throwable t) { log.log(Level.FINE, "let go", t); }
    }

    private static final String[] SPLITS = {"SplitIntoTwo", "PullUpShimeji", "Gymbag", "Potion"};

    /** 「分身」 / 「分身消失」 typed in the talk box. */
    private static void cloneCommand(boolean make, List<Mascot> ts, Mascot speaker) {
        if (!make) { sayCategory(speaker, Clones.recall() > 0 ? "reply.unclone" : "reply.unknown", true); return; }
        List<Mascot> can = new ArrayList<Mascot>();
        for (Mascot m : ts) {
            Configuration c = Main.getInstance().getConfiguration(m.getImageSet());
            if (c != null && Clones.blockReason(m) == null) for (String b : SPLITS) if (c.getBehaviorNames().contains(b)) { can.add(m); break; }
        }
        java.util.Collections.shuffle(can);
        for (Mascot m : can) for (String b : SPLITS) if (actNow(m, b)) { sayCategory(m, "reply.clone", true); return; }
        if (!can.isEmpty() && go(can.get(0), SPLITS)) { sayCategory(can.get(0), "reply.clone", true); return; }      // on a wall or in a hug: a little later
        String why = "Tuteling".equals(base(speaker.getImageSet())) ? null : Clones.blockReason(speaker);
        sayCategory(speaker, why == null ? "reply.unknown" : why.startsWith("設定") ? "clone.off" : why.startsWith("分身") ? "clone.self" : "clone.full", true);
    }

    /** Hook for the talk box so it is hidden while the screen is captured. */
    public static volatile java.awt.Window talkWindow = null;
    /** Test hook: what happened during the last look ("vision", "titles", "template", "off", "secret"...). */
    public static volatile String lastLookPath = null;
    /** Why there was no look at the picture: off, busy, none (not installed), failed (nothing usable came). */
    static volatile String blind = null;

    /** 「我在幹嘛？」: peek at the desktop (screenshot for the picture model, else window titles) and answer in character. */
    static void look(Mascot sp, Intent in) {
        String set = base(sp.getImageSet());
        if ("Tuteling".equals(set)) { sayCategory(sp, "reply.look", true); lastLookPath = "tutel"; return; }
        if (!NeuroCfg.on("DesktopPeek")) { sayCategory(sp, "reply.look.off", true); lastLookPath = "off"; return; }
        boolean secret = Desktop.blacklistedVisible();
        String fg = Desktop.lastOtherTitle();
        if (fg != null && fg.trim().isEmpty()) fg = null;
        List<String> titles = Desktop.visibleTitles(8);
        sayCategory(sp, "reply.look", true);
        LiveVoice.can(set);                                            // gets it ready meanwhile, if it is not
        String line = null;
        String path = null;
        blind = !NeuroCfg.on("ScreenLook") ? "off" : busy() ? "busy" : !Ollama.visionAvailable() ? "none" : "failed";
        if (!secret && blind.equals("failed")) {
            String img = Desktop.screenshotBase64(1280, talkWindow);
            if (img != null) {
                if (answerBy > 0) answerBy = Math.max(answerBy, System.currentTimeMillis() + 90000);      // without a graphics card half a minute
                line = Ask.eye(set, in.text, fg, titles, img);
                if (line != null) { path = "vision"; if (!Online.titles()) Online.hide(line); }
            }
        }
        if (line == null && llmAllowed() && Online.titles() && Ollama.available() && (fg != null || !titles.isEmpty())) {
            line = Ask.look(set, fg, titles);
            if (line != null) path = "titles";
        }
        if (line == null) {
            String w = fg != null ? fg : titles.isEmpty() ? null : titles.get(0);
            if (w != null && w.length() > 26) w = w.substring(0, 26) + "…";
            path = "template";
            Online.hide(w);
            line = LineLibrary.pick(set, w != null ? "reply.look.window" : secret ? "reply.look.secret" : "reply.look.empty");
            if (line != null) answer(sp, in, w == null ? line : Lang.fill(set, line, w), Lang.recorded(set, line), true);
        } else answer(sp, in, line, line, true);
        lastLookPath = (secret ? "secret+" : "") + path;
    }

    /** An answer is there and waits for its voice (for the talk box). */
    static volatile boolean voicing = false;

    /**
     * An answer to the user. Its voice is made first (about two seconds, more if the voice has to be started); then the words in the talk box, the caption and the voice come together.
     * Only when there can be no voice, or something new was asked while it was being started, the words come alone.
     * Whoever is talking finishes the sentence. {@code recorded}: see say; {@code more}: that also goes for herself (「讓我看看……」).
     */
    static void answer(final Mascot m, Intent in, final String line, final String recorded, final boolean more) {
        final String set = base(m.getImageSet());
        in.reply = line; in.replier = set;
        in.then = show -> {
            voicing = true;
            Ask.translated(set, line, true);
            // With a recording there is no need to wait for the voice to be started. It can take half a minute when the PC has a lot to do; but not when something new was asked meanwhile.
            boolean voice = LiveVoice.prepare(set, line, true, recorded.equals(line) ? 45000 : 0, 20000, () -> in.at == 0 || askedAt == in.at);
            in.silent = !voice && recorded.equals(line);
            long end = System.currentTimeMillis() + 5000;
            while (talking(more ? null : m) && System.currentTimeMillis() < end) try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            Mascot who = left(m) ? Clones.original(set) : m;            // a clone that has disappeared meanwhile: the real one answers
            voicing = false;
            show.run();
            if (who != null) say(who, line, recorded, true);
        };
    }

    /** At least 4 letters / CJK characters (the small model sometimes answers only "……"). */
    static boolean meaningful(String s) {
        if (s == null) return false;
        int n = 0;
        for (char c : s.toCharArray()) if (Character.isLetterOrDigit(c)) n++;
        return n >= 4;
    }

    private static final Map<String, Deque<String[]>> chatHistory = new java.util.HashMap<String, Deque<String[]>>();
    static Deque<String[]> history(String set) {
        synchronized (chatHistory) {
            Deque<String[]> d = chatHistory.get(set);
            if (d == null) { d = new ArrayDeque<String[]>(); chatHistory.put(set, d); }
            return d;
        }
    }

    static List<Mascot> targets(String who) {
        List<Mascot> out = new ArrayList<Mascot>();
        for (Mascot m : mascots()) if ("all".equals(who) || who == null || who.equals(base(m.getImageSet()))) out.add(m);
        return out;
    }

    public static void execute(Intent in, boolean llm) {
        List<Mascot> ts = targets(in.who);
        if (ts.isEmpty()) ts = mascots();
        if (ts.isEmpty()) return;
        for (Mascot m : ts) { Life l = life(m); touch(l); l.affinity = Math.min(100, l.affinity + 0.5); l.cooldownUntil = 0; }
        Mascot speaker = ts.get(0);
        for (Mascot m : ts) if ("Neuron".equals(base(m.getImageSet()))) { speaker = m; break; }
        final boolean sum = Ask.sum(in.text) && !"Tuteling".equals(base(speaker.getImageSet()));
        String t = sum ? "chat" : in.type; if (in.text != null && !in.text.isEmpty()) Diary.count("talk");
        if (t.equals("remind")) { Reminders.command(in, speaker); return; }
        if (t.equals("focus")) { Focus.command(in, speaker); return; }
        if (t.equals("headhop")) { HeadSeat.command(in.who, null); return; }
        if (t.equals("rps")) { Rps.command(in, speaker); return; }
        if (t.equals("lonely")) { Lonely.command(in, speaker); return; }
        if (t.equals("photo")) { Photo.take(speaker); return; }
        if (t.equals("newyear")) { NewYear.command(in.text, speaker); return; }
        if (t.equals("snap")) { Snap.open(speaker); return; }
        if (t.equals("diary")) { Diary.command(in, speaker); return; }
        if (t.equals("replay")) { Replay.command(speaker); return; }
        if (t.equals("bank")) { Bank.command(in, speaker); return; }
        if (t.equals("wear")) { Wear.command(in, speaker); return; }
        if (t.equals("bed")) { Bed.command(speaker); return; }
        if (t.equals("hide")) { Hide.start(speaker, in.who == null || "all".equals(in.who)); return; }
        if (t.equals("party")) { Party.begin(speaker); return; }
        if (t.equals("prop")) { Props.command(in, speaker, in.who == null ? java.util.Collections.singletonList(speaker) : ts); return; }
        if (t.equals("cookie")) { Cookie.command(in, speaker, in.who == null ? java.util.Collections.singletonList(speaker) : ts); return; }
        if (t.equals("memo")) { Memory.command(in, speaker); return; }
        if (t.equals("sing")) { singCommand(in, speaker); return; }
        if (t.equals("unsing")) { boolean was = Songs.on(); Songs.stop(); sayCategory(speaker, was ? "song.stopped" : "reply.unknown", true); return; }
        if (t.equals("quiet") || t.equals("talk")) Songs.stop();
        if (Songs.on() && !t.equals("quiet") && !t.equals("unquiet") && !t.equals("look") && !t.equals("doing") && !t.equals("chat") && !t.equals("unknown")) {
            if (t.equals("dance") && ts.size() > 1) { ts = new ArrayList<Mascot>(ts); ts.removeIf(Songs::sings); if (ts.isEmpty()) return; }
            else for (Mascot m : ts) Songs.leave(m);                   // told to do something else
        }
        if (t.equals("quiet")) {
            sayCategory(speaker, "reply.quiet", true);
            setQuiet(in.minutes > 0 ? in.minutes : NeuroCfg.i("QuietDefaultMinutes"));
            for (Mascot m : ts) if (m != speaker) shutUp(m);
            return;
        }
        if (t.equals("unquiet")) { setQuiet(0); if (Focus.on()) { Focus.stop(speaker); return; } sayCategory(speaker, "reply.unquiet", true); return; }
        if (t.equals("talk")) {                                        // 「你們兩個聊聊天」
            String[] w = NeuroCfg.on("DesktopPeek") ? Desktop.inFront() : null;
            setQuiet(0);
            if (!talk(w == null ? null : LineLibrary.topic(w[0], w[1]), false, true)) sayCategory(speaker, "reply.chat", true);
            return;
        }
        if (t.equals("look")) {
            Mascot looker = speaker;
            if ("Tuteling".equals(base(looker.getImageSet())) && "all".equals(in.who))
                for (Mascot m : mascots()) if (!"Tuteling".equals(base(m.getImageSet()))) { looker = m; break; }
            look(looker, in);
            return;
        }
        if (t.equals("doing")) {                                       // the small model would make something up, mostly what the user does
            final Mascot one = speaker, two = "all".equals(in.who) && Intent.ALL.matcher(in.text).find() ? other(speaker) : null;
            if (!sayCategory(one, "doing." + state(one), true)) sayCategory(one, "reply.unknown", true);
            if (two != null) afterSpeaking(one, 900, () -> inTurn(two, 8, () -> sayCategory(two, "doing." + state(two), true)));
            return;
        }
        String written = null;                                         // without a model: what is written for just this question
        if (sum) { Deque<String[]> h = history(base(speaker.getImageSet())); synchronized (h) { written = Ask.twentyOne(speaker.getImageSet(), new ArrayList<String[]>(h)); } }
        else if (!llm && (t.equals("chat") || t.equals("unknown")) && in.text != null && !"Tuteling".equals(base(speaker.getImageSet()))) {
            String set = base(speaker.getImageSet());
            List<String[]> past;
            Deque<String[]> h = history(set);
            synchronized (h) { past = new ArrayList<String[]>(h); }
            written = Ask.known(set, past, in.text);
        }
        if (t.equals("chat") || written != null) {
            String line = written;
            String set = base(speaker.getImageSet());
            if (llm && written == null && !"Tuteling".equals(set)) {
                List<String[]> past;
                Deque<String[]> h = history(set);
                synchronized (h) { past = new ArrayList<String[]>(h); }
                line = Ask.chat(set, past, in.text);
            }
            if (line != null) {
                Deque<String[]> h = history(set);
                synchronized (h) { h.addLast(new String[]{in.text, line}); while (h.size() > 12) h.pollFirst(); }
            }
            if (line != null) answer(speaker, in, line, line, false); else sayCategory(speaker, "reply.chat", true);
            return;
        }
        if (t.equals("clone") || t.equals("unclone")) { cloneCommand(t.equals("clone"), ts, speaker); return; }
        boolean anyDid = false;
        for (Mascot m : ts) {
            String set = base(m.getImageSet());
            boolean did = false;
            if (t.equals("come")) did = go(m, "ChaseMouse");
            else if (t.equals("sit")) did = go(m, "SitDown", "StandUp");
            else if (t.equals("sleep")) did = go(m, "LieDown", "SitDown");
            else if (t.equals("dance")) did = dance(m);
            else if (t.equals("transform")) did = actNow(m, "TransformIntoWeuron");
            else if (t.equals("untransform")) did = actNow(m, "TransformIntoNeuro");
            else if (t.equals("throw")) did = set.equals("Tuteling") ? actNow(m, "AskToBeThrown") : actNow(m, "ThrowTutel");
            else if (t.equals("hug")) did = actNow(m, "HugEvil") || actNow(m, "HugNeuro") || actNow(m, "AskForHugs");
            else if (t.equals("play")) {
                String p = in.partner;
                if (set.equals("Tuteling")) did = actNow(m, "AskToBeThrown");
                else if ("Tuteling".equals(p)) did = actNow(m, "ThrowTutel");
                else if ("Eviling".equals(p) || "Neuron".equals(p) || p == null) {
                    did = set.equals("Neuron") ? (rnd.nextBoolean() ? actNow(m, "HugEvil") || actNow(m, "HurlEvil") : actNow(m, "HurlEvil") || actNow(m, "HugEvil"))
                        : (actNow(m, "HugNeuro") || actNow(m, "AskForHugs"));
                    if (!did && p == null) did = actNow(m, "ThrowTutel");
                }
                if (!did) did = go(m, "ChaseMouse");
            }
            anyDid |= did;
            if (in.who.equals("all") && (t.equals("play") || t.equals("hug") || t.equals("throw")) && did) break;
        }
        String cat = "reply." + (t.equals("untransform") ? "unquiet" : t);
        if (!sayCategory(speaker, cat, true)) sayCategory(speaker, "reply.unknown", true);
    }
}
