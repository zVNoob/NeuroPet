package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.image.MascotImage;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * What they wear: a hat, a scarf (ui/wear/*.png, tools_src/hats/draw_hats.py). It is put on their pictures while they are drawn; where the head is in every picture, and how it is turned, stands in wear.tsv
 * (tools_src/hats/find_heads.py). By itself (Wear=auto) there is something only on the holidays.
 */
final class Wear {
    private Wear() {}
    private static final Logger log = Logger.getLogger(Wear.class.getName());
    static final String[] ALL = {"santa", "nightcap", "party", "scarf", "lunar", "beanie", "pumpkin", "heart"}, NAMES = {"聖誕帽", "睡帽", "派對帽", "圍巾", "燈籠", "毛帽", "南瓜帽", "愛心髮箍"};
    /** pixels of the art for one of the pictures; how far down in it the middle of the brim is (the scarf: its middle; a lantern: its loop). From left to right it is in the middle. */
    private static final int ART = 6, BY = 46, SY = 32, LY = 4;
    /** the two lanterns: so far beside the middle of the brim (the turtle: closer), and below it */
    private static final double SIDE = 30, NEAR = 27, DOWN = 8;
    static volatile File dir = new File("ui/wear");

    // ------------------------------------------------------------ what it is now

    private static volatile String now = ""; private static volatile long asked = 0;
    /** The name of the thing, "" for nothing. */
    static String now() {
        long t = System.currentTimeMillis();
        if (t - asked > 1000 || t < asked) { asked = t; String w = NeuroCfg.get("Wear"), n = w == null || w.equals("auto") ? Bed.begun() ? "nightcap" : holiday() : w; n = java.util.Arrays.asList(ALL).contains(n) ? n : ""; if (!n.equals(now)) { now = n; Smooth.refresh(); } }
        return now;
    }
    /** A holiday, else a scarf when it is cold outside (Weather). */
    private static String holiday() { String h = today(Days.now()); return h.isEmpty() && Weather.cold() ? "scarf" : h; }
    /** Once in a second: the day may have changed. */
    static void tick() { now(); }
    static void put(String what) { NeuroCfg.setAndStore("Wear", what); asked = 0; now(); }
    /** The holidays. */
    static String today(Calendar c) {
        int day = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); List<String> l = Days.special(c);
        if (Memory.birthday(c) || Diary.feast(c)) return "party";
        if (day >= 1218 && day <= 1226) return "santa";
        if (day == 1231 || day == 101) return "party";
        if (l.contains("lunar")) return "lunar";
        if (l.contains("valentine")) return "heart";
        if (day >= 1025 && day <= 1031) return "pumpkin";
        return "";
    }

    // ------------------------------------------------------------ where the head is

    private static Map<String, float[]> heads = null;                      // "Neuron/shime1" -> x, y, degrees, and from there the neck (0 0: not to be seen); "...#b": the one behind, when both are in the picture
    private static synchronized float[] head(String picture) {
        if (heads == null) {
            Map<String, float[]> m = new HashMap<String, float[]>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(Wear.class.getResourceAsStream("/wear.tsv"), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) { String[] p = l.split("\t"); if (!l.startsWith("#") && p.length >= 6) m.put(p[0], new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4]), Float.parseFloat(p[5])}); }
            } catch (Throwable t) { log.log(Level.WARNING, "heads", t); }
            heads = m;
        }
        return heads.get(picture);
    }

    /** The turtle sits on her head: no place for a hat. */
    static boolean covered(Mascot m) { return m != null && !"Tuteling".equals(m.getImageSet()) && (HeadSeat.carried(m) || Songs.carries(m)); }

    // ------------------------------------------------------------ putting it on

    private static final Map<String, BufferedImage> art = new HashMap<String, BufferedImage>();
    private static BufferedImage art(String what) {
        synchronized (art) {
            if (art.containsKey(what)) return art.get(what);
            BufferedImage i = null;
            try { BufferedImage f = ImageIO.read(new File(dir, what + ".png")); i = new BufferedImage(f.getWidth(), f.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE); Graphics2D g = i.createGraphics(); g.drawImage(f, 0, 0, null); g.dispose(); } catch (Throwable t) { log.log(Level.WARNING, "wear " + what, t); }
            art.put(what, i); return i;
        }
    }
    /** half as large, every pixel the middle of four */
    private static BufferedImage half(BufferedImage a) {
        int w = a.getWidth() / 2, h = a.getHeight() / 2; int[] s = a.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferInt ? ((java.awt.image.DataBufferInt) a.getRaster().getDataBuffer()).getData() : null; int W = a.getWidth();
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE); int[] d = ((java.awt.image.DataBufferInt) o.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int p = y * 2 * W + x * 2, r = 0; for (int sh = 0; sh < 32; sh += 8) r |= ((s[p] >>> sh & 255) + (s[p + 1] >>> sh & 255) + (s[p + W] >>> sh & 255) + (s[p + W + 1] >>> sh & 255) + 2 >> 2) << sh; d[y * w + x] = r; }
        return o;
    }

    /** Draws it on g, where the picture has its corner at (ox, oy) and is scale times as large as the file. False: nothing to draw. */
    static boolean draw(Graphics2D g, String picture, boolean right, double width, double scale, double ox, double oy, String what) {
        boolean behind = !picture.endsWith("#b") && draw(g, picture + "#b", right, width, scale, ox, oy, what);
        float[] h = head(picture); if (h == null || what.isEmpty() || what.equals("scarf") && h[4] == 0) return behind;
        BufferedImage a = art(what); if (a == null) return false;
        boolean turtle = picture.startsWith("Tuteling"), scarf = what.equals("scarf"); if (turtle && scarf) return false;
        double big = scale * (turtle ? 0.56 : 1), per = ART, mid = a.getWidth() / 2.0 / ART;                       // per: pixels of the art for one of the pictures
        while (per / big > 1.9 && a.getWidth() > 32) { a = half(a); per /= 2; }
        AffineTransform t = new AffineTransform();
        t.translate(ox + (right ? width - h[0] * scale : h[0] * scale), oy + h[1] * scale);
        if (right) t.scale(-1, 1);
        t.rotate(Math.toRadians(h[2])); if (scarf) t.translate(h[3] * big, h[4] * big);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        if (what.equals("lunar")) {                                               // one at each side; they hang down, however she holds her head
            for (int d = -1; d <= 1; d += 2) { AffineTransform l = new AffineTransform(t); l.translate(d * (turtle ? NEAR : SIDE) * big, DOWN * big); l.rotate(Math.toRadians(-0.7 * h[2])); l.scale(-d * big / per, big / per); l.translate(-mid * per, -LY * per); g.drawImage(a, l, null); }
            return true;
        }
        double[] own = turtle ? turtle(what) : null;
        if (own != null) { t.translate(0, own[3] * scale); t.rotate(Math.toRadians(-own[2])); }
        t.scale(big / per, big / per); if (own != null) t.translate(-own[0] * per / ART, -own[1] * per / ART); else t.translate(-mid * per, -(scarf ? SY : BY) * per);
        g.drawImage(a, t, null);
        return true;
    }

    /** An umbrella over her, leaning on her shoulder: once before the picture itself, for the stick behind her, and once after it (front: only the cloth, which is nearer than her hair). Not for the turtle, not when two are in the picture or she lies. */
    static boolean umbrella(Graphics2D g, String picture, boolean right, double width, double scale, double ox, double oy, boolean front) {
        String who = picture.startsWith("Eviling") ? "Eviling" : picture.startsWith("Neuron") || picture.startsWith("Weuron") ? "Neuron" : null; float[] h = who == null ? null : head(picture);
        if (h == null || Math.abs(h[2]) > 32 || head(picture + "#b") != null) return false;
        BufferedImage a = front ? cloth(who) : art("umbrella_" + who); if (a == null) return false;
        double per = ART, wide = a.getWidth(); while (per / scale > 1.9 && a.getWidth() > 32) { a = half(a); per /= 2; } double w = wide / ART;
        AffineTransform t = new AffineTransform(); t.translate(ox + (right ? width - h[0] * scale : h[0] * scale), oy + h[1] * scale); if (right) t.scale(-1, 1);
        t.scale(scale, scale); t.rotate(Math.toRadians(UMB_TURN + 0.5 * h[2])); t.translate(UMB_X - w / 2, UMB_Y - UMB_MID); t.scale(1 / per, 1 / per);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); g.drawImage(a, t, null); return true;
    }
    /** The umbrella without its stick. */
    private static BufferedImage cloth(String who) {
        BufferedImage a = art("umbrella_" + who); if (a == null) return null;
        synchronized (art) {
            BufferedImage c = art.get("cloth_" + who); if (c != null) return c;
            c = new BufferedImage(a.getWidth(), a.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE); Graphics2D g = c.createGraphics(); g.drawImage(a, 0, 0, null);
            g.setComposite(java.awt.AlphaComposite.Clear); g.fillRect(0, 395, c.getWidth(), c.getHeight()); g.fillRect(311, 334, 50, 70); g.dispose(); art.put("cloth_" + who, c); return c;
        }
    }
    /** degrees; the point just under the cloth (so far down in the art) from the middle of the brim: high enough for the stick to be seen */
    static double UMB_TURN = 20, UMB_X = 14, UMB_Y = -18; private static final double UMB_MID = 55;

    /** The hats are drawn for a head held a little to the side. On the turtle they are turned straight and put on by the ends of the brim:
        the middle between them in the picture (x, y), degrees, how far below the place of the brim they are. The same numbers as in tools_src/hats/put_on.py. */
    private static double[] turtle(String what) {
        switch (what) {
            case "santa": return new double[]{262, 329, 7, 4};
            case "nightcap": return new double[]{264, 334, 7.2, 5};
            case "party": return new double[]{189, 292, 7.6, 1};
            case "beanie": return new double[]{265, 367, 7, 5};
            case "pumpkin": return new double[]{263, 368, 6.5, 5};
            case "heart": return new double[]{260, 354, 4.8, 7};
            default: return null;
        }
    }

    private static final Map<String, Integer> tall = new HashMap<String, Integer>();
    /** How far the hat stands out above her, in pixels of the screen; top: where she begins in the picture as it is drawn. */
    static int above(Mascot m, int top) { return Math.max(hat(m, top), roof(m, top)); }
    /** The same for the umbrella. */
    private static int roof(Mascot m, int top) {
        if (m == null || !Weather.umbrella() || covered(m)) return 0;
        String name = Petting.name(m.getImage()), who = name.startsWith("Eviling") ? "Eviling" : name.startsWith("Tuteling") ? null : "Neuron"; float[] h = who == null ? null : head(name);
        if (h == null || Math.abs(h[2]) > 32 || head(name + "#b") != null) return 0;
        BufferedImage a = art("umbrella_" + who); return a == null ? 0 : (int) Math.max(0, Math.round(top - (h[1] + UMB_Y - UMB_MID) * Songs.scaling()));
    }
    private static int hat(Mascot m, int top) {
        String what = now; if (what.isEmpty() || what.equals("scarf") || what.equals("lunar") || m == null || covered(m)) return 0;
        String name = Petting.name(m.getImage()); float[] h = head(name); if (h == null) return 0;
        float[] b = head(name + "#b"); double y = b == null ? h[1] : Math.min(h[1], b[1]); BufferedImage a = art(what); if (a == null) return 0;
        Integer t; synchronized (tall) { t = tall.get(what); if (t == null) { t = 0; search: for (int r = 0; r < a.getHeight(); r++) for (int c = 0; c < a.getWidth(); c++) if (a.getRGB(c, r) >>> 24 > 60) { t = BY - r / ART; break search; } tall.put(what, t); } }
        double[] own = name.startsWith("Tuteling") ? turtle(what) : null;
        double s = Songs.scaling(), up = (own != null ? (t - BY + own[1] / ART) * 0.56 - own[3] : t) * Math.max(0, Math.cos(Math.toRadians(h[2])));
        return (int) Math.max(0, Math.round(top - (y - up) * s));
    }

    /** A picture with it on; it is larger by ox and oy at the left and the top. */
    static final class Look {
        int[] src, px; int w, h, ox, oy; private Smooth.Worn whole;
        /** For the original way of drawing: the same as a picture of the engine. */
        synchronized Smooth.Worn whole() {
            if (whole == null) {
                BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE); System.arraycopy(px, 0, ((java.awt.image.DataBufferInt) b.getRaster().getDataBuffer()).getData(), 0, w * h);
                Smooth.Worn n = new Smooth.Worn(); n.image = b; n.ox = ox; n.oy = oy; n.w = w; n.h = h; whole = n;
            }
            return whole;
        }
    }
    /** Is there anything to put on her? */
    static boolean any(Mascot m) { return !now.isEmpty() || Weather.umbrella() && !Clones.isClone(m); }
    private static final Map<Object, Look> looks = new LinkedHashMap<Object, Look>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;
        @Override protected boolean removeEldestEntry(Map.Entry<Object, Look> e) { return size() > 260; }
    };
    private static final Pattern CARRIES = Pattern.compile("(?:Neuron|Eviling)/shime3[456]$");
    /** px: the picture, w x h, premultiplied. Null: as it is. Called while drawing. */
    static Look dress(Mascot m, MascotImage img, boolean right, int[] px, int w, int h) {
        String what = now; boolean wet = Weather.umbrella() && !Clones.isClone(m); if (what.isEmpty() && !wet || covered(m)) return null;
        Object key = java.util.Arrays.asList(System.identityHashCode(px), what, right, wet);
        synchronized (looks) {
            Look l = looks.get(key);
            if (l == null || l.src != px) {
                l = new Look(); l.src = px;
                try {
                    String name = Petting.name(img); double s = Songs.scaling(); int pad = (int) Math.ceil((wet ? 78 : 46) * s);
                    if (name.length() > 0 && head(name) != null) {
                        Look n = new Look(); n.ox = n.oy = pad; n.w = w + 2 * pad; n.h = h + pad;
                        BufferedImage o = new BufferedImage(n.w, n.h, BufferedImage.TYPE_INT_ARGB_PRE); int[] d = ((java.awt.image.DataBufferInt) o.getRaster().getDataBuffer()).getData();
                        Graphics2D g = o.createGraphics(); boolean any = wet && umbrella(g, name, right, w, s, pad, pad, false), roof = any;
                        if (any) { BufferedImage self = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE); System.arraycopy(px, 0, ((java.awt.image.DataBufferInt) self.getRaster().getDataBuffer()).getData(), 0, w * h); g.drawImage(self, pad, pad, null); }
                        else for (int y = 0; y < h; y++) System.arraycopy(px, y * w, d, (y + pad) * n.w + pad, w);
                        any |= !what.isEmpty() && draw(g, name, right, w, s, pad, pad, what); if (roof) umbrella(g, name, right, w, s, pad, pad, true);
                        if (any && CARRIES.matcher(name).find()) {                     // the window she carries is in front of a corner of her: also of the hat
                            int cx = pad + (int) Math.round(55 * s), cy = pad + (int) Math.round(57 * s); g.setComposite(java.awt.AlphaComposite.Clear); g.fillRect(right ? n.w - cx : 0, 0, cx, cy);
                        }
                        g.dispose();
                        if (any) { n.src = px; n.px = d; l = n; }
                    }
                } catch (Throwable t) { log.log(Level.WARNING, "dress", t); }
                looks.put(key, l);
            }
            return l.px == null ? null : l;
        }
    }

    // ------------------------------------------------------------ by word

    private static final Pattern[] WISH = {
        Pattern.compile("(?:聖誕|圣诞|耶誕)帽|santa hat|サンタ帽|산타 ?모자", Pattern.CASE_INSENSITIVE), Pattern.compile("睡帽|night ?cap|sleeping (?:hat|cap)|ナイトキャップ|수면 ?모자|나이트캡", Pattern.CASE_INSENSITIVE), Pattern.compile("(?:派對|生日)帽|party hat|パーティー?帽|파티 ?모자", Pattern.CASE_INSENSITIVE),
        Pattern.compile("圍巾|围巾|scarf|マフラー|목도리", Pattern.CASE_INSENSITIVE), Pattern.compile("燈籠|lanterns?|提灯|ランタン|ちょうちん|등롱|초롱", Pattern.CASE_INSENSITIVE), Pattern.compile("毛線?帽|beanie|woolly hat|ニット帽|비니", Pattern.CASE_INSENSITIVE), Pattern.compile("南瓜(?:帽|頭)|pumpkin(?: hat| head)?|かぼちゃ(?:の)?帽子?|カボチャ(?:の)?帽子?|호박 ?모자", Pattern.CASE_INSENSITIVE),
        Pattern.compile("(?:愛心|心心)(?:的)?髮箍|heart headband|ハートのカチューシャ|하트 ?머리띠", Pattern.CASE_INSENSITIVE)},
        VERB = {Pattern.compile("戴|穿|換|put on|wear|かぶって|つけて|써|쓰고|껴|입어", Pattern.CASE_INSENSITIVE), Pattern.compile("(?:脫|拿|摘)(?:掉|下來?)?.{0,4}(?:帽子?|圍巾|髮箍|燈籠)|(?:帽子?|圍巾|髮箍|燈籠).{0,3}(?:脫|拿|摘)(?:掉|下)|take (?:off )?(?:the |your )?(?:hat|cap|scarf|headband|lanterns?)(?: off)?|帽子(?:を)?(?:脱|とっ)|모자 (?:벗|빼)", Pattern.CASE_INSENSITIVE)};
    /** The name of a thing, "none", or null. */
    static String wish(String text) {
        if (text == null || text.length() > 40) return null;
        String s = S2T.convert(When.half(text));
        if (VERB[1].matcher(s).find()) return "none";
        if (!VERB[0].matcher(s).find() || Pattern.compile("不要|別|don'?t|我(?:戴|要戴|今天|昨天|買)", Pattern.CASE_INSENSITIVE).matcher(s).find()) return null;
        for (int i = 0; i < WISH.length; i++) if (WISH[i].matcher(s).find()) return ALL[i];
        return null;
    }
    static void command(Intent in, Mascot m) { String w = wish(in.text); if (w != null) chosen(w, m); }
    static void chosen(String w, Mascot m) { put(w); if (m != null) Brain.sayCategory(m, w.equals("none") || w.equals("auto") && now().isEmpty() ? "wear.off" : "wear.on", true); }
}
