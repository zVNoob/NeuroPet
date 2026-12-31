package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.action.Ride;
import com.group_finity.mascot.action.Sing;
import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.WString;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.Point;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * They sing songs from the "songs" folder while whoever sings stands at the microphone (action/Sing).
 * <p>
 * A song is called 「who - title.mp3」 (who: Neuro, Evil, Neuro & Evil, Evil & Vedal ...; without it everybody may sing it). Beside it there can be a 「.sing」 with its
 * beats, the loud parts and how far the mouth is open (tools_src/songs/score.py); without one she sings to an even beat.
 */
public final class Songs {
    private static final Logger log = Logger.getLogger(Songs.class.getName());
    private Songs() {}

    static File dir = new File("./songs");

    // ------------------------------------------------------------ the songs

    static final class Song {
        File file; String title = "", with = null;
        /** Who sings it, in this order; empty: anybody. */
        final List<String> who = new ArrayList<String>();
        private double[] beats;
        /** One letter for every beat: a quiet, b loud, u and d the way from one to the other; and the beat its figure has begun at. */
        private char[] kind; private int[] since;
        private String mouth = "", neuro = "", evil = "", him = "";
        private boolean read; private long stamp; private volatile boolean tried;
        private File sing() { String n = file.getPath(); return new File(n.substring(0, n.lastIndexOf('.')) + ".sing"); }
        /** Reads it again when the menu has looked at it before it was listened to. */
        synchronized void fresh() { if (read && sing().lastModified() != stamp) { read = false; beats = null; mouth = neuro = evil = him = ""; seconds = full = lead = 0; inst = false; } read(); }
        /** How long it is (Windows is wrong about some files); 0: not known. */
        private double seconds = 0;
        /** The official instrumental (vedal.ai/instrumentals) lies there: how long the full song is, and how much later it begins here. Else 0. */
        private double full = 0, lead = 0; private boolean inst;
        boolean inst() { read(); return inst; }
        double full() { read(); return full > 0 ? full : seconds; }
        double lead() { read(); return lead; }

        /** For the menu: 「NEVER（Neuro & Evil）」. */
        String shown() { return title + (who.size() > 1 || with != null ? "（" + names() + "）" : ""); }
        String names() { List<String> n = new ArrayList<String>(); for (String w : who) n.add(NeuroUi.nice(w)); if (with != null) n.add(with); return String.join(" & ", n); }
        boolean by(String set) { return who.isEmpty() ? !"Tuteling".equals(set) : who.contains(set); }

