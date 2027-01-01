package com.group_finity.mascot.neuro;

import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.TargetDataLine;
import javax.swing.SwingUtilities;

/**
 * Talking to them instead of typing: while a key is held down the microphone is open, then whisper.cpp on this PC (Addon.EAR) writes down what was said, and that goes the way of
 * everything that is typed. The microphone is closed at any other time; the sound stays in memory and is thrown away at once.
 */
final class Ear {
    private Ear() {}
    private static final Logger log = Logger.getLogger(Ear.class.getName());
    private static final int PORT = Integer.getInteger("neuro.earPort", 18633), RATE = 16000;
    static final double MOST = 25;                                                                  // seconds at once
    static final int TAP_MS = 250;                                                                  // shorter is no talking: the key means something else in the program in front
    static final long REST_MS = Long.getLong("neuro.earRest", 180000);
    static final String[] KEYS = {"F8", "F9", "F10", "F6", "Pause", "ScrollLock", "RightCtrl", "off"};
    private static final int[] CODES = {0x77, 0x78, 0x79, 0x75, 0x13, 0x91, 0xA3, 0};

    // ------------------------------------------------------------ for the tests: the key, the microphone, what was heard ("!..." when nothing)

    static volatile Boolean mockKey = null;
    static volatile Supplier<byte[]> mockSound = null;
    static volatile Consumer<String> told = null;

    // ------------------------------------------------------------ the key

    private static volatile boolean there = false;
    private static Thread watch;

    /** The part was added or taken away, or other settings: looks again. */
    static void changed() {
        Thread t = new Thread(() -> { there = NeuroCfg.on("Ear") && Addon.EAR.installed(); if (there) watch(); else end(); }, "NeuroEarLook");
        t.setDaemon(true);
        t.start();
    }
    static boolean ready() { return there; }

