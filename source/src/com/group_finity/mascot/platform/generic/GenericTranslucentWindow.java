package com.group_finity.mascot.platform.generic;

import com.group_finity.mascot.neuro.LinuxWindowAlpha;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.WindowUtils;
import com.sun.jna.platform.unix.X11;
import com.sun.jna.ptr.IntByReference;

import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Generic desktop renderer, derived from Shimeji-ee.
 * Linux/XWayland uses AWT's own transparent drawing and native XShape input handling.
 */
class GenericTranslucentWindow extends JWindow implements TranslucentWindow {
    private static final long serialVersionUID = 1L;
    private volatile BufferedImage image;
    private final JPanel panel;
    private float alpha = 1.0f;
    private BufferedImage shapedFrame;
    private long shapedWindow;
    private final AtomicBoolean frameQueued = new AtomicBoolean();

    GenericTranslucentWindow() {
        super(WindowUtils.getAlphaCompatibleGraphicsConfiguration());
        setBackground(new Color(0, 0, 0, 0));
        getRootPane().setOpaque(false);
        getRootPane().setDoubleBuffered(false);
        getLayeredPane().setOpaque(false);
        getLayeredPane().setDoubleBuffered(false);
        panel = new JPanel() {
            private static final long serialVersionUID = 1L;
            @Override
            protected void paintComponent(final Graphics g) {
                Graphics2D copy = (Graphics2D) g.create();
                try {
                    BufferedImage current = image;
                    if (current != null) {
                        copy.setComposite(AlphaComposite.Src);
                        copy.drawImage(current, 0, 0, getWidth(), getHeight(), null);
                    }
                } finally {
                    copy.dispose();
                }
            }
        };
        panel.setOpaque(false);
        panel.setDoubleBuffered(false);
        setContentPane(panel);
        addPropertyChangeListener("graphicsConfiguration", e -> updateImage());
    }

    public void setAlpha(final float alpha) {
        if (getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(
                GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
            setOpacity(alpha);
        }
        this.alpha = alpha;
    }

    public float getAlpha() { return alpha; }
    @Override public Component asComponent() { return this; }
    @Override public String toString() {
        return "LayeredWindow[hashCode=" + hashCode() + ",bounds=" + getBounds() + "]";
    }
    public BufferedImage getImage() { return image; }
    @Override public void setImage(final BufferedImage image) {
        this.image = image;
    }

    private interface ShapeInput extends Library {
        boolean XShapeQueryExtension(X11.Display display, IntByReference event, IntByReference error);
        boolean XShapeQueryVersion(X11.Display display, IntByReference major, IntByReference minor);
        void XShapeCombineRectangles(X11.Display display, X11.Window window,
                int kind, int x, int y, Pointer rectangles, int count, int operation, int ordering);
    }

    private static final class InputMask {
        static final ShapeInput SHAPE;
        static final X11.Display DISPLAY;
        static {
            ShapeInput api = null;
            X11.Display display = null;
            try {
                api = Native.load("Xext", ShapeInput.class);
                display = X11.INSTANCE.XOpenDisplay(null);
                IntByReference major = new IntByReference(), minor = new IntByReference();
                if (display == null ||
                        !api.XShapeQueryExtension(display, new IntByReference(), new IntByReference()) ||
                        !api.XShapeQueryVersion(display, major, minor) ||
                        (major.getValue() == 1 && minor.getValue() < 1)) {
                    if (display != null) X11.INSTANCE.XCloseDisplay(display);
                    display = null;
                    api = null;
                }
            } catch (RuntimeException | LinkageError ignored) {
                if (display != null) X11.INSTANCE.XCloseDisplay(display);
                display = null;
                api = null;
            }
            SHAPE = api;
            DISPLAY = display;
        }
        static void apply(long window, BufferedImage image, int width, int height) {
            if (SHAPE == null || DISPLAY == null || width > 32767 || height > 32767 ||
                    width <= 0 || height <= 0) return;
            List<Rectangle> runs = new ArrayList<>();
            for (int y = 0; y < height; y++) {
                int row = y * image.getHeight() / height;
                int x = 0;
                while (x < width) {
                    while (x < width && (image.getRGB(x * image.getWidth() / width, row) >>> 24) == 0) x++;
                    int start = x;
                    while (x < width && (image.getRGB(x * image.getWidth() / width, row) >>> 24) != 0) x++;
                    if (x > start) runs.add(new Rectangle(start, y, x - start, 1));
                }
            }
            Memory rectangles = runs.isEmpty() ? null : new Memory(runs.size() * 8L);
            for (int i = 0; i < runs.size(); i++) {
                Rectangle r = runs.get(i);
                long offset = i * 8L;
                rectangles.setShort(offset, (short) r.x);
                rectangles.setShort(offset + 2, (short) r.y);
                rectangles.setShort(offset + 4, (short) r.width);
                rectangles.setShort(offset + 6, (short) r.height);
            }
            SHAPE.XShapeCombineRectangles(DISPLAY, new X11.Window(window), 2, 0, 0,
                    rectangles, runs.size(), 0, 0);
            X11.INSTANCE.XFlush(DISPLAY);
        }
    }

    @Override public void updateImage() {
        if (frameQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                frameQueued.set(false);
                BufferedImage frame = image;
                if (frame == null || !isDisplayable()) return;
                LinuxWindowAlpha.ensure(this);
                long window = Native.getWindowID(this);
                if (shapedFrame != frame || shapedWindow != window) {
                    InputMask.apply(window, frame, getWidth(), getHeight());
                    shapedFrame = frame;
                    shapedWindow = window;
                }
                panel.repaint();
            });
        }
    }
}
