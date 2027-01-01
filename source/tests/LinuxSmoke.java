package com.group_finity.mascot.neuro;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.generic.GenericNativeFactory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.SystemTray;
import java.awt.Window;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.X11;
import com.sun.jna.ptr.IntByReference;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/** Linux/X11 smoke test. Uses synthetic artwork, no release assets or network. */
public final class LinuxSmoke {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private interface ShapeQuery extends Library {
        Pointer XShapeGetRectangles(X11.Display display, X11.Window window, int kind,
                IntByReference count, IntByReference ordering);
    }

    private static int shapeRectangles(Window window, int kind) {
        ShapeQuery shape = Native.load("Xext", ShapeQuery.class);
        X11.Display display = X11.INSTANCE.XOpenDisplay(null);
        check(display != null, "X11 display required");
        try {
            IntByReference count = new IntByReference();
            Pointer result = shape.XShapeGetRectangles(display,
                    new X11.Window(Native.getWindowID(window)), kind, count, new IntByReference());
            if (result != null) X11.INSTANCE.XFree(result);
            return count.getValue();
        } finally {
            X11.INSTANCE.XCloseDisplay(display);
        }
    }

    private static void checkMask(Window window, boolean visible) throws InterruptedException {
        // Separate X connections may process the queued XShape update slightly later.
        int count = -1;
        for (int i = 0; i < 20; i++) {
            count = shapeRectangles(window, 2);
            if ((visible && count > 0) || (!visible && count == 0)) break;
            Thread.sleep(25);
        }
        check(visible ? count > 0 : count == 0, "incorrect native input mask: " + count);
        check(shapeRectangles(window, 0) == 1, "visible bounding shape must stay rectangular");
    }

    public static void main(String[] args) throws Exception {
        try {
            check(!Desktop.WIN, "requires Linux");
            if (args.length == 0) {
                NativeFactory factory = NativeFactory.getInstance();
                check(factory instanceof GenericNativeFactory, "Linux must select generic desktop");
                factory.getEnvironment().init();
                check(factory.getEnvironment().getScreen().getWidth() > 0, "screen bounds");

                BufferedImage sprite = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = sprite.createGraphics();
                g.setColor(Color.RED);
                g.fillRect(8, 8, 16, 16);
                g.dispose();
                TranslucentWindow window = factory.newTranslucentWindow();
                try {
                    window.asComponent().setBounds(10, 10, 32, 32);
                    window.setAlwaysOnTop(true);
                    window.setImage(sprite);
                    window.asComponent().setVisible(true);
                    window.updateImage();
                    javax.swing.SwingUtilities.invokeAndWait(() -> {});
                    check(window.asComponent().isShowing(), "sprite window must be shown");
                    // The X server can asynchronously reassign a window to the
                    // monitor at its new coordinates after it is mapped.
                    boolean alpha = false;
                    for (int i = 0; i < 25; i++) {
                        Thread.sleep(50);
                        window.updateImage();
                        javax.swing.SwingUtilities.invokeAndWait(() -> {});
                        alpha = ((Window)window.asComponent()).getGraphicsConfiguration().isTranslucencyCapable();
                        if (alpha && i >= 5) break;
                    }
                    check(alpha, "sprite window requires an ARGB-capable visual");
                    checkMask((Window)window.asComponent(), true);
                    BufferedImage painted = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D paint = painted.createGraphics();
                    window.asComponent().paint(paint);
                    paint.dispose();
                    Color color = new Color(painted.getRGB(16, 16), true);
                    check(color.getRed() > 150 && color.getAlpha() > 200,
                            "sprite paint must retain red colour: " + color);
                    check((painted.getRGB(1, 1) >>> 24) == 0,
                            "sprite paint must preserve a transparent background");
                    // Some animations deliberately contain an entirely transparent frame.
                    // It must not enter JNA's empty X11 mask path or leave a stale sprite.
                    BufferedImage blank = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                    window.setImage(blank);
                    window.updateImage();
                    javax.swing.SwingUtilities.invokeAndWait(() -> {});
                    check(((Window)window.asComponent()).getShape() == null,
                            "blank frame must not reshape the visible window");
                    checkMask((Window)window.asComponent(), false);
                    window.setImage(sprite);
                    window.asComponent().setVisible(true);
                    window.updateImage();
                    javax.swing.SwingUtilities.invokeAndWait(() -> {});
                    check(window.asComponent().isShowing(), "visible sprite must return after blank frame");
                    // XWayland Robot can read the composite background instead of our window;
                    // inspect the actual drawing and shape without sampling unrelated desktop pixels.
                    check(((Window)window.asComponent()).getShape() == null,
                            "visible frame must not reshape the visible window");
                    checkMask((Window)window.asComponent(), true);
                } finally {
                    window.dispose();
                }
                if (!SystemTray.isSupported()) {
                    Method tray = Main.class.getDeclaredMethod("createTrayIcon");
                    tray.setAccessible(true);
                    tray.invoke(Main.getInstance()); // no tray must not abort startup
                }
            }
            check(!Ollama.bundled(), "no Windows executable");
            check(!LiveVoice.installed(), "no bundled Windows Python");
            check(!Addon.EAR.installed(), "no Windows speech recognition");
            AtomicBoolean done = new AtomicBoolean(false);
            Addon.MODEL.install(() -> done.set(true));
            check(done.get(), "Windows installer refused synchronously");
            done.set(false);
            Addon.EYE.install(() -> done.set(true));
            check(done.get() && !Addon.EYE.installed(), "screen-capture add-on refused on Linux");
            done.set(false);
            Updater.install(null, () -> done.set(true));
            check(done.get(), "Windows updater refused synchronously");
            check(Desktop.screenshotBase64(256, null) == null, "screen capture must fail closed");
            System.out.println(args.length == 0 ? "Linux desktop smoke passed" : "Linux headless safety smoke passed");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