        boolean scored() { String n = file.getPath(); File f = new File(n.substring(0, n.lastIndexOf('.')) + ".sing"); return f.isFile() && !Score.old(f) && !strange(f); }
        /** Made for the instrumental, but another file lies there under its name. */
        private boolean strange(File f) { try { for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) if (l.startsWith("inst=")) return !l.substring(5).trim().equals("" + file.length()); } catch (Exception e) { } return false; }
        synchronized void read() {
            if (read) return;
            read = true; stamp = sing().lastModified();
            String big = "";
            try {
                String n = file.getPath();
                File f = new File(n.substring(0, n.lastIndexOf('.')) + ".sing");
                if (f.isFile()) for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (l.startsWith("beats=")) { String[] p = l.substring(6).trim().split("\\s+"); double[] b = new double[p.length]; for (int i = 0; i < b.length; i++) b[i] = Double.parseDouble(p[i]); if (b.length > 3) beats = b; }
                    else if (l.startsWith("inst=")) inst = l.substring(5).trim().equals("" + file.length());
                    else if (l.startsWith("full=")) full = Double.parseDouble(l.substring(5).trim());
                    else if (l.startsWith("lead=")) lead = Double.parseDouble(l.substring(5).trim());
                    else if (l.startsWith("seconds=")) seconds = Double.parseDouble(l.substring(8).trim());
                    else if (l.startsWith("big=")) big = l.substring(4).trim();
                    else if (l.startsWith("mouth=")) mouth = l.substring(6).trim();
                    else if (l.startsWith("him=")) him = l.substring(4).trim();
                    else if (l.startsWith("neuro=")) neuro = l.substring(6).trim();
                    else if (l.startsWith("evil=")) evil = l.substring(5).trim();
                }
            } catch (Throwable t) { log.log(Level.WARNING, "song " + file, t); beats = null; mouth = neuro = evil = him = ""; }
            if (beats == null) { beats = new double[2400]; for (int i = 0; i < beats.length; i++) beats[i] = i * 0.55; }
            kind = new char[beats.length]; since = new int[beats.length];
            char k = 'a'; int from = 0;
            for (int b = 0; b < kind.length; b++) {
                if (k == 'u' || k == 'd') { k = k == 'u' ? 'b' : 'a'; from = b; }
                else if ((b - from) % 2 == 0) {
                    int i = (b + 1) / 2;
                    boolean want = b < kind.length - 5 && i < big.length() && big.charAt(i) == '1';                     // it ends quietly
                    if (want != (k == 'b')) { k = want ? 'u' : 'd'; from = b; }
                }
                kind[b] = k; since[b] = from;
            }
        }

        /** Which beat is it so many seconds after the beginning? With parts; also before the beginning and after the end. */
        double beat(double t) {
            int n = beats.length;
            if (t <= beats[0]) return (t - beats[0]) / (beats[1] - beats[0]);
            if (t >= beats[n - 1]) return n - 1 + (t - beats[n - 1]) / (beats[n - 1] - beats[n - 2]);
            int i = Arrays.binarySearch(beats, t);
            if (i < 0) i = -i - 2;
            i = Math.max(0, Math.min(n - 2, i));
            return i + (t - beats[i]) / Math.max(1e-3, beats[i + 1] - beats[i]);
        }
        double length(double t) { double b = beat(t); int i = Math.max(0, Math.min(beats.length - 2, (int) b)); return beats[i + 1] - beats[i]; }
        char kind(int b) { return b < 0 || b >= kind.length ? 'a' : kind[b]; }
        /** How many beats this figure is old at beat b. */
        int age(int b) { return b < 0 ? ((b % 2) + 2) % 2 : b >= since.length ? b - since[since.length - 1] : b - since[b]; }

        /** In seconds, 0: not known. */
        double length() { read(); return seconds; }

        /** Does the turtle sing in it, too (as Vedal)? */
        boolean turtle() { return with != null && with.toLowerCase(Locale.ROOT).matches(".*(?:vedal|tutel|turtle).*"); }
        /** The same for his part. */
        int his(double t) { int i = (int) Math.floor(t * 25); return i < 0 || i >= him.length() ? 0 : him.charAt(i) - '0'; }
        /** How far the mouth is open: 0 shut, 1 a little, 2 wide. In a song of both of them everybody has a line of her own; null for the set: whoever sings. */
        int mouth(String set, double t) {
            int i = (int) Math.floor(t * 25);
            if (i < 0) return 0;
            if (mouth.isEmpty()) return "0121120210122100".charAt(i / 3 % 16) - '0';                                  // nothing is known about it
            String m = who.size() < 2 || neuro.isEmpty() || evil.isEmpty() ? mouth : "Neuron".equals(set) ? neuro : "Eviling".equals(set) ? evil : mouth;
            return i >= m.length() ? 0 : m.charAt(i) - '0';
        }
    }

    private static List<Song> list = Collections.emptyList();
    private static String seen = "";

    /** All songs, by title. New files are found at once. */
    static synchronized List<Song> all() {
        File[] f = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|wma|wav|m4a)"));
        if (f == null) f = new File[0];
        StringBuilder now = new StringBuilder();
        for (File x : f) now.append(x.getName()).append('|').append(x.length()).append('\n');
        if (now.toString().equals(seen)) return list;
        seen = now.toString();
        List<Song> l = new ArrayList<Song>();
        for (File x : f) l.add(named(x));
        l.sort((a, b) -> a.title.compareToIgnoreCase(b.title));
        return list = l;
    }

    static Song named(File f) {
        Song s = new Song();
        s.file = f;
        String n = f.getName();
        n = n.substring(0, n.lastIndexOf('.'));
        int i = n.indexOf(" - ");
        s.title = n.trim();
        if (i > 0) {
            boolean known = false;
            String with = null;
            for (String p : n.substring(0, i).split("\\s*(?:&|,|\\+| and )\\s*")) {
                String q = p.trim().toLowerCase(Locale.ROOT);
                String set = q.matches("neuro([- ]?sama)?|neuron") ? "Neuron" : q.matches("evil( neuro)?|eviling") ? "Eviling" : null;
                if (set != null) { known = true; if (!s.who.contains(set)) s.who.add(set); } else if (!p.trim().isEmpty()) with = with == null ? p.trim() : with + " & " + p.trim();
            }
            if (known) { s.title = n.substring(i + 3).trim(); s.with = with; }
        }
        return s;
    }

    private static String plain(String s) { return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim(); }

    private static final String BEFORE = "唱|播放?|放|點播?|來(?:一)?首|聽|\\bsing(?:ing)?|\\bplay|\\bput on|\\bperform", AFTER = "歌|うた|流し|かけ|聴|聞|불러|부르|틀어|들려|노래";
    /** 「唱 Closer」, 「sing me LIFE please」, 「Closerを歌って」: which of the songs is wished for? Null: none by name. The word for singing must be close by: their titles are everyday words. */
    static Song wished(String text) {
        String s = " " + plain(text) + " ";
        Song best = null; int most = 0;
        for (Song x : all()) {
            String t = plain(x.title.replaceAll("\\s*\\((?:Vocals|\\d+)\\)$", ""));
            if (t.isEmpty()) continue;
            Matcher m = Pattern.compile("(?<![a-z0-9])" + Pattern.quote(t) + "(?![a-z0-9])").matcher(s);
            while (m.find()) {
                String b = s.substring(0, m.start()), a = s.substring(m.end());
                boolean ok = Pattern.compile("(?:" + BEFORE + ")[^。！？]{0,14}$").matcher(b).find() && a.trim().length() <= 12 || Pattern.compile("^.{0,4}(?:" + AFTER + ")").matcher(a).find();
                if (ok && (best == null || t.length() > most || t.length() == most && best.inst() && !x.inst())) { best = x; most = t.length(); }
            }
        }
        return best;
    }

    // ------------------------------------------------------------ playing them

    /** What plays the sound. All of it is called by one thread only. */
    interface Player {
        boolean open(File f);
        double length();
        /** Seconds; -1: it is not there any more. */
        double position();
        void play();
        /** It has come to its end by itself. */
        boolean ended();
        void pause();
        /** 0..1 */
        void volume(double v);
        void close();
    }
    /** Test hook: replaces Windows. */
    static volatile java.util.function.Supplier<Player> mock = null;
    private static boolean dependencyDialogOpen;

    static boolean playbackAvailable() {
        if (!Platform.isLinux() || mock != null) return true;
        try {
            LinuxSongDecoder.require();
            return true;
        } catch (IOException e) {
            log.log(Level.FINE, "The Linux song decoder is unavailable", e);
            if (!java.awt.GraphicsEnvironment.isHeadless()) SwingUtilities.invokeLater(() -> {
                if (dependencyDialogOpen) return;
                dependencyDialogOpen = true;
                try {
                    JOptionPane.showMessageDialog(null,
                            Lang.t("Linux 上的歌唱功能需要 FFmpeg 5–8 共用程式庫。請安裝發行版的 libavfilter 和 libavutil 執行階段套件，再試一次。"),
                            Lang.t("歌唱功能需要 FFmpeg"), JOptionPane.ERROR_MESSAGE);
                } finally { dependencyDialogOpen = false; }
            });
            return false;
        }
    }

    /** The player that belongs to Windows (MCI). */
    static final class Windows implements Player {
        interface Mm extends StdCallLibrary { int mciSendStringW(WString command, char[] answer, int length, com.sun.jna.Pointer window); }
        interface Files32 extends StdCallLibrary { int GetShortPathNameW(WString path, char[] answer, int length); }
        private static Mm mm; private static Files32 files;
        private static int count = 0;
        private final String name = "neurosong" + ++count;
        private boolean open, paused;
        private File copy;

        private String ask(String c) {
            char[] b = new char[256];
            int e = mm.mciSendStringW(new WString(c), b, b.length, null);
            if (e != 0) { log.fine("mci " + e + ": " + c); return null; }
            return Native.toString(b);
        }
        /** It refuses songs with words or a big picture inside, names it cannot read, and whatever is not really an mp3: those are played from a copy, as they are but without what is around the sound, else as plain sound. */
        @Override public boolean open(File f) {
            if (mm == null) mm = Native.load("winmm", Mm.class);
            if (direct(f)) return true;
            for (int way = 0; way < 2 && f.isFile(); way++) {
                try {
                    copy = new File(copies(), name + "-" + Long.toString(System.nanoTime(), 36) + (way == 0 ? ".mp3" : ".wav"));
                    copy.deleteOnExit();
                    if (way == 0) bare(f, copy); else if (!flac(f)) Score.plain(f, copy); else { File g = new File(copy.getPath() + ".flac"); try { bare(f, g); Score.plain(g, copy); } finally { g.delete(); } }
                    if (direct(copy)) { log.info("played from a copy: " + f.getName()); return true; }
                } catch (Throwable t) { log.log(Level.INFO, "copy of " + f.getName(), t); }
                copy.delete();
            }
            return false;
        }
        /** Windows reads it only under its own name. */
        private static boolean flac(File f) throws IOException { try (java.io.InputStream in = Files.newInputStream(f.toPath())) { return in.read() == 'f' && in.read() == 'L' && in.read() == 'a' && in.read() == 'C'; } }
        private static File place;
        /** Where the copies are; what a pet that was cut off has left there goes away. */
        private static synchronized File copies() throws IOException {
            if (place == null) {
                File d = new File(System.getProperty("java.io.tmpdir"), "NeuroPet");
                if (!d.isDirectory() && !d.mkdirs()) throw new IOException("no folder " + d);
                File[] old = d.listFiles((x, n) -> n.matches("neurosong\\d+-\\w+\\.(mp3|wav)(\\.flac)?"));
                if (old != null) for (File x : old) x.delete();
                place = d;
            }
            return place;
        }
        /** The song without the tags in front of it (ID3v2): they are not needed to play it. */
        static void bare(File f, File to) throws IOException {
            try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r"); java.io.OutputStream out = new java.io.BufferedOutputStream(Files.newOutputStream(to.toPath()))) {
                long at = 0;
                byte[] h = new byte[10];
                while (at + 10 < in.length()) {
                    in.seek(at); in.readFully(h);
                    if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') break;
                    at += 10 + ((h[6] & 127) << 21 | (h[7] & 127) << 14 | (h[8] & 127) << 7 | h[9] & 127) + ((h[5] & 16) != 0 ? 10 : 0);
                }
                if (at >= in.length()) at = 0;
                in.seek(at);
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            }
        }
        private boolean direct(File f) {
            String p = f.getAbsoluteFile().toPath().normalize().toString();
            if (p.length() > 120 || !StandardCharsets.US_ASCII.newEncoder().canEncode(p)) {                              // it does not like long names
                if (files == null) files = Native.load("kernel32", Files32.class);
                char[] b = new char[1024];
                int n = files.GetShortPathNameW(new WString(p), b, b.length);
                if (n > 0 && n < b.length) p = Native.toString(b);
            }
            open = ask("open \"" + p + "\" type mpegvideo alias " + name) != null;
            if (open) ask("set " + name + " time format milliseconds");
            return open;
        }
        private double number(String c) { String s = open ? ask(c) : null; try { return s == null ? -1 : Double.parseDouble(s.trim()) / 1000; } catch (NumberFormatException e) { return -1; } }
        @Override public double length() { return number("status " + name + " length"); }
        @Override public double position() { return number("status " + name + " position"); }
        @Override public boolean ended() { String m = ask("status " + name + " mode"); return m == null || m.trim().equalsIgnoreCase("stopped"); }
        @Override public void play() { ask((paused ? "resume " : "play ") + name); paused = false; }
        @Override public void pause() { ask("pause " + name); paused = true; }
        @Override public void volume(double v) { ask("setaudio " + name + " volume to " + Math.max(0, Math.min(1000, Math.round(v * 1000)))); }
        @Override public void close() { if (open) ask("close " + name); open = false; if (copy != null) { copy.delete(); copy = null; } }
    }

    // ------------------------------------------------------------ the song that is sung

    /** Who has left the microphone and is not back after so long does not want to any more. */
    static long PATIENCE_MS = 20000;
    private static final Random rnd = new Random();
    private static volatile Show now = null;
    /** The last one that was asked for: it may still be getting ready. */
    private static volatile Show newest = null;
    private static final Deque<String> lately = new ArrayDeque<String>();
    /** Test hook: every step of it ("start", "pause", "resume", "end", "stop"). */
    static volatile java.util.function.Consumer<String> told = null;

    private static final class Show {
        final Song song; final List<Mascot> cast; volatile double add = 0;
        volatile boolean stop, over, running, begun, through, broken;
        /** The turtle on her head, or null. */
        volatile Mascot rider;
        /** When the turtle last had nobody to sit on: then it did not go of its own accord. */
        volatile long slip;
        /** The words of the song over her head; the line that is there now (-1: none). */
        Mascot speaker; Lyrics lyrics; boolean looked; int seen; Bubble words, behind; int line = -1, back = -1, top = Integer.MAX_VALUE, topX = Integer.MIN_VALUE;
        /** Who listens, and where. */
        final java.util.Map<Mascot, Point> seats = new java.util.HashMap<Mascot, Point>();
        /** The place in the song at that moment (nanoTime). */
        volatile double at = 0; volatile long when = System.nanoTime();
        Thread thread;
        Show(Song s, List<Mascot> cast) { song = s; this.cast = new java.util.concurrent.CopyOnWriteArrayList<Mascot>(cast); }
        double place() { double p; long w; synchronized (this) { p = at; w = when; } return running ? p + Math.min(0.5, (System.nanoTime() - w) / 1e9) : p; }
        synchronized void place(double p) { at = p; when = System.nanoTime(); }
    }

    /** Is a song being sung, or about to begin? */
    public static boolean on() { Show s = now; return s != null && !s.over; }
    static boolean sounding() { Show s = now; return s != null && !s.over && s.running; }
    static String title() { Show s = now; return s == null ? null : s.song.title; }
    static Song current() { Show s = now; return s == null || s.over ? null : s.song; }
    static double seconds() { Show s = now; return s == null ? -1 : s.place(); }
    /** Does she sing in it? */
    /** The turtle sits on her head while they sing. */
    static boolean carries(Mascot m) { Show s = now; return s != null && !s.over && !s.stop && s.rider != null && !s.cast.isEmpty() && s.cast.get(0) == m; }
    public static boolean sings(Mascot m) { Show s = now; return s != null && !s.over && !s.stop && (s.cast.contains(m) || s.rider == m); }
    /** The beat they dance to, while there is a song (see Music). Not a number: there is none. */
    static double beats(double later) { Show s = now; return s == null || s.over || !s.begun ? Double.NaN : s.add + s.song.beat(s.place() + later); }
    static double length() { Show s = now; return s == null ? 0.5 : s.song.length(s.place()); }

    /** What she looks like at this moment (see action/Sing). */
    public static final class Look { public char kind; public double beat; public int mouth; public boolean moving; }
    private static double taken; private static long takenAt; private static Show takenOf;
    /** The place in the song, the same for all of them in one step of the engine: they move as one. */
    private static synchronized double moment(Show s) { long n = System.nanoTime(); if (takenOf != s || n - takenAt > 15000000L) { taken = s.place(); takenAt = n; takenOf = s; } return taken; }

    /** On whose head does the turtle sit? Null: she does not stand at the microphone. */
    public static Mascot mount(Mascot turtle) { Show s = now; if (s == null || s.over || s.stop || s.rider != turtle || s.cast.isEmpty()) return null; Mascot m = s.cast.get(0); if (at(m)) return m; s.slip = System.currentTimeMillis(); return null; }
    public static double scaling() { try { return Double.parseDouble(com.group_finity.mascot.Main.getInstance().getProperties().getProperty("Scaling", "1.0")); } catch (Exception e) { return 1; } }

    interface Order extends StdCallLibrary { boolean SetWindowPos(com.sun.jna.Pointer w, com.sun.jna.Pointer after, int x, int y, int cx, int cy, int flags); com.sun.jna.Pointer GetWindow(com.sun.jna.Pointer w, int which); }
    private static Order order;
    /** How far is the mouth of this one open? Whoever stands there without the other one sings all of it. */
    private static int open(Show s, Mascot m, double t) { return s.rider == m ? s.song.his(t) : s.song.mouth(s.cast.size() < 2 ? null : Brain.base(m.getImageSet()), t); }
    // for the lights and for who listens
    static List<Mascot> lit() { Show s = now; List<Mascot> l = new ArrayList<Mascot>(); if (s != null && !s.over && !s.stop) for (Mascot m : s.cast) if (at(m)) l.add(m); return l; }
    static double beat() { Show s = now; return s == null ? 0 : s.song.beat(moment(s) + 0.05); }
    static boolean moves() { Show s = now; return s != null && s.running; }
    public static boolean loud() { Show s = now; return s != null && s.song.kind((int) Math.floor(s.song.beat(moment(s)))) == 'b'; }
    /** Is it her turn (or does everybody sing)? For the lights: a rest between two lines does not count. */
    static boolean sounds(Mascot m) { Show s = now; if (s == null) return false; double t = moment(s); for (double d = -0.6; d < 1; d += 0.12) if (open(s, m, t + d) > 0) return true; return s.cast.size() < 2 && !s.song.turtle(); }
    /** Where this one shall sit and listen: beside those who sing, everybody in another place. Null: there is nothing to listen to. */
    public static Point seat(Mascot m) {
        Show s = now;
        if (s == null || s.over || s.stop || s.cast.isEmpty() || s.cast.contains(m) || s.rider == m || !NeuroCfg.on("SongListen")) return null;
        synchronized (s.seats) {
            Point p = s.seats.get(m);
            if (p != null) return p;
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, y = 0;
            for (Mascot c : s.cast) { Point a = c.getAnchor(); if (!at(c)) continue; lo = Math.min(lo, a.x); hi = Math.max(hi, a.x); y = a.y; }
            if (hi < lo) return null;
            com.group_finity.mascot.environment.Area w = m.getEnvironment().getWorkArea();
            double best = 1e9; int step = (int) (128 * scaling()), from = m.getAnchor().x;
            for (int k = 1; k < 7; k++) for (int side = -1; side < 2; side += 2) {
                int x = side < 0 ? lo - step * k : hi + step * k;
                if (x < w.getLeft() + 70 * Math.max(1, scaling()) || x > w.getRight() - 70 * Math.max(1, scaling())) continue;
                boolean free = true;
                for (Point o : s.seats.values()) free &= Math.abs(o.x - x) > step / 2;
                double d = Math.abs(from - x) + 420 * (k - 1);
                if (free && d < best) { best = d; p = new Point(x, y); }
            }
            if (p != null) s.seats.put(m, p);
            return p;
        }
    }
    /** The middle of those who sing: there one looks. */
    public static int stage() { Show s = now; int n = 0, x = 0; if (s != null) for (Mascot m : s.cast) { x += m.getAnchor().x; n++; } return n == 0 ? 0 : x / n; }
    static void behind(com.sun.jna.Pointer w, Mascot m) {
        try { if (order == null) order = Native.load("user32", Order.class); java.awt.Component c = m.getWindow().asComponent(); if (c.isDisplayable()) order.SetWindowPos(w, Native.getComponentPointer(c), 0, 0, 0, 0, 0x4213); } catch (Throwable t) { log.log(Level.FINE, "order", t); }
    }

    /** Its window right before hers. ("Topmost" does nothing to one that is topmost already, and a click on her brings hers to the front.) */
    static void before(final Mascot m, final Mascot her) {
        try {
            if (order == null) order = Native.load("user32", Order.class);
            java.awt.Component c = m.getWindow().asComponent(), h = her.getWindow().asComponent();
            if (!c.isDisplayable() || !h.isDisplayable()) return;
            com.sun.jna.Pointer w = Native.getComponentPointer(c), hers = Native.getComponentPointer(h);
            if (above(order, w, hers)) return;
            order.SetWindowPos(w, order.GetWindow(hers, 3), 0, 0, 0, 0, 0x4213);                          // behind the one before hers (none: the first of all); not moved, not resized, not activated, later
        } catch (Throwable t) { log.log(Level.FINE, "order", t); }
    }
    static boolean above(Order o, com.sun.jna.Pointer w, com.sun.jna.Pointer than) {
        int n = 0;
        for (com.sun.jna.Pointer p = o.GetWindow(than, 3); p != null && n++ < 500; p = o.GetWindow(p, 3)) if (p.equals(w)) return true;
        return false;
    }

    /** Null: she does not sing (any more). A picture that is chosen now is seen a step later. */
    public static Look look(Mascot m) {
        Show s = now;
        if (s == null || s.over || s.stop || !s.cast.contains(m) && s.rider != m) return null;
        Look l = new Look();
        double t = moment(s) + 0.07, b = s.song.beat(t);
        int i = (int) Math.floor(b);
        l.moving = s.running;
        l.kind = s.song.kind(i);
        l.beat = s.song.age(i) + b - i;
        if (!NeuroCfg.on("SongSway")) { l.kind = 'a'; l.beat = 0; }                                  // stands still, only the mouth moves
        l.mouth = !s.running ? 0 : open(s, m, t);
        return l;
    }

    /** Those who can sing it and are here, one of each. */
    private static List<Mascot> cast(Song s, Mascot asked) {
        List<Mascot> out = new ArrayList<Mascot>();
        if (s.who.isEmpty()) {
            Mascot m = asked != null && !"Tuteling".equals(Brain.base(asked.getImageSet())) ? asked : null;
            for (String w : rnd.nextBoolean() ? new String[]{"Neuron", "Eviling"} : new String[]{"Eviling", "Neuron"}) if (m == null) m = Brain.first(w);
            if (m != null) out.add(m);
        } else for (String w : s.who) {
            Mascot m = asked != null && w.equals(Brain.base(asked.getImageSet())) ? asked : Brain.first(w);
            if (m != null) out.add(m);
        }
        return out;
    }

    /** Is one of those who sing it here? */
    static boolean any(Song s) { return !cast(s, null).isEmpty(); }

    /** Any song she can sing (null: any of them), not one of the last ones. */
    static Song any(String set) {
        List<Song> l = new ArrayList<Song>();
        for (Song s : all()) if ((set == null || s.by(set)) && !cast(s, null).isEmpty()) l.add(s);
        if (l.isEmpty()) return null;
        synchronized (lately) { for (String t : lately) if (l.size() > 1) l.removeIf(s -> s.title.equals(t) && l.size() > 1); }
        return l.get(rnd.nextInt(l.size()));
    }

    /** They sing it. {@code asked}: who was asked to (null: nobody in particular). False: none of those who sing it is here. */
    static synchronized boolean sing(Song s, Mascot asked) {
        if (s == null) return false;
        List<Mascot> cast = cast(s, asked);
        if (cast.isEmpty() || !playbackAvailable()) return false;
        if (Hush.muted()) Hush.mute(false);                                                        // who asks for a song wants to hear it
        final Show before = now, show = new Show(s, cast);
        if (s.turtle() && NeuroCfg.on("SongRide")) show.rider = asked != null && "Tuteling".equals(Brain.base(asked.getImageSet())) ? asked : Brain.first("Tuteling");
        newest = show;
        HeadSeat.stop();
        if (before != null) before.stop = true;
        synchronized (lately) { lately.remove(s.title); lately.addLast(s.title); while (lately.size() > 6) lately.removeFirst(); }
        show.thread = new Thread(() -> {
            try {
                if (!s.tried && !s.scored() && s.file.length() > 100000) { s.tried = true; Score.write(s.file, 0, s.turtle()); }      // one the user has put there: it is listened through once, a second or two
                s.fresh();
                Karaoke.seek(s.file, s.full());
                if (before != null) before.thread.join(3000);
                if (show.stop || newest != show) return;                                                                // another one was asked for meanwhile
                now = show; Diary.count("song");
                Encore.close();
                run(show);
            } catch (Throwable t) { log.log(Level.WARNING, "song", t); }
            finally { end(show); Favourites.sung(s, show.through ? 1 : !show.begun || !s.scored() ? 0 : show.place() / Math.max(1, s.length())); Show n = newest; if (n == show) Playlist.over(show.through || show.broken, show.broken); if (show.begun && (n == show || !n.song.file.equals(s.file))) Karaoke.over(s.file); }
        }, "NeuroSongs");
        show.thread.setDaemon(true);
        show.thread.start();
        return true;
    }

    /** Enough: the ones that would follow are not sung either. */
    public static void stop() { Playlist.pause(); cut(); }
    /** This one is over, because another one is asked for. */
    static void cut() { Show s = now, n = newest; if (s != null) s.stop = true; if (n != null) n.stop = true; }
    /** She shall do something else now. */
    static void leave(Mascot m) { Show s = now; if (s != null && s.rider == m) s.rider = null; if (s != null && s.cast.contains(m)) { if (s.cast.size() == 1) s.stop = true; else s.cast.remove(m); } }

    private static void end(Show s) {
        boolean was = !s.over;
        double b = s.add + s.song.beat(s.place()), l = s.song.length(s.place());
        if (s.begun) Music.goOn(b, l);
        s.over = true;
        if (was) Brain.stopDancing();
        for (Mascot m : s.cast) { Brain.Life li = Brain.life(m); li.boredom = Math.min(li.boredom, 20); }
    }

    private static void tell(String what) { java.util.function.Consumer<String> c = told; if (c != null) c.accept(what); }

    /** Away for a reason that passes: held in the hand, falling, petted, hugged by the sister. */
    private static boolean passes(Mascot m) {
        String b = Brain.behaviorName(m);
        return m.isDragging() || Petting.isOn(m) || Brain.protectedBehavior(b) || b.endsWith("Blush") || !Brain.onFloor(m);
    }

    /** Where they sing (SongPlace): on the floor, at least in the lower half of the screen, or wherever they are. Is she low enough? */
    static boolean low(Mascot m) {
        String w = NeuroCfg.get("SongPlace");
        if ("any".equals(w)) return true;
        com.group_finity.mascot.environment.Area a = m.getEnvironment().getWorkArea();
        int y = m.getAnchor().y;
        return y >= a.getBottom() - 2 || "low".equals(w) && y >= (a.getTop() + a.getBottom()) / 2;
    }
    /** Down to the floor. Of two who sing together the first goes straight down, the other one comes nearer on the way, but not on top of her. */
    private static boolean down(Show s, Mascot m) {
        int x = m.getAnchor().x;
        Mascot first = s.cast.isEmpty() ? m : s.cast.get(0);
        if (s.cast.contains(m)) for (Mascot o : s.cast) if (o != m && (o == first || at(o))) {
            int ox = o.getAnchor().x, side = x < ox ? -1 : 1, far = Math.abs(x - ox), near = (int) (240 * Math.max(1, scaling()));
            if (far > near) x -= side * Math.min(360, far - near);
            else if (far < near && !at(o) || far < APART) {
                com.group_finity.mascot.environment.Area a = m.getEnvironment().getWorkArea();
                x = ox + side * near;
                if (x < a.getLeft() + edge() || x > a.getRight() - edge()) x = ox - side * near;
            }
            break;
        }
        com.group_finity.mascot.environment.Area w = m.getEnvironment().getWorkArea();
        return Ledges.leap(m, s.cast.contains(m) ? Math.max(w.getLeft() + edge(), Math.min(w.getRight() - edge(), x)) : x);
    }

    private static final int APART = 150;
    /** So far from the side of the screen they stand when they sing: nothing of her, of the microphone and of the light is cut off. */
    static int edge() { return (int) (120 * Math.max(0.5, scaling())); }
    /** Where on the floor she shall stand: where she is, but not at the very edge, and not on top of the sister. */
    private static int spot(Show s, Mascot m) {
        com.group_finity.mascot.environment.Area a = m.getEnvironment().getWorkArea();
        int lo = a.getLeft() + edge(), hi = a.getRight() - edge(), at = m.getAnchor().x;
        if (hi <= lo) return at;
        int x = Math.max(lo, Math.min(hi, at));
        for (Mascot o : s.cast) if (o != m && at(o) && Math.abs(o.getAnchor().y - m.getAnchor().y) < 60) {
            int ox = o.getAnchor().x, side = at == ox ? (ox < (lo + hi) / 2 ? 1 : -1) : at < ox ? -1 : 1, near = (int) (240 * Math.max(1, scaling()));
            if (Math.abs(x - ox) >= APART) continue;
            x = ox + side * near;
            if (x < lo || x > hi) x = ox - side * near;
            x = Math.max(lo, Math.min(hi, x));
        }
        return x;
    }
    private static boolean onWay(java.util.Map<Mascot, Integer> goes, Mascot m, int x) { Integer to = goes.get(m); return to != null && Math.abs(to - x) < 20 && Ledges.runs(m); }
    private static boolean at(Mascot m) { return Brain.behaviorName(m).equals("Sing"); }

    private static void run(Show s) throws InterruptedException {
        long began = System.currentTimeMillis(), away = began, spoke = began, free = 0, dance = 0, front = 0, since = 0;
        java.util.Set<Mascot> heard = new java.util.HashSet<Mascot>();
        java.util.Map<Mascot, Long> tried = new java.util.HashMap<Mascot, Long>(), waits = new java.util.HashMap<Mascot, Long>(), listens = new java.util.HashMap<Mascot, Long>(), gone = new java.util.HashMap<Mascot, Long>();
        java.util.Map<Mascot, Integer> goes = new java.util.HashMap<Mascot, Integer>();                                    // on the way to where she will stand
        while (!s.stop && System.currentTimeMillis() - began < 7000 && Brain.talking()) Thread.sleep(50);                 // the answer first, then the song
        if (s.stop) { tell("stop"); return; }
        java.util.function.Supplier<Player> k = mock;
        Player p = k != null ? k.get() : Platform.isLinux() ? new LinuxSongPlayer() : new Windows();
        double loud = -1;
        try {
            if (!p.open(s.song.file)) { log.warning("Could not play " + s.song.file); s.broken = true; Brain.later(0, () -> Brain.songFails(s.cast.get(0))); return; }
            double all = s.song.seconds > 0 ? s.song.seconds : p.length();
            away = System.currentTimeMillis();
            Lights.start();
            while (true) {
                long t = System.currentTimeMillis();
                if (s.stop || s.cast.isEmpty() || Desktop.locked() || Brain.gameMode()) {                                 // fades out
                    if (s.running) for (int i = 8; i >= 0; i--) { p.volume(Math.max(0, loud) * i / 8); Thread.sleep(35); }
                    tell("stop");
                    return;
                }
                boolean ready = false, all2 = true;
                for (Mascot m : s.cast) {
                    if (Brain.left(m)) { s.cast.remove(m); continue; }
                    if (at(m)) { gone.remove(m); waits.remove(m); goes.remove(m); if (Sing.ready(m)) ready = true; else all2 = false; continue; }
                    all2 = false;
                    Long g = gone.get(m), w = waits.get(m), last = tried.get(m);
                    if (g == null) {
                        gone.put(m, t);
                        if (last != null && w == null && !passes(m)) { leave(m); continue; }                              // told to do something else (in the menu)
                    }
                    if (last != null && t - last < 350 || m.isDragging() || Petting.isOn(m)) continue;
                    if (Ledges.travels(m) && !low(m) && last != null) continue;                                             // on the way down
                    if (Brain.onFloor(m) && !low(m)) { down(s, m); tried.put(m, t); continue; }                             // first down from the window she stands on
                    if (Brain.onFloor(m) && m.getAnchor().y >= m.getEnvironment().getWorkArea().getBottom() - 2 && (w == null || t - w < 6000)) {     // at the edge of the screen, or the sister stands here already: a few steps first
                        int x = spot(s, m);
                        if (Math.abs(x - m.getAnchor().x) > 14) {
                            if (w == null) waits.put(m, w = t);
                            if (!onWay(goes, m, x) && Ledges.run(m, x)) goes.put(m, x);
                            tried.put(m, t - 250);
                            continue;
                        }
                    }
                    if (Brain.onFloor(m) && Brain.actNow(m, "Sing")) waits.remove(m); else Brain.letGo(m);
                    tried.put(m, t);
                }
                Mascot r = s.rider;
                if (r != null && (Brain.left(r) || !NeuroCfg.on("SongRide"))) s.rider = r = null;
                if (r != null && Brain.behaviorName(r).equals("Ride")) { gone.remove(r); if (t - front > 200 && !s.cast.isEmpty()) { front = t; before(r, s.cast.get(0)); } }
                else if (r != null && ready) {
                    Long last = tried.get(r);
                    if (gone.put(r, t) == null && last != null && !passes(r) && t - s.slip > 1500) s.rider = r = null;                          // it shall do something else
                    else if ((last == null || t - last > 350) && !r.isDragging() && !Petting.isOn(r)) { tried.put(r, t); front = 0; if (!Brain.onFloor(r)) Brain.letGo(r); else Brain.actNow(r, "Ride"); }
                }
                if (ready && since == 0) since = t;
                if (ready && t > dance) {                                                                                 // everybody else sits down beside them and listens
                    dance = t + 400;
                    synchronized (s.seats) { s.seats.keySet().removeIf(m -> Brain.left(m) || s.cast.contains(m)); }           // the place of a clone that is gone is free again
                    for (Mascot m : Brain.mascots()) {
                        if (s.cast.contains(m) || m == s.rider) continue;
                        if (Brain.behaviorName(m).equals("Listen")) { heard.add(m); continue; }
                        if (heard.remove(m)) listens.put(m, t + (passes(m) ? 600 : 20000));                               // fallen, held, hugged: back at once; told to do something else: not so soon
                        Long next = listens.get(m);
                        if (next != null && t < next || !Brain.interruptible(m) || s.running && all - s.place() < 6 || seat(m) == null) continue;
                        if (!Brain.onFloor(m)) { Brain.letGo(m); listens.put(m, t + 900); }
                        else if (!low(m)) { down(s, m); listens.put(m, t + 900); }
                        else if (Brain.act(m, "Listen")) listens.put(m, t + 600);
                    }
                }
                boolean seated = r == null || s.begun || Ride.up(r) || since > 0 && t - since > 7500;                       // the song waits for it a little
                if (ready) away = t;
                else if (t - away > (s.begun ? PATIENCE_MS : PATIENCE_MS + 10000)) { tell("stop"); return; }
                if (!s.running && ready && (all2 || s.begun || t - began > 9000) && seated && t - began > 400) {
                    loud = -1;
                    s.place(Math.max(0, p.position()));
                    p.volume(volume());
                    p.play();
                    tell(s.begun ? "resume" : "start"); free = t;
                    if (!s.begun) for (Mascot m : s.cast) if (at(m)) { Brain.sign(m, "\u266A " + s.song.title); break; }
                    if (!s.begun) s.add = 2 * Math.ceil((Music.beats() - s.song.beat(s.place())) / 2);                     // whoever dances already does not lose the step
                    s.running = s.begun = true;
                } else if (s.running && !ready && t - away > 260) {                                       // a click is no reason
                    p.pause();
                    s.running = false;
                    s.place(Math.max(0, p.position()));
                    tell("pause");
                }
                if (s.running) words(s); else unwords(s);
                if (s.running) {
                    double x = p.position(), y = s.place();
                    if (x < 0 || !(p instanceof LinuxSongPlayer) && all > 0 && x >= all - 0.06
                            || (p instanceof LinuxSongPlayer || t - free > 1500) && p.ended()) { s.running = false; s.through = true; tell("end"); break; }
                    if (Math.abs(x - y) > 0.25 || y < 0.1) s.place(x); else s.place(y + (x - y) * 0.15);                   // Windows tells it in steps: a smooth clock that follows
                    double want = volume() * (Ear.listening() ? 0.12 : Brain.talking() ? 0.3 : 1);
                    if (loud < 0) loud = want;
                    if (Math.abs(want - loud) > 0.004) { loud += Math.max(Ear.listening() ? -0.3 : -0.08, Math.min(0.04, want - loud)); p.volume(loud); }
                }
                Thread.sleep(40);
            }
        } finally { p.close(); if (s.words != null) s.words.dispose(); if (s.behind != null) s.behind.dispose(); }
        List<Mascot> cast = new ArrayList<Mascot>(s.cast);
        end(s);
        if (Encore.over(s.through, cast, s.song)) return;
        if (!cast.isEmpty() && (!Playlist.more() || rnd.nextInt(3) == 0)) { Mascot m = cast.get(rnd.nextInt(cast.size())); Brain.later(1100, () -> Brain.inTurn(m, 6, () -> Brain.sayCategory(m, s.song.inst() ? "song.inst.done" : "song.done", true))); }
    }

    /** Test hook: takes the lines of the song instead of the screen: {whose, words, translation}; null: they are gone. */
    static volatile java.util.function.Consumer<String[]> sung = null;

    /** The line that is sung now, in the colour of whoever sings it. */
    private static void words(Show s) {
        if (!NeuroCfg.on("SongCaption")) { unwords(s); return; }
        if (!s.looked || s.lyrics == null && s.seen != Lyrics.version || s.lyrics != null && !s.lyrics.fits()) { s.looked = true; s.seen = Lyrics.version; s.lyrics = Lyrics.of(s.song.file); if (s.lyrics != null) s.lyrics.later(s.song.lead()); s.line = s.back = -1; if (s.lyrics != null) Verse.want(s.song.file); }
        if (s.lyrics == null) return;
        double t = s.place() + 0.12;
        int i = s.lyrics.at(t);
        if (i >= 0 && (t > s.lyrics.end(i) || s.lyrics.lines.get(i).text.isEmpty())) i = -1;
        int j = Lyrics.at(s.lyrics.back, t);
        if (j >= 0 && t > s.lyrics.backEnd(j)) j = -1;
        if (s.cast.isEmpty()) i = j = -1;
        if (i < 0) front(s); else if (i != s.line) { s.line = i; say(s, s.lyrics.lines.get(i), s.lyrics.end(i), s.lyrics.sungTill(i), false); } else if (s.words != null) s.words.follow(place(s));
        // the voices behind: smaller, over the words in front, which stay where they are
        if (j < 0) behind(s); else if (j != s.back) { s.back = j; say(s, s.lyrics.back.get(j), s.lyrics.backEnd(j), s.lyrics.backEnd(j), true); } else if (s.behind != null) s.behind.follow(place(s));
    }
    /** One line comes up. {@code sung}: when its words are through. */
    private static void say(Show s, Lyrics.Line l, double end, double sungTill, boolean back) {
            Mascot m = s.cast.get(0);
            // who sings it: whose mouth moves in this time
            List<Mascot> all = new ArrayList<Mascot>(s.cast); if (s.rider != null) all.add(s.rider);
            final java.util.Map<Mascot, Integer> n = new java.util.HashMap<Mascot, Integer>(); int most = 0;
            for (Mascot o : all) { int k = 0; for (double x = l.at; x < end; x += 0.04) if (open(s, o, x) > 0) k++; n.put(o, k); most = Math.max(most, k); }
            List<String> whose = new ArrayList<String>(); Mascot over = null;
            for (Mascot o : all) if (whose.size() < 2 && n.get(o) >= Math.max(1, most * 0.4)) { whose.add(Brain.base(o.getImageSet())); if (over == null || n.get(o) > n.get(over)) over = o; }
            if (over == null) { over = m; whose.add(Brain.base(m.getImageSet())); }
            if (over == s.rider) over = m;                                                          // it sits on her head
            if (!back || s.line < 0 || s.speaker == null) { s.speaker = over; s.top = Integer.MAX_VALUE; }
            String small = NeuroCfg.on("SongTranslation") ? l.small : null;
            java.util.function.Consumer<String[]> c = sung;
            if (c != null) { c.accept(back ? new String[]{String.join("+", whose), l.text, small, "behind"} : new String[]{String.join("+", whose), l.text, small}); return; }
            if (s.words == null) { s.words = new Bubble(null); s.words.wide = 460; }
            if (back && s.behind == null) { s.behind = new Bubble(null); s.behind.wide = 460; s.behind.over = s.words; }
            Bubble b = back ? s.behind : s.words;
            b.whose = whose.toArray(new String[0]);
            b.show(l.text, small, null, place(s), (long) Math.max(200, Math.min(4000, (sungTill - l.at) * 700)));
    }
    private static void unwords(Show s) { front(s); behind(s); }
    private static void behind(Show s) { if (s.back < 0) return; s.back = -1; if (s.behind != null) s.behind.hide(); }
    private static void front(Show s) {
        if (s.line < 0) return;
        s.line = -1;
        java.util.function.Consumer<String[]> c = sung;
        if (c != null) c.accept(null);
        if (s.words != null) s.words.hide();
    }
    /** Where the words belong: over the highest she (or the turtle on her head) comes, so that they do not go up and down with her. */
    private static java.awt.Rectangle place(Show s) {
        Mascot m = s.speaker; Point a = m.getAnchor();
        int y = Bubble.visibleBounds(m).y;
        if (s.rider != null && s.cast.get(0) == m && Ride.up(s.rider)) y = Math.min(y, Bubble.visibleBounds(s.rider).y);
        if (Math.abs(a.x - s.topX) > 3 || y > s.top + 90) { s.topX = a.x; s.top = y; }
        s.top = Math.min(s.top, y);
        return new java.awt.Rectangle(a.x - 40, s.top - 4, 80, Math.max(1, a.y - s.top));
    }

    private static double volume() { return Math.max(0, Math.min(100, NeuroCfg.i("SongVolume"))) / 100.0; }
}