    static String key() { String k = NeuroCfg.get("EarKey"); for (String x : KEYS) if (x.equalsIgnoreCase(k)) return x; return "off"; }
    /** Only this one key is asked for, nothing else that is typed. */
    private static boolean down() {
        Boolean m = mockKey;
        if (m != null) return m;
        String k = key();
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(k)) return CODES[i] != 0 && NeuroMenus.down(CODES[i]);
        return false;
    }

    private static synchronized void watch() {
        if (watch != null && watch.isAlive()) return;
        watch = new Thread(() -> {
            boolean was = true;                                                                     // held already when it began: not meant for us
            while (there) try {
                boolean d = down();
                if (d && !was && !busy()) {
                    long t0 = System.currentTimeMillis();
                    while (down() && System.currentTimeMillis() - t0 < 120) Thread.sleep(10);       // only touched: the microphone is not even opened
                    if (down()) { begin(); while (down() && listening()) Thread.sleep(20); finish(System.currentTimeMillis() - t0 >= TAP_MS); }
                    d = down();
                }
                was = d;
                Thread.sleep(35);
            } catch (InterruptedException e) { return; } catch (Throwable t) { log.log(Level.WARNING, "ear", t); finish(false); }
        }, "NeuroEar");
        watch.setDaemon(true);
        watch.start();
    }

    // ------------------------------------------------------------ the microphone

    private static final class Recording extends Thread {
        final ByteArrayOutputStream sound = new ByteArrayOutputStream();
        volatile boolean open = true, full = false, fails = false; volatile double level = 0;
        Recording() { super("NeuroMicrophone"); setDaemon(true); }
        @Override public void run() {
            Supplier<byte[]> mock = mockSound;
            if (mock != null) { byte[] b = mock.get(); synchronized (sound) { sound.write(b, 0, b.length); } level = 0.6; return; }
            TargetDataLine l = null;
            try {
                AudioFormat f = new AudioFormat(RATE, 16, 1, true, false);
                l = AudioSystem.getTargetDataLine(f);
                l.open(f, RATE / 5 * 2);
                l.start();
                byte[] b = new byte[RATE / 25 * 2];
                while (open) {
                    int n = l.read(b, 0, b.length);
                    if (n <= 0) break;
                    synchronized (sound) { sound.write(b, 0, n); if (sound.size() >= MOST * RATE * 2) { full = true; break; } }
                    double v = Math.min(1, rms(b, 0, n) * 9);
                    level = v > level ? v : level * 0.8 + v * 0.2;
                }
            } catch (Throwable t) { fails = true; log.log(Level.INFO, "microphone", t); }
            finally { if (l != null) try { l.stop(); l.close(); } catch (Throwable t) { } }
        }
        byte[] taken() { synchronized (sound) { return sound.toByteArray(); } }
    }
    private static double rms(byte[] b, int from, int n) {
        double e = 0;
        for (int i = from; i + 1 < from + n; i += 2) { double x = (short) (b[i] & 255 | b[i + 1] << 8) / 32768.0; e += x * x; }
        return Math.sqrt(e / Math.max(1, n / 2));
    }

    private static volatile Recording recording = null;
    private static volatile boolean writing = false;
    static boolean busy() { return recording != null || writing; }
    /** The microphone is open. */
    static boolean listening() { Recording r = recording; return r != null && !r.full && !r.fails; }

    static synchronized void begin() {
        if (busy()) return;
        Recording r = new Recording();
        recording = r;
        r.start();
        Brain.hearing(true);
        Sign.show(r);
        Thread t = new Thread(() -> { try { serve(); } catch (Throwable e) { log.log(Level.INFO, "ear program", e); } }, "NeuroEarStart");      // gets ready while the user still talks
        t.setDaemon(true);
        t.start();
    }

    /** {@code use}: false throws it away. */
    static synchronized void finish(boolean use) {
        final Recording r = recording;
        if (r == null) return;
        if (use && mockSound == null && !r.full && !r.fails) try { Thread.sleep(160); } catch (InterruptedException e) { }      // the last syllable
        r.open = false;
        if (use) writing = true;
        recording = null;
        Brain.hearing(false);
        if (!use) { Sign.hide(); return; }
        Thread t = new Thread(() -> {
            String s = null, note = null;
            try {
                r.join(1500);
                byte[] b = r.taken();
                if (r.fails) note = "沒有麥克風，或 Windows 不讓程式用它";
                else if (!loud(b)) note = "沒有聽到聲音";
                else { s = heard(b); if (s == null) note = "聽不清楚，再說一次"; }
            } catch (Throwable e) { log.log(Level.WARNING, "ear", e); note = "語音輸入沒有準備好"; }
            finally { writing = false; }
            Consumer<String> c = told;
            if (c != null) c.accept(s == null ? "!" + note : s);
            if (s == null) { Sign.say(Lang.t(note), false); return; }
            final String said = s;
            final TalkBox b = TalkBox.current;
            if (b != null && b.d.isShowing()) { Sign.hide(); SwingUtilities.invokeLater(() -> b.send(said)); }
            else { Sign.say(said, true); Brain.userSays(said, "all", null); }
        }, "NeuroEarWrites");
        t.setDaemon(true);
        t.start();
    }

    /** Was there more than the noise of the room? */
    static boolean loud(byte[] b) {
        int w = RATE / 20 * 2, n = b.length / w;
        if (n < 5) return false;
        double[] e = new double[n];
        for (int i = 0; i < n; i++) e[i] = rms(b, i * w, w);
        java.util.Arrays.sort(e);
        double high = e[(int) (n * 0.9)];
        return high > 0.004 && (high > 2 * e[n / 10] || e[n / 2] > 0.03);
    }

    // ------------------------------------------------------------ writing it down

    private static Process own = null;
    private static volatile long used = 0;

    /** Comes back when the program is running and answers. */
    private static synchronized void serve() throws Exception {
        used = System.currentTimeMillis();
        if (own != null && own.isAlive() && answers()) return;
        if (own == null || !own.isAlive()) {
            File exe = Addon.server();
            int cores = Runtime.getRuntime().availableProcessors();
            ProcessBuilder b = new ProcessBuilder(exe.getPath(), "-m", new File(Addon.ear(), Addon.MODEL_FILE).getPath(), "--host", "127.0.0.1", "--port", "" + PORT, "-t", "" + Math.max(2, Math.min(6, cores / 2)), "-nt").directory(exe.getParentFile());
            b.redirectErrorStream(true).redirectOutput(new File(System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null"));      // it would write down what was said
            final Process p = own = b.start();
            Own.tie(p);
            Thread t = new Thread(() -> {                                                           // it goes again when nobody has talked for a while
                while (p.isAlive()) { try { Thread.sleep(Math.min(15000, REST_MS / 4)); } catch (InterruptedException e) { return; } if (!busy() && System.currentTimeMillis() - used > REST_MS) { p.destroy(); return; } }
            }, "NeuroEarRest");
            t.setDaemon(true);
            t.start();
        }
        for (int i = 0; i < 300; i++) { used = System.currentTimeMillis(); if (answers()) return; if (own == null || !own.isAlive()) break; Thread.sleep(100); }
        throw new IOException("the ear program does not answer");
    }
    private static boolean answers() { try { return Http.request("GET", "http://127.0.0.1:" + PORT + "/", null, 300, 1000).code > 0; } catch (Throwable t) { return false; } }
    static synchronized void end() { Process p = own; own = null; if (p != null) p.destroy(); }
    static boolean running() { Process p = own; return p != null && p.isAlive(); }

    /** The language it listens for: a fixed one is heard faster and better than one that has to be guessed. */
    static String language() { String l = NeuroCfg.get("EarLanguage"); return "menu".equals(l) ? Lang.menu().substring(0, 2) : l; }

    static String heard(byte[] pcm) throws Exception {
        serve();
        String lang = language(), edge = "neuro" + System.nanoTime();
        double s = pcm.length / 2.0 / RATE;
        String first = lang.equals("zh") ? Lang.menu().equals("zh-CN") ? "以下是简体中文的句子，Neuro、Evil、Tutel。" : "以下是繁體中文的句子，Neuro、Evil、Tutel。" : "Neuro, Evil, Tutel.";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        String[][] fields = {{"response_format", "text"}, {"language", lang}, {"temperature", "0.0"}, {"prompt", first},
            {"audio_ctx", "" + Math.min(1500, Math.max(640, (int) (s * 50) + 300))}};               // little more of a stretch than was said: twice as fast; still less, and it hears worse
        for (String[] f : fields) o.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"" + f[0] + "\"\r\n\r\n" + f[1] + "\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes("US-ASCII")).putInt(36 + pcm.length).put("WAVEfmt ".getBytes("US-ASCII")).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2)
            .putShort((short) 2).putShort((short) 16).put("data".getBytes("US-ASCII")).putInt(pcm.length);
        o.write(h.array());
        o.write(pcm);
        o.write(("\r\n--" + edge + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + PORT + "/inference").openConnection();
        c.setConnectTimeout(2000); c.setReadTimeout(60000); c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + edge);
        Perf.own(true);
        try {
            try (OutputStream x = c.getOutputStream()) { o.writeTo(x); }
            if (c.getResponseCode() != 200) throw new IOException("answer " + c.getResponseCode());
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) { byte[] p = new byte[4096]; for (int n; (n = in.read(p)) > 0; ) b.write(p, 0, n); }
            used = System.currentTimeMillis();
            return clean(new String(b.toByteArray(), StandardCharsets.UTF_8), first);
        } finally { Perf.own(false); c.disconnect(); }
    }

    /** What it writes when nobody has spoken: words it has seen under countless films. */
    private static final Pattern MADE_UP = Pattern.compile("(?i).*(字幕(?:由|志愿|志願|組|组|by|製作|制作)|amara\\.org|[請请]不吝[點点][贊赞讚]|[訂订][閱阅].*(?:[轉转][發发])|[謝谢][謝谢](?:大家)?(?:[觀观]看|收看)|ご視聴ありがとう|시청해 ?주셔서|thanks? (?:you )?for watching|please subscribe).*");

    /** One line to say to them, or null when there is nothing in it. */
    static String clean(String s, String first) {
        s = s.replaceAll("\\s+", " ").replaceAll("[\\[(（【*♪][^\\])）】*♪]*[\\])）】*♪]", "").trim();
        if (s.isEmpty() || first.startsWith(s) || s.contains("以下是") && s.contains("中文的句子") || MADE_UP.matcher(s).matches()) return null;
        if (Lang.typed(s).equals("zh")) {
            if (!Lang.menu().equals("zh-CN")) s = S2T.convert(s);
            String han = "(?<=[\\u4e00-\\u9fff])\\s*";
            s = s.replaceAll(han + ",\\s*", "，").replaceAll(han + "\\?", "？").replaceAll(han + "!", "！");
        }
        s = s.replaceAll("(?i)\\b(?:neural|newro|nuero|neuron)\\b", "Neuro").trim();                // their names are no words it knows
        return s.replaceAll("[\\p{Punct}\\p{IsPunctuation}\\s]", "").isEmpty() ? null : s;
    }

    // ------------------------------------------------------------ what one sees of it

    /** A small dark pill at the lower edge of the screen: it listens, it writes, what it has understood. Clicks go through it. */
    static final class Sign {
        static final int W = 460, H = 60;
        private static Recording of; private static String text; private static long until; private static boolean good;
        private static Thread thread;
        static synchronized void show(Recording r) { of = r; text = null; until = Long.MAX_VALUE; start(); }
        static synchronized void say(String s, boolean ok) { of = null; text = s; good = ok; until = System.currentTimeMillis() + 2600; start(); }
        static synchronized void hide() { until = 0; }

        private static void start() {
            if (thread != null) return;
            thread = new Thread(() -> {
                TranslucentWindow w = null; SmoothWindow s = null;
                try {
                    w = NativeFactory.getInstance().newTranslucentWindow();
                    s = SmoothWindow.of(w);
                    if (s == null) return;
                    s.ghost();
                    w.setAlwaysOnTop(true);
                    java.awt.Point c = Brain.cursorNow();
                    Rectangle a = Bubble.workArea(c == null ? new java.awt.Point(0, 0) : c), at = new Rectangle(a.x + (a.width - W) / 2, a.y + a.height - H - 26, W, H);
                    for (int n = 0; ; n++) {
                        String t; double level; boolean ok;
                        synchronized (Sign.class) {
                            if (System.currentTimeMillis() > until) { thread = null; return; }
                            t = of != null && !of.open ? "聽寫中…" : text; level = of == null ? 0 : of.level; ok = good || of != null;
                        }
                        BufferedImage i = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE);
                        paint(i, t, level, n, ok);
                        int[] px = ((DataBufferInt) i.getRaster().getDataBuffer()).getData();
                        s.present(px, W, H, at.x, at.y, 255);
                        if (n == 0) { w.asComponent().setBounds(at); w.asComponent().setVisible(true); s.present(px, W, H, at.x, at.y, 255); }
                        Thread.sleep(40);
                    }
                } catch (Throwable t) { log.log(Level.FINE, "sign", t); }
                finally { synchronized (Sign.class) { if (thread == Thread.currentThread()) thread = null; } if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { } }
            }, "NeuroEarSign");
            thread.setDaemon(true);
            thread.start();
        }

        /** {@code text}: null while it listens. */
        static void paint(BufferedImage i, String text, double level, int n, boolean good) {
            Graphics2D g = i.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            boolean on = text == null;
            String s = on ? Lang.t("在聽了，放開就送出") : text.equals("聽寫中…") ? Lang.t(text) : text;
            g.setFont(NeuroSettings.ui(Font.BOLD, 14, TalkBox.script(s)));
            while (s.length() > 4 && g.getFontMetrics().stringWidth(s) > W - 90) s = s.substring(0, s.length() - 2) + "…";
            int w = Math.min(W - 4, g.getFontMetrics().stringWidth(s) + 72), h = 42, x = (W - w) / 2, y = (H - h) / 2, cx = x + 25, cy = y + h / 2;
            g.setColor(new Color(0, 0, 0, 60)); g.fill(new RoundRectangle2D.Double(x, y + 3, w, h, h, h));
            g.setColor(new Color(0x24, 0x1C, 0x33, 240)); g.fill(new RoundRectangle2D.Double(x, y, w, h, h, h));
            g.setColor(new Color(255, 134, 200, 120)); g.setStroke(new BasicStroke(1.4f)); g.draw(new RoundRectangle2D.Double(x + .7, y + .7, w - 1.4, h - 1.4, h, h));
            if (on) {                                                                               // little bars that go with the voice
                g.setColor(new Color(255, 108, 180));
                for (int k = 0; k < 5; k++) {
                    double a = 4 + 20 * level * (0.45 + 0.55 * Math.abs(Math.sin(n * 0.33 + k * 1.7))) * (k == 2 ? 1 : k % 2 == 1 ? 0.85 : 0.6);
                    g.fill(new RoundRectangle2D.Double(cx - 12 + k * 5, cy - a / 2, 3, a, 3, 3));
                }
            } else mic(g, cx, cy, good ? new Color(255, 134, 200) : new Color(0xB9, 0xB0, 0xC6));
            g.setColor(Color.WHITE);
            g.drawString(s, x + 47, cy + g.getFontMetrics().getAscent() / 2 - 2);
            g.dispose();
        }

        /** A microphone. */
        static void mic(Graphics2D g, double x, double y, Color c) {
            g.setColor(c);
            g.fill(new RoundRectangle2D.Double(x - 3.5, y - 9, 7, 12, 7, 7));
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(x - 6.5, y - 7, 13, 13, 180, 180, Arc2D.OPEN));
            g.draw(new Line2D.Double(x, y + 6.5, x, y + 9.5));
            g.draw(new Line2D.Double(x - 3.5, y + 9.5, x + 3.5, y + 9.5));
        }
    }
}
