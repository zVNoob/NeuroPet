package com.group_finity.mascot.platform.win;

import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.platform.TranslucentWindow;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JWindow;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * An implementation of {@link TranslucentWindow} that is specialized for Windows,
 * preserving NeuroPet's SmoothWindow and WindowAlpha hooks.
 */
public class WindowsTranslucentWindow extends JWindow implements TranslucentWindow {
    private static final long serialVersionUID = 1L;
    private BufferedImage image;
    private int alpha = 255;
    private volatile boolean smooth = false;

    public WindowsTranslucentWindow() {
        super();

        setContentPane(new JPanel() {
            private static final long serialVersionUID = 1L;
            @Override
            protected void paintComponent(final Graphics g) {
                super.paintComponent(g);
                if (smooth || image == null) {
                    return;
                }
                if (alpha < 255 && g instanceof Graphics2D g2d) {
                    g2d.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha / 255f));
                }
                g.drawImage(image, 0, 0, null);
            }
        });
        setBackground(new Color(0, 0, 0, 0));
        setLayout(new BorderLayout());
    }

    @Override
    public String paramString() {
        return "hashCode=" + hashCode() +
                ",x=" + getX() +
                ",y=" + getY() +
                ",width=" + getWidth() +
                ",height=" + getHeight();
    }

    @Override
    protected void addImpl(final Component comp, final Object constraints, final int index) {
        super.addImpl(comp, constraints, index);
        if (comp instanceof JComponent jComp) {
            jComp.setOpaque(false);
        }
    }

    @Override
    public void paint(final Graphics g) {
        if (smooth) {
            return;
        }
        if (g instanceof Graphics2D g2d) {
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        }
        super.paint(g);
    }

    @Override
    public boolean contains(int x, int y) {
        if (NeuroExtras.isClickThrough()) {
            return false;
        }
        if (image != null && super.contains(x, y) &&
                x >= 0 && x < image.getWidth() && y >= 0 && y < image.getHeight()) {
            return (image.getRGB(x, y) & 0xff000000) >>> 24 > 0;
        }
        return false;
    }

    @Override
    public Component asComponent() {
        return this;
    }

    @Override
    public void setImage(final BufferedImage image) {
        this.image = image;
    }

    public int getAlpha() {
        return alpha;
    }

    public void setAlpha(final int alpha) {
        this.alpha = alpha;
    }

    public void setSmooth(final boolean smooth) {
        this.smooth = smooth;
    }

    @Override
    public void updateImage() {
        validate();
        repaint();
    }
}
