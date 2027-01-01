package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.win.SmoothWindow;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * A file is dropped on one of them: she looks at its name, says something about it, and hands back a little paper. Only the name is looked at. The file is not opened, moved, copied, deleted or sent anywhere:
 * the drop is only ever taken as a "copy", so that Explorer leaves the file where it is, and nothing is copied.
 */
public final class Drop {
    private Drop() {}
    private static final Logger log = Logger.getLogger(Drop.class.getName());
    static volatile java.util.function.Consumer<String> told = null;
    private static void tell(String s) { log.fine(s); java.util.function.Consumer<String> c = told; if (c != null) c.accept(s); }

    static boolean on() { return NeuroCfg.on("FileDrop"); }

    /** Every new mascot: her window takes files. */
    public static void accept(final Mascot m, Component c) {
        try {
            new DropTarget(c, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
                @Override public void dragEnter(DropTargetDragEvent e) { if (!files(e)) return; Brain.later(0, () -> looks(m)); }
                @Override public void dragOver(DropTargetDragEvent e) { files(e); }
                @Override public void dragExit(DropTargetEvent e) { }
                @Override public void drop(DropTargetDropEvent e) {
                    List<String> names = null;
                    try {
                        if (on() && e.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && (e.getSourceActions() & DnDConstants.ACTION_COPY) != 0) {
                            e.acceptDrop(DnDConstants.ACTION_COPY);
                            names = new ArrayList<String>();
                            for (Object f : (List<?>) e.getTransferable().getTransferData(DataFlavor.javaFileListFlavor)) names.add(((File) f).isDirectory() ? ((File) f).getName() + "/" : ((File) f).getName());
                        }
                    } catch (Throwable t) { log.log(Level.FINE, "drop", t); }
                    if (names == null) { e.rejectDrop(); return; }
                    e.dropComplete(true);
                    final List<String> l = names; Brain.later(0, () -> got(m, l));
                }
            }, true);
        } catch (Throwable t) { log.log(Level.FINE, "drop target", t); }
    }
    private static boolean files(DropTargetDragEvent e) {
        boolean ok = on() && e.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && (e.getSourceActions() & DnDConstants.ACTION_COPY) != 0;
        if (ok) e.acceptDrag(DnDConstants.ACTION_COPY); else e.rejectDrag();
        return ok;
    }
    private static void looks(Mascot m) { if (!Brain.left(m) && Brain.onFloor(m) && Brain.interruptible(m)) Brain.actNow(m, "Tuteling".equals(Brain.base(m.getImageSet())) ? "StandUp" : "SitAndFaceMouse"); }

    // ------------------------------------------------------------ what it is, by its name

    private static final Object[][] KINDS = {
        {"picture", "png jpe?g gif bmp webp svg psd clip kra tiff? heic ico avif"}, {"music", "mp3 wav flac m4a ogg aac wma opus mid mp2 ape"}, {"video", "mp4 mkv avi mov wmv webm flv ts m4v"},
        {"sheet", "xlsx? csv ods numbers"}, {"slides", "pptx? odp key"}, {"code", "py java js ts jsx tsx c h cpp hpp cs go rs rb php lua sh bat ps1 html? css json ya?ml xml sql ipynb kt swift toml ini"},
        {"zip", "zip rar 7z tar gz iso xz"}, {"program", "exe msi apk jar dll"}, {"link", "lnk url"}, {"text", "docx? pdf txt md rtf odt epub hwp pages tex"}};
    private static final Pattern FINAL = Pattern.compile("最終|最终|最後版|完成版|真的.{0,3}(?:最後|完成)|final|最終版|최종|_v\\d{1,2}\\b|修正版|\\((?:1|2|3)\\)", Pattern.CASE_INSENSITIVE), HER = Pattern.compile("neuro|妞若|牛肉|ニューロ|뉴로", Pattern.CASE_INSENSITIVE), EVIL = Pattern.compile("evil|艾薇|イビル|イーブル|이블", Pattern.CASE_INSENSITIVE);
    static String kind(List<String> names) {
        if (names.isEmpty()) return "other";
        if (names.size() >= 4) return "many";
        String n = names.get(0);
        if (n.endsWith("/")) return "folder";
        if (HER.matcher(n).find() || EVIL.matcher(n).find()) return "us";
        int dot = n.lastIndexOf('.'); String ext = dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT), k = "other";
        for (Object[] x : KINDS) for (String e : ((String) x[1]).split(" ")) if (ext.matches(e)) k = (String) x[0];
        return FINAL.matcher(n).find() && !k.matches("program|link|zip|music|video") ? "final" : k;
    }

    static void got(final Mascot m, List<String> names) {
        if (Brain.left(m)) return;
        Diary.count("file");
        final String k = kind(names); tell("got " + k + " " + names.size());
        Brain.touch(Brain.life(m)); Brain.life(m).cooldownUntil = 0;
        String n = names.isEmpty() ? "" : names.get(0); int dot = n.lastIndexOf('.'); String ext = k.equals("folder") ? "" : names.size() >= 4 ? "x" + names.size() : dot < 0 || n.length() - dot > 6 ? "" : n.substring(dot + 1).toUpperCase(Locale.ROOT);
        new Paper(m, k, ext).start();
        if (Brain.onFloor(m) && !Brain.contact(Brain.behaviorName(m)) && !Songs.sings(m)) Brain.actNow(m, "Tuteling".equals(Brain.base(m.getImageSet())) ? "StandUp" : "SitAndFaceMouse");
        Brain.later(550, () -> { if (!Brain.sayCategory(m, "drop." + k, true)) Brain.sayCategory(m, "drop.other", true); });
    }

    // ------------------------------------------------------------ the little paper

    /** Comes down to her, stays over her head while she looks, and flies back up. For the film of the tests: what is seen now ({image, x, y}). */
    static volatile Object[] seen = null;
    private static final class Paper extends Thread {
        final Mascot m; final BufferedImage im; TranslucentWindow w; SmoothWindow s;
        Paper(Mascot m, String kind, String ext) { super("NeuroPaper"); setDaemon(true); this.m = m; im = draw(kind, ext, Math.max(0.6, Songs.scaling())); }
        @Override public void run() {
            try {
                if (!Bubble.mockUnseen) { w = NativeFactory.getInstance().newTranslucentWindow(); s = SmoothWindow.of(w); if (s != null) { s.ghost(); w.setAlwaysOnTop(true); } }
                long t0 = System.currentTimeMillis(); double big = Songs.scaling(); boolean first = true; double sx = Double.NaN, sy = 0;
                for (long t; (t = System.currentTimeMillis() - t0) < 3400 && !Brain.left(m); Thread.sleep(16)) {
                    java.awt.Rectangle b = Smooth.bounds(m); Point a = m.getAnchor(); boolean turtle = "Tuteling".equals(Brain.base(m.getImageSet()));
                    int w0 = Bubble.workArea(a) == null ? Integer.MAX_VALUE : Bubble.workArea(a).x + Bubble.workArea(a).width; double side = b.getCenterX() + 90 * big > w0 ? -1 : 1, top = a.y - (turtle ? 8 : 30) * big, x = b.getCenterX() + side * (turtle ? 62 : 68) * big;       // beside her: what she says is above her
                    if (Double.isNaN(sx)) { sx = x; sy = top; } sx += (x - sx) * 0.25; sy += (top - sy) * 0.25;
                    double up = 0, al = 1;
                    if (t < 380) { double f = t / 380.0; up = (1 - f) * (1 - f) * 46 * big; al = Math.min(1, f * 1.6); }
                    else if (t > 2850) { double f = (t - 2850) / 550.0; up = f * f * 70 * big; al = Math.max(0, 1 - f * 1.15); }
                    else up = Math.sin((t - 380) / 310.0) * 2.2 * big;
                    int X = (int) Math.round(sx - im.getWidth() / 2.0), Y = (int) Math.round(sy - im.getHeight() - up);
                    seen = new Object[]{im, X, Y, al};
                    if (s != null) { s.present(((DataBufferInt) im.getRaster().getDataBuffer()).getData(), im.getWidth(), im.getHeight(), X, Y, (int) (al * 255)); if (first) { first = false; w.asComponent().setBounds(X + SmoothWindow.shift, Y, im.getWidth(), im.getHeight()); w.asComponent().setVisible(true); } }
                }
            } catch (InterruptedException e) { } catch (Throwable t) { log.log(Level.FINE, "paper", t); }
            seen = null; if (s != null) s.close(); if (w != null) try { w.dispose(); } catch (Throwable t) { log.log(Level.FINE, "close", t); }
        }
    }
    private static Color of(String k) {
        switch (k) { case "picture": case "us": return new Color(0xF0, 0x7C, 0xA6); case "music": return new Color(0x9A, 0x7C, 0xE6); case "video": return new Color(0xE0, 0x5A, 0x5A); case "sheet": return new Color(0x4C, 0xB0, 0x7A); case "slides": return new Color(0xE8, 0x90, 0x48);
            case "code": return new Color(0x3C, 0x4A, 0x66); case "zip": case "many": return new Color(0xC8, 0x9A, 0x4A); case "program": return new Color(0x5A, 0x6A, 0x86); case "link": return new Color(0x4A, 0xA6, 0xC8); default: return new Color(0x5A, 0x86, 0xD8); }
    }
    static BufferedImage draw(String kind, String ext, double k) {
        int W = (int) Math.ceil(44 * k), H = (int) Math.ceil(52 * k); BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB_PRE); Graphics2D g = im.createGraphics(); g.scale(k, k);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Color c = of(kind), ink = new Color(0x4A, 0x38, 0x52); g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (kind.equals("folder")) {
            Path2D b = new Path2D.Double(); b.moveTo(4, 14); b.lineTo(4, 40); b.quadTo(4, 43, 7, 43); b.lineTo(37, 43); b.quadTo(40, 43, 40, 40); b.lineTo(40, 18); b.quadTo(40, 15, 37, 15); b.lineTo(21, 15); b.lineTo(17, 10); b.lineTo(7, 10); b.quadTo(4, 10, 4, 14); b.closePath();
            g.setColor(new Color(0xF2, 0xC0, 0x58)); g.fill(b); g.setColor(new Color(0xFF, 0xD9, 0x82)); g.fillRoundRect(5, 21, 34, 21, 5, 5); g.setColor(ink); g.draw(b);
        } else {
            if (kind.equals("many")) { g.translate(4, -3); page(g, new Color(0xE8, 0xE2, 0xEE), ink); g.translate(-4, 3); g.translate(-2, 2); }
            page(g, Color.WHITE, ink); g.setColor(c); g.fillRoundRect(6, 27, 32, 14, 5, 5);
            if (!ext.isEmpty()) { Font f = new Font("Segoe UI", Font.BOLD, 20).deriveFont(ext.length() > 4 ? 8f : ext.length() > 3 ? 9.4f : 11f); g.setFont(f); g.setColor(Color.WHITE); g.drawString(ext, 22 - g.getFontMetrics().stringWidth(ext) / 2f, 34 + f.getSize2D() * 0.36f); }
            g.setColor(new Color(0xC9, 0xC0, 0xD4)); g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.drawLine(12, 15, 21, 15); g.drawLine(12, 21, 30, 21);
        }
        g.dispose(); return im;
    }
    private static void page(Graphics2D g, Color fill, Color ink) {
        Path2D b = new Path2D.Double(); b.moveTo(7, 9); b.quadTo(7, 6, 10, 6); b.lineTo(27, 6); b.lineTo(36, 15); b.lineTo(36, 44); b.quadTo(36, 47, 33, 47); b.lineTo(10, 47); b.quadTo(7, 47, 7, 44); b.closePath();
        g.setColor(fill); g.fill(b); Path2D e = new Path2D.Double(); e.moveTo(27, 6); e.lineTo(27, 12); e.quadTo(27, 15, 30, 15); e.lineTo(36, 15); e.closePath(); g.setColor(new Color(0xDD, 0xD4, 0xE6)); g.fill(e); g.setColor(ink); g.draw(b); g.draw(e);
    }
}
