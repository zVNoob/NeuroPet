package com.group_finity.mascot;

import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.animation.Hotspot;
import com.group_finity.mascot.behavior.Behavior;
import com.group_finity.mascot.behavior.BehaviorExecutionException;
import com.group_finity.mascot.behavior.UserBehavior;
import com.group_finity.mascot.config.BehaviorInstantiationException;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.MascotEnvironment;
import com.group_finity.mascot.image.MascotImage;
import com.group_finity.mascot.menu.MenuScroller;
import com.group_finity.mascot.neuro.Smooth;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.sound.Sounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.Clip;
import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Represents an instance of a mascot character in the desktop environment.
 * Preserves NeuroPet's {@link Smooth}, {@link com.group_finity.mascot.neuro.Petting},
 * {@link com.group_finity.mascot.neuro.Brain}, {@link com.group_finity.mascot.neuro.Ledges},
 * {@link com.group_finity.mascot.neuro.Hide}, {@link com.group_finity.mascot.neuro.Cookie},
 * {@link com.group_finity.mascot.neuro.Props}, {@link com.group_finity.mascot.neuro.Drop},
 * and {@link com.group_finity.mascot.win.WindowAlpha} hooks on the JDK 25 engine.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public class Mascot {
    private static final Logger log = LoggerFactory.getLogger(Mascot.class);

    private static final AtomicInteger lastId = new AtomicInteger();

    private final int id;
    private String imageSet;
    private final MascotEnvironment environment = new MascotEnvironment(this);
    private TranslucentWindow window;
    private Manager manager = null;
    private Point anchor = new Point(0, 0);
    private MascotImage image = null;
    private boolean lookRight = false;
    private Behavior behavior = null;
    private int time = 0;
    private boolean animating = true;
    private boolean paused = false;
    private boolean dragging = false;
    private String sound = null;
    protected DebugWindow debugWindow = null;
    private final List<String> affordances = new ArrayList<>(5);
    private final List<Hotspot> hotspots = new ArrayList<>(5);
    private final ReadWriteLock hotspotLock = new ReentrantReadWriteLock();
    private final ReadWriteLock imageFieldLock = new ReentrantReadWriteLock();
    private boolean hotspotClicked = false;
    private Point cursor = null;
    private Point prevImageAnchor;
    private Dimension prevImageSize;
    private Map<String, Object> variables;
    private boolean needsRepaint = false;
    private int neuroTroubles = 0;

    public Mascot(final String imageSet) {
        id = lastId.incrementAndGet();
        this.imageSet = imageSet;

        log.info("Created mascot \"{}\" with image set \"{}\"", this, imageSet);

        Runnable createWin = () -> {
            window = NativeFactory.getInstance().newTranslucentWindow();
            window.setAlwaysOnTop(true);

            final Component windowComponent = window.asComponent();
            windowComponent.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent e) {
                    Mascot.this.mousePressed(e);
                }

                @Override
                public void mouseReleased(final MouseEvent e) {
                    Mascot.this.mouseReleased(e);
                }
            });
            com.group_finity.mascot.neuro.Drop.accept(this, windowComponent);
            windowComponent.addMouseMotionListener(new MouseMotionListener() {
                @Override
                public void mouseMoved(final MouseEvent e) {
                    MouseEvent me = Smooth.inPicture(Mascot.this, e);
                    if (paused) {
                        refreshCursor(false);
                    } else if (isHotspotClicked()) {
                        setCursorPosition(me.getPoint());
                    } else {
                        refreshCursor(me.getPoint());
                    }
                }

                @Override
                public void mouseDragged(final MouseEvent e) {
                    MouseEvent me = Smooth.inPicture(Mascot.this, e);
                    if (paused) {
                        refreshCursor(false);
                    } else if (isHotspotClicked()) {
                        setCursorPosition(me.getPoint());
                    } else {
                        refreshCursor(me.getPoint());
                    }
                }
            });
        };
        if (SwingUtilities.isEventDispatchThread()) {
            createWin.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(createWin);
            } catch (InterruptedException | InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Override
    public String toString() {
        return "mascot" + id;
    }

    private void mousePressed(final MouseEvent event) {
        if (SwingUtilities.isLeftMouseButton(event) && com.group_finity.mascot.neuro.Hide.click(this)) {
            return;
        }
        if (SwingUtilities.isLeftMouseButton(event)) {
            com.group_finity.mascot.neuro.Brain.beforeMousePressed(this);
        }
        if (!isPaused() && getBehavior() != null) {
            try {
                synchronized (engineLock()) {
                    getBehavior().mousePressed(Smooth.inPicture(this, event));
                }
            } catch (final BehaviorExecutionException e) {
                log.error("Severe error in mouse press handler for mascot \"{}\"", this, e);
                Main.showError(Main.getInstance().getLanguageBundle().getString("SevereShimejiErrorErrorMessage"), e);
                dispose();
            }
        }
        if (SwingUtilities.isLeftMouseButton(event)) {
            com.group_finity.mascot.neuro.Brain.onMousePressed(this);
        }
    }

    private void mouseReleased(final MouseEvent event) {
        boolean neuroClick = SwingUtilities.isLeftMouseButton(event) && !event.isPopupTrigger()
                && com.group_finity.mascot.neuro.Brain.onMouseReleased(this);
        if (event.isPopupTrigger() && !com.group_finity.mascot.neuro.Cookie.inHand()
                && !com.group_finity.mascot.neuro.Props.inHand()) {
            SwingUtilities.invokeLater(() -> showPopup(event.getX(), event.getY()));
        } else if (!isPaused() && getBehavior() != null) {
            try {
                synchronized (engineLock()) {
                    getBehavior().mouseReleased(Smooth.inPicture(this, event));
                }
            } catch (final BehaviorExecutionException e) {
                log.error("Severe error in mouse release handler for mascot \"{}\"", this, e);
                Main.showError(Main.getInstance().getLanguageBundle().getString("SevereShimejiErrorErrorMessage"), e);
                dispose();
            }
        }
        if (neuroClick) {
            com.group_finity.mascot.neuro.Brain.afterClick(this);
        }
    }

    private void showPopup(final int x, final int y) {
        JPopupMenu popup = neuroPopup();
        window.asComponent().requestFocus();
        popup.show(window.asComponent(), x, y);
    }

    private JPopupMenu neuroPopup() {
        final JPopupMenu popup = new JPopupMenu();
        final ResourceBundle languageBundle = Main.getInstance().getLanguageBundle();
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                setAnimating(true);
            }

            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                setAnimating(false);
            }
        });

        JMenuItem increaseMenu = new JMenuItem(languageBundle.getString("CallAnother"));
        increaseMenu.addActionListener(event -> Main.getInstance().createMascot(imageSet));

        JMenuItem disposeMenu = new JMenuItem(languageBundle.getString("Dismiss"));
        disposeMenu.addActionListener(e -> dispose());

        JMenuItem gatherMenu = new JMenuItem(languageBundle.getString("FollowCursor"));
        gatherMenu.addActionListener(event -> {
            if (getManager() != null) {
                getManager().setBehaviorAll(UserBehavior.BEHAVIORNAME_CHASEMOUSE, imageSet);
            }
        });

        JMenuItem oneMenu = new JMenuItem(languageBundle.getString("DismissOthers"));
        oneMenu.addActionListener(event -> {
            if (getManager() != null) {
                getManager().remainOne(imageSet);
            }
        });

        JMenuItem onlyOneMenu = new JMenuItem(languageBundle.getString("DismissAllOthers"));
        onlyOneMenu.addActionListener(event -> {
            if (getManager() != null) {
                getManager().remainOne(this);
            }
        });

        JMenuItem restoreMenu = new JMenuItem(languageBundle.getString("RestoreWindows"));
        restoreMenu.addActionListener(event -> com.group_finity.mascot.neuro.Reach.restore(NativeFactory.getInstance().getEnvironment()));

        JMenuItem debugMenu = new JMenuItem(languageBundle.getString("RevealStatistics"));
        debugMenu.addActionListener(event -> {
            if (debugWindow == null) {
                debugWindow = new DebugWindow();
            }
            debugWindow.setVisible(true);
        });

        JMenuItem closeMenu = new JMenuItem(languageBundle.getString("DismissAll"));
        closeMenu.addActionListener(e -> Main.getInstance().exit());

        JMenuItem pauseMenu = new JMenuItem(isAnimating()
                ? languageBundle.getString("PauseAnimations")
                : languageBundle.getString("ResumeAnimations"));
        pauseMenu.addActionListener(event -> setPaused(!isPaused()));

        JMenu submenu = new JMenu(languageBundle.getString("SetBehaviour"));
        submenu.setAutoscrolls(true);
        List<JMenuItem> neuroActs = new ArrayList<>();
        Configuration config = Main.getInstance().getConfiguration(getImageSet());
        if (config != null) {
            for (final String behaviorName : config.getBehaviorNames()) {
                if (config.isBehaviorHidden(behaviorName)) {
                    continue;
                }
                String displayName = languageBundle.containsKey(behaviorName)
                        ? languageBundle.getString(behaviorName)
                        : behaviorName.replaceAll("([a-z])(IE)?([A-Z])", "$1 $2 $3").replaceAll("  ", " ");
                JMenuItem item = new JMenuItem(displayName);
                String neuroWhy = null;
                try {
                    neuroWhy = NeuroExtras.menuBlockReason(this, config, behaviorName);
                } catch (Throwable ignored) {
                    neuroWhy = null;
                }
                if (neuroWhy != null) {
                    item.setEnabled(false);
                    item.setToolTipText(neuroWhy);
                }
                item.addActionListener(e -> {
                    try {
                        setBehavior(config.buildBehavior(behaviorName));
                    } catch (BehaviorInstantiationException | BehaviorExecutionException err) {
                        log.error("Failed to set behavior to \"{}\" for mascot \"{}\"", behaviorName, Mascot.this, err);
                        Main.showError(String.format(languageBundle.getString("FailedSetBehaviourErrorMessage"), behaviorName, Mascot.this), err);
                    }
                });
                neuroActs.add(item);
            }
        }

        boolean neuroUi = true;
        try {
            closeMenu.setText("全部關閉（結束桌寵）");
            closeMenu.putClientProperty(com.group_finity.mascot.neuro.NeuroMenus.DANGER_KEY, Boolean.TRUE);
            com.group_finity.mascot.neuro.NeuroUi.panel(
                    popup, this, neuroActs,
                    Arrays.asList(gatherMenu, increaseMenu, restoreMenu, debugMenu),
                    Arrays.asList(disposeMenu, oneMenu, onlyOneMenu, closeMenu),
                    pauseMenu);
        } catch (Throwable neuroErr) {
            neuroUi = false;
            popup.removeAll();
            log.warn("menu", neuroErr);
        }
        if (!neuroUi) {
            for (JMenuItem act : neuroActs) {
                submenu.add(act);
            }
            MenuScroller.setScrollerFor(submenu, 30, 125);
            popup.add(increaseMenu);
            popup.addSeparator();
            popup.add(gatherMenu);
            popup.add(restoreMenu);
            popup.add(debugMenu);
            popup.addSeparator();
            popup.add(submenu);
            popup.addSeparator();
            popup.add(pauseMenu);
            popup.addSeparator();
            popup.add(disposeMenu);
            popup.add(oneMenu);
            popup.add(onlyOneMenu);
            popup.add(closeMenu);
        }
        popup.setLightWeightPopupEnabled(false);
        return popup;
    }

    /**
     * Something went wrong with this mascot; recover to "Fall" so the manager thread doesn't die.
     */
    private void neuroTrouble(RuntimeException e) {
        if (manager == null || !isAnimating()) {
            return;
        }
        if (neuroTroubles++ < 20) {
            log.warn("Trouble with {} in {}", this, getBehavior(), e);
        }
        try {
            setBehavior(Main.getInstance().getConfiguration(getImageSet()).buildBehavior(UserBehavior.BEHAVIORNAME_FALL));
        } catch (Throwable t) {
            log.debug("Fall recovery failed", t);
        }
    }

    synchronized void tick() {
        environment.step();
        if (isAnimating()) {
            if (getBehavior() != null) {
                try {
                    getBehavior().next();
                } catch (final BehaviorExecutionException e) {
                    log.error("Could not get next behavior for mascot \"{}\"", this, e);
                    Main.showError(String.format(Main.getInstance().getLanguageBundle().getString("CouldNotGetNextBehaviourErrorMessage"), this), e);
                    dispose();
                } catch (RuntimeException e) {
                    neuroTrouble(e);
                }
                time++;
            }
            if (debugWindow != null && debugWindow.isVisible()) {
                String behaviorName = behavior instanceof UserBehavior ub
                        ? ub.getName().replaceAll("([a-z])(IE)?([A-Z])", "$1 $2 $3").replaceAll("  ", " ")
                        : "";
                int anchorX = anchor.x;
                int anchorY = anchor.y;
                Area activeWindow = environment.getActiveIE();
                String activeWindowTitle = environment.getActiveIETitle();
                int activeWindowX = activeWindow.getLeft();
                int activeWindowY = activeWindow.getTop();
                int activeWindowWidth = activeWindow.getWidth();
                int activeWindowHeight = activeWindow.getHeight();
                Area workArea = environment.getWorkArea();
                int environmentX = workArea.getLeft();
                int environmentY = workArea.getTop();
                int environmentWidth = workArea.getWidth();
                int environmentHeight = workArea.getHeight();
                SwingUtilities.invokeLater(() -> {
                    if (debugWindow != null) {
                        debugWindow.setBehavior(behaviorName);
                        debugWindow.setShimejiX(anchorX);
                        debugWindow.setShimejiY(anchorY);
                        debugWindow.setWindowTitle(activeWindowTitle);
                        debugWindow.setWindowX(activeWindowX);
                        debugWindow.setWindowY(activeWindowY);
                        debugWindow.setWindowWidth(activeWindowWidth);
                        debugWindow.setWindowHeight(activeWindowHeight);
                        debugWindow.setEnvironmentX(environmentX);
                        debugWindow.setEnvironmentY(environmentY);
                        debugWindow.setEnvironmentWidth(environmentWidth);
                        debugWindow.setEnvironmentHeight(environmentHeight);
                    }
                });
            }
        }
    }

    public void apply() {
        com.group_finity.mascot.neuro.Ledges.stepDone();
        try {
            neuroApply();
        } catch (RuntimeException e) {
            neuroTrouble(e);
        }
    }

    private void neuroApply() {
        if (!isAnimating()) {
            return;
        }
        if (getImage() != null && Smooth.show(this, getWindow())) {
            com.group_finity.mascot.neuro.Brain.follow(this);
        } else if (getImage() != null) {
            Smooth.Worn on = Smooth.worn(this);
            Rectangle place = getBounds();
            if (on != null) {
                place = new Rectangle(place.x - on.ox, place.y - on.oy, on.w, on.h);
            }
            getWindow().asComponent().setBounds(place);
            getWindow().setImage(on != null ? on.image : getImage().getImage());
            if (!getWindow().asComponent().isVisible()) {
                getWindow().asComponent().setVisible(true);
            }
            getWindow().updateImage();
            com.group_finity.mascot.neuro.Brain.follow(this);
        } else if (getWindow().asComponent().isVisible()) {
            Smooth.hidden(this);
            getWindow().asComponent().setVisible(false);
        }
        needsRepaint = false;

        if (Sounds.isEnabled() && sound != null && Sounds.contains(sound)) {
            Clip clip = Sounds.get(sound);
            if (!clip.isRunning()) {
                clip.stop();
                clip.setMicrosecondPosition(0L);
                clip.start();
            }
        }
    }

    public void dispose() {
        log.info("Destroying mascot \"{}\"", this);
        if (debugWindow != null) {
            final DebugWindow dw = debugWindow;
            debugWindow = null;
            if (SwingUtilities.isEventDispatchThread()) {
                dw.dispose();
            } else {
                SwingUtilities.invokeLater(dw::dispose);
            }
        }
        animating = false;
        affordances.clear();
        com.group_finity.mascot.neuro.Brain.disposed(this);
        Smooth.gone(this);
        final TranslucentWindow old = getWindow();
        if (old != null) {
            if (SwingUtilities.isEventDispatchThread()) {
                old.dispose();
            } else {
                SwingUtilities.invokeLater(old::dispose);
            }
        }
        if (getManager() != null) {
            getManager().remove(this);
        }
    }

    private void refreshCursor(Point position) {
        if (paused || position == null) {
            refreshCursor(false);
            return;
        }
        if (com.group_finity.mascot.neuro.Petting.handle(this, position)) {
            window.asComponent().setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            return;
        }
        Configuration cfg = Main.getInstance().getConfiguration(imageSet);
        boolean useHand = com.group_finity.mascot.neuro.Petting.onHead(this, position);
        if (!useHand) {
            hotspotLock.readLock().lock();
            try {
                useHand = hotspots.stream().anyMatch(hotspot ->
                        hotspot.contains(this, position) &&
                                (cfg == null || cfg.isBehaviorEnabled(hotspot.getBehaviour(), this)));
            } finally {
                hotspotLock.readLock().unlock();
            }
        }
        refreshCursor(useHand);
    }

    private void refreshCursor(boolean useHand) {
        int type = useHand ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR;
        Component windowComponent = window.asComponent();
        if (windowComponent.getCursor().getType() != type) {
            windowComponent.setCursor(Cursor.getPredefinedCursor(type));
        }
    }

    public Manager getManager() {
        return manager;
    }

    public void setManager(final Manager manager) {
        this.manager = manager;
    }

    public Point getAnchor() {
        return anchor;
    }

    public void setAnchor(Point anchor) {
        this.anchor = anchor;
    }

    public MascotImage getImage() {
        return image;
    }

    public void setImage(final MascotImage image) {
        if (this.image == null && image == null || this.image != null && this.image.equals(image)) {
            return;
        }
        this.image = image;
        if (image != null) {
            imageFieldLock.writeLock().lock();
            try {
                prevImageAnchor = image.getCenter();
                prevImageSize = image.getSize();
            } finally {
                imageFieldLock.writeLock().unlock();
            }
        }
        needsRepaint = true;
    }

    public boolean isLookRight() {
        return lookRight;
    }

    public void setLookRight(boolean lookRight) {
        this.lookRight = lookRight;
    }

    public Rectangle getBounds() {
        if (image != null) {
            int top = anchor.y - image.getCenter().y;
            int left = anchor.x - image.getCenter().x;
            return new Rectangle(left, top, image.getSize().width, image.getSize().height);
        }
        Point imageAnchor;
        Dimension imageSize;
        imageFieldLock.readLock().lock();
        try {
            imageAnchor = prevImageAnchor;
            imageSize = prevImageSize;
        } finally {
            imageFieldLock.readLock().unlock();
        }
        if (imageAnchor != null && imageSize != null) {
            return new Rectangle(anchor.x - imageAnchor.x, anchor.y - imageAnchor.y, imageSize.width, imageSize.height);
        }
        return window.asComponent().getBounds();
    }

    public int getTime() {
        return time;
    }

    private void setTime(int time) {
        this.time = time;
    }

    public Behavior getBehavior() {
        return behavior;
    }

    public void setBehavior(final Behavior behavior) throws BehaviorExecutionException {
        synchronized (engineLock()) {
            this.behavior = behavior;
            if (this.behavior != null) {
                this.behavior.init(this);
            }
        }
    }

    public Object engineLock() {
        Runnable look = com.group_finity.mascot.neuro.Brain.locking;
        if (look != null) {
            look.run();
        }
        Object list = com.group_finity.mascot.neuro.Brain.engineList(manager);
        return list != null ? list : hotspots;
    }

    public int getCount() {
        return com.group_finity.mascot.neuro.Brain.engineCount(manager, imageSet);
    }

    public int getTotalCount() {
        return com.group_finity.mascot.neuro.Brain.engineCount(manager, null);
    }

    private boolean isAnimating() {
        return animating && !paused && !com.group_finity.mascot.neuro.Hush.asleep();
    }

    public boolean neuroAnimating() {
        return isAnimating();
    }

    public void neuroAlpha(int alpha) {
        try {
            com.group_finity.mascot.win.WindowAlpha.set(getWindow(), alpha);
        } catch (Throwable ignored) {
        }
    }

    private void setAnimating(boolean animating) {
        this.animating = animating;
    }

    public TranslucentWindow getWindow() {
        return window;
    }

    public MascotEnvironment getEnvironment() {
        return environment;
    }

    public List<String> getAffordances() {
        return affordances;
    }

    public ReadWriteLock getHotspotLock() {
        return hotspotLock;
    }

    public List<Hotspot> getHotspots() {
        return hotspots;
    }

    public void clearHotspots() {
        if (hotspots.isEmpty()) {
            return;
        }
        hotspots.clear();
        if (Main.getInstance().getSettings().drawShimejiBounds) {
            needsRepaint = true;
        }
        refreshCursor(false);
    }

    public void setHotspots(Collection<Hotspot> hotspots) {
        if (this.hotspots.isEmpty() && hotspots.isEmpty() || this.hotspots.equals(hotspots)) {
            return;
        }
        this.hotspots.clear();
        this.hotspots.addAll(hotspots);
        if (Main.getInstance().getSettings().drawShimejiBounds) {
            needsRepaint = true;
        }
    }

    public void setImageSet(String set) {
        imageSet = set;
    }

    public String getImageSet() {
        return imageSet;
    }

    public String getSound() {
        return sound;
    }

    public void setSound(String name) {
        sound = name;
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        if (this.paused == paused) {
            return;
        }
        this.paused = paused;
        refreshCursor(cursor);
    }

    public boolean isDragging() {
        return dragging;
    }

    public void setDragging(boolean isDragging) {
        dragging = isDragging;
    }

    public boolean isHotspotClicked() {
        return hotspotClicked;
    }

    public void setHotspotClicked(boolean hotspotClicked) {
        this.hotspotClicked = hotspotClicked;
    }

    public Point getCursorPosition() {
        return cursor;
    }

    public void setCursorPosition(final Point point) {
        if (this.cursor == null && point == null) {
            return;
        }
        cursor = point;
        if (cursor == null) {
            refreshCursor(false);
        } else {
            refreshCursor(cursor);
        }
    }

    void markDirty() {
        needsRepaint = true;
    }

    public Map<String, Object> getVariables() {
        if (variables == null) {
            variables = new LinkedHashMap<>();
        }
        return variables;
    }
}
