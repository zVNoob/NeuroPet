package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * 「拍照」: they stand together, everybody gets into a pose, and it is kept as a picture without a background (photos/*.png). Nothing of the screen is in it: it is put together from the
 * big pictures of the poses (ui/photo, tools_src/draw2/put_rps.py), 4 times the size of what is on the screen.
 */
final class Photo {
    private Photo() {}
    private static final Logger log = Logger.getLogger(Photo.class.getName());
    private static final int POSES = 3, IN = 7, BIG = 4, EDGE = 28;
    static final long STEP = 40;
    static volatile File folder = new File("photos");
    /** Test hooks: which poses (0..2, one after the other), no cards, what happened. */
    static volatile int[] mock = null;
    static volatile boolean noCards = false;
    static volatile Consumer<String> told = null;
    static volatile File last = null;
    private static volatile Toast card = null;
    private static void tell(String s) { log.fine(s); Consumer<String> c = told; if (c != null) c.accept(s); }

    private static final class Model extends Roles.Part {
        final int pose; volatile long t0 = 0; volatile boolean out;
        Model(int x, boolean right, int pose) { super(x); this.right = right; this.pose = pose; }
        @Override public int picture(long now) {
            if (t0 == 0) return 0;
            int k = (int) ((now - t0) / STEP);
            if (out) return k < IN - 1 ? 1 + pose * IN + IN - 2 - k : 0;
            return 1 + pose * IN + Math.min(IN - 1, k);
        }
        void go(boolean out) { t0 = System.currentTimeMillis(); this.out = out; }
    }

    static boolean take(final Mascot near) {
        final Mascot n = Brain.first("Neuron"), e = Brain.first("Eviling"), t = Brain.first("Tuteling");
        final List<Mascot> all = new ArrayList<Mascot>();
        for (Mascot m : new Mascot[]{n, e, t}) if (m != null && !Brain.left(m)) all.add(m);
        if (all.isEmpty()) return false;
        final Mascot first = near != null && all.contains(near) ? near : all.get(0);
        boolean ok = Roles.possible() && Roles.start("Photo", () -> {
            double s = Songs.scaling();
            int mid = Roles.middle(all, (int) (130 * s)), i = 0, d = (int) (43 * s);
            boolean two = n != null && e != null, left = two && n.getAnchor().x <= e.getAnchor().x;
            final Map<Mascot, Model> cast = new LinkedHashMap<Mascot, Model>();
            for (Mascot m : all) {
                int pose = mock != null ? mock[i++ % mock.length] : Brain.rnd.nextInt(POSES);
                if (m == t) cast.put(m, new Model(all.size() == 2 ? mid + d : mid, false, pose));
                else if (!two) cast.put(m, new Model(all.size() == 2 ? mid - d : mid, false, pose));
                else { boolean l = (m == n) == left; cast.put(m, new Model(l ? mid - d : mid + d, !l, pose)); }          // the free hand is outside
            }
            Toast was = card; card = null; if (was != null) was.shut();
            tell("goes");
            Brain.sayCategory(first, "photo.start", true);
            Roles.gather(cast, 20000);
            if (t != null) for (Mascot m : all) if (m != t) { final Mascot g = m; Brain.later(0, () -> Songs.before(t, g)); }
            Finder f = new Finder(all.get(0), mid, s, all.size() == 1 ? 75 : 130);
            try {
                f.show(0);
                Roles.pause(500);
                for (Model m : cast.values()) { m.go(false); Roles.pause(90); }
                Roles.pause(1300);
                for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < 320; ) { f.show(1 - (System.currentTimeMillis() - t0) / 320.0); Thread.sleep(16); }
            } finally { f.close(); }
            BufferedImage im = compose(cast, s);
            File out = file();
            ImageIO.write(im, "png", out);
            last = out; Diary.count("photo");
            tell("taken " + im.getWidth() + "x" + im.getHeight());
            if (!noCards) done(im, out, first);
            Brain.sayCategory(first, "photo.done", true);
            Roles.pause(1300);
            for (Model m : cast.values()) m.go(true);
            Roles.pause(IN * STEP + 60);
        });
        if (!ok) Brain.sayCategory(first, "reply.unknown", true);
        return ok;
    }

    /** The big pictures, each where she stands, those behind first; only as large as what is in it, with a small edge. */
    static BufferedImage compose(Map<Mascot, Model> cast, double s) throws Exception {
        List<Map.Entry<Mascot, Model>> l = new ArrayList<Map.Entry<Mascot, Model>>(cast.entrySet());
        int mid = 0; for (Map.Entry<Mascot, Model> e : l) mid += e.getKey().getAnchor().x; mid /= l.size();
        int W = 2400, H = 900, floor = H - 40;
        BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        for (Map.Entry<Mascot, Model> e : l) {
            String who = e.getKey().getImageSet();
            BufferedImage p = ImageIO.read(new File("ui/photo/" + who + "_" + (char) ('a' + e.getValue().pose) + ".png"));
            int x = W / 2 + (int) Math.round((e.getKey().getAnchor().x - mid) / s * BIG), w = p.getWidth(), y = floor - p.getHeight();          // the feet are at the bottom, in the middle
            if (e.getValue().right) g.drawImage(p, x + w / 2, y, -w, p.getHeight(), null); else g.drawImage(p, x - w / 2, y, null);
            if (!Wear.now().isEmpty()) Wear.draw(g, who + "/photo_" + (char) ('a' + e.getValue().pose) + "06", e.getValue().right, w, BIG, x - w / 2, y, Wear.now());
        }
        g.dispose();
        int x0 = W, y0 = H, x1 = 0, y1 = 0; int[] px = im.getRGB(0, 0, W, H, null, 0, W);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if ((px[y * W + x] >>> 24) > 8) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
        BufferedImage o = new BufferedImage(x1 - x0 + 1 + 2 * EDGE, y1 - y0 + 1 + 2 * EDGE, BufferedImage.TYPE_INT_ARGB);
        g = o.createGraphics(); g.drawImage(im, EDGE - x0, EDGE - y0, null); g.dispose();
        return o;
    }
    /** The big picture of a pose (0..2) with what they wear now, and a little room above for a hat. */
    static BufferedImage pose(String who, int k) {
        try {
            char c = (char) ('a' + k % POSES); BufferedImage p = ImageIO.read(new File("ui/photo/" + who + "_" + c + ".png")), o = new BufferedImage(p.getWidth(), p.getHeight() + 40, BufferedImage.TYPE_INT_ARGB); Graphics2D g = o.createGraphics(); g.drawImage(p, 0, 40, null);
            if (!Wear.now().isEmpty()) Wear.draw(g, who + "/photo_" + c + "06", false, p.getWidth(), BIG, 0, 40, Wear.now()); g.dispose(); return o;
        } catch (Exception e) { log.log(Level.WARNING, "pose", e); return new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB); }
    }
    static File file() {
        folder.mkdirs();
        String n = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new java.util.Date());
        File f = new File(folder, n + ".png");
        for (int i = 2; f.exists(); i++) f = new File(folder, n + "_" + i + ".png");
        return f;
    }

    // ------------------------------------------------------------ afterwards

    private static void done(BufferedImage im, final File f, Mascot m) { done(im, f, m, "拍好了", "背景是透明的，可以直接貼去別的地方"); }
    static void done(BufferedImage im, final File f, Mascot m, String title, String text) { done(im, f, m, title, text + "。" + DRAG, 130, 20000); }
    static final String DRAG = "圖可以直接拖到聊天視窗裡";
    /** {@code high}: at most so many pixels of the picture are shown. */
    static Toast done(BufferedImage im, final File f, Mascot m, String title, String text, int high, long stays) {
        title = Lang.t(title).replace("{n}", "" + Diary.nth()); StringBuilder words = new StringBuilder(); for (String x : text.split("。")) words.append(words.length() == 0 ? "" : Lang.menu().matches("en|ko") ? ". " : "。").append(Lang.t(x));
        double k = Math.min(230.0 / im.getWidth(), (double) high / im.getHeight()); int w = (int) (im.getWidth() * k), h = (int) (im.getHeight() * k);
        BufferedImage half = im;
        while (half.getWidth() > w * 2) { BufferedImage o = new BufferedImage(half.getWidth() / 2, half.getHeight() / 2, BufferedImage.TYPE_INT_ARGB); Graphics2D g = o.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(half, 0, 0, o.getWidth(), o.getHeight(), null); g.dispose(); half = o; }
        BufferedImage s = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); Graphics2D g = s.createGraphics(); UiArt.quality(g); g.drawImage(half, 0, 0, w, h, null); g.dispose();
        final Toast[] t = new Toast[1];
        t[0] = Toast.card(NeuroUi.face(m), title, words.toString(), null, NeuroSettings.ACCENT, new String[]{"複製", "打開資料夾", "好"}, s, b -> {
            t[0].shut();
            if (b == 0) copy(f); else if (b == 1) open(f);
        });
        card = t[0]; t[0].file = f;
        t[0].shutIn(stays);
        return t[0];
    }
    /** As a file: programs that take pictures keep the transparent background that way. */
    static void copy(final File f) {
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Toast.Carried(f), null);
        } catch (Throwable t) { log.log(Level.WARNING, "copy", t); }
    }
    static void folder() {
        folder.mkdirs();
        try {
            if (Desktop.WIN) new ProcessBuilder("explorer.exe", folder.getAbsolutePath()).start();
            else java.awt.Desktop.getDesktop().open(folder);
        } catch (Exception e) { log.log(Level.WARNING, "open", e); }
    }
    private static void open(File f) {
        try {
            if (Desktop.WIN) new ProcessBuilder("explorer.exe", "/select," + f.getAbsolutePath()).start();
            else java.awt.Desktop.getDesktop().open(f.getParentFile());
        } catch (Exception e) { log.log(Level.WARNING, "open", e); }
    }

    // ------------------------------------------------------------ what one sees of the camera: four corners round them, and the flash

    /** For the film of the tests: where it is and how bright; null: none. */
    static volatile Rectangle seen = null; static volatile double flash = 0;
    private static final class Finder {
        final Rectangle r; TranslucentWindow w; SmoothWindow s;
        Finder(Mascot m, int mid, double k, int half) {
            int up = (int) (175 * k), hw = (int) (half * k);
            r = new Rectangle(mid - hw, m.getAnchor().y - up, 2 * hw, up);
            try { w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } } catch (Throwable t) { log.log(Level.FINE, "finder", t); }
        }
        void show(double f) {
            seen = r; flash = f;
            if (s == null) return;
            BufferedImage i = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D g = i.createGraphics(); paint(g, r.width, r.height, f); g.dispose();
            int[] px = ((DataBufferInt) i.getRaster().getDataBuffer()).getData();
            s.present(px, r.width, r.height, r.x, r.y, 255);
            if (!w.asComponent().isVisible()) { w.asComponent().setBounds(r); w.asComponent().setVisible(true); s.present(px, r.width, r.height, r.x, r.y, 255); }
        }
        void close() { seen = null; if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); } }
    }
    static void paint(Graphics2D g, int w, int h, double flash) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        if (flash > 0) { g.setColor(new Color(255, 255, 255, (int) (225 * Math.min(1, flash)))); g.fillRoundRect(4, 4, w - 8, h - 8, 14, 14); }
        int c = Math.max(12, h / 8), e = 5;
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        for (int k = 0; k < 4; k++) { double x = k % 2 == 0 ? e : w - e, y = k < 2 ? e : h - e, dx = k % 2 == 0 ? c : -c, dy = k < 2 ? c : -c; p.moveTo(x + dx, y); p.lineTo(x, y); p.lineTo(x, y + dy); }
        g.setColor(new Color(40, 30, 54, 150)); g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(p);
        g.setColor(Color.WHITE); g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(p);
    }

    private static final Pattern WISH = Pattern.compile("(?:拍|照)[一1個幾]?(?:張|個|下)?(?:全家福|合照|團體照|大頭照|照片?|相片?|自拍)|^(?:來|我們|大家|一起|幫我|幫你們|Neuro|Evil|[，, ])*(?:拍照|照相|合照|自拍)|拍照(?:吧|囉|啦|好嗎|好不好|！|!)|^再(?:拍|照)|再(?:拍|照)[一1幾]?(?:張|次)|\\b(?:one more|another) (?:photo|picture|pic)\\b|\\btake (?:a|another|some|one more|your|our) (?:group )?(?:photos?|pictures?|pics?|selfies?)\\b|\\b(?:photo|picture|selfie) time\\b|\\bsay cheese\\b|[写寫]真(?:を)?.{0,4}(?:撮|とって|とろう)|사진.{0,4}(?:찍어|찍자|찍을)", Pattern.CASE_INSENSITIVE),
        NOT = Pattern.compile("不要|別|不想|我(?:昨天|今天|剛剛|剛才|以前|要去|想去|在)|拍了|拍過|給你看|看(?:我|這)|為什麼|會不會|\\b(?:don'?t|not|never|why|yesterday|i took|i take)\\b|撮った|찍었", Pattern.CASE_INSENSITIVE);
    static boolean wish(String text) { if (text == null || text.length() > 40) return false; String s = S2T.convert(When.half(text)); return WISH.matcher(s).find() && !NOT.matcher(s).find(); }
}
