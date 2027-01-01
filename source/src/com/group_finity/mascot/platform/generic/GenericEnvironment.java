package com.group_finity.mascot.platform.generic;

import com.group_finity.mascot.environment.AbstractEnvironment;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.MonitorGeometry;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Linux generic desktop environment. The virtual desktop bounding box is not
 * a usable rectangle when monitors have different sizes or offsets.
 */
public class GenericEnvironment extends AbstractEnvironment {
    private final Area activeWindow = new Area();
    private final Map<String, Area> workAreas = new LinkedHashMap<>();
    private final Map<String, Area> physicalAreas = new LinkedHashMap<>();
    private Map<String, Rectangle> physical = new LinkedHashMap<>();
    private Map<String, Rectangle> work = new LinkedHashMap<>();
    private String primary;
    private long nextRefresh;

    /** Poll AWT screen configuration at a bounded rate; do not wait for the engine's background cache. */
    private void readDisplays() {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        Map<String, Rectangle> newPhysical = new LinkedHashMap<>();
        Map<String, Rectangle> newWork = new LinkedHashMap<>();
        String newPrimary = ge.getDefaultScreenDevice().getIDstring();
        for (GraphicsDevice device : ge.getScreenDevices()) {
            GraphicsConfiguration gc = device.getDefaultConfiguration();
            Rectangle r = gc.getBounds();
            if (r.width <= 0 || r.height <= 0) continue;
            Insets insets;
            try { insets = Toolkit.getDefaultToolkit().getScreenInsets(gc); }
            catch (RuntimeException e) { insets = new Insets(0, 0, 0, 0); }
            newPhysical.put(device.getIDstring(), new Rectangle(r));
            newWork.put(device.getIDstring(), MonitorGeometry.workArea(r, insets));
        }
        if (!newPhysical.isEmpty()) {
            physical = newPhysical;
            work = newWork;
            primary = newPrimary;
        }
    }

    private static void updateAreas(Map<String, Area> areas, Map<String, Rectangle> rectangles) {
        areas.keySet().retainAll(rectangles.keySet());
        for (Map.Entry<String, Rectangle> e : rectangles.entrySet()) {
            Area area = areas.get(e.getKey());
            if (area == null) {
                area = new Area();
                areas.put(e.getKey(), area);
            }
            // Reset geometry deltas on every tick; otherwise a hotplug could repeatedly move a mascot.
            area.set(e.getValue());
        }
    }

    @Override
    public synchronized void init() {
        autoUpdateScreenRect = false;
        tick();
    }

    @Override
    public synchronized void tick() {
        long now = System.nanoTime();
        if (physical.isEmpty() || now >= nextRefresh) {
            readDisplays();
            nextRefresh = now + 1_000_000_000L;
        }
        updateAreas(physicalAreas, physical);
        updateAreas(workAreas, work);
        Rectangle unionBounds = MonitorGeometry.bounds(new ArrayList<>(physical.values()));
        screenRectLock.writeLock().lock();
        try {
            screenRect = unionBounds;
            screenRects = physical;
            workAreaRects = work;
        } finally {
            screenRectLock.writeLock().unlock();
        }
        getScreen().set(unionBounds);
        getComplexScreen().set(physical);
        getComplexWorkArea().set(work);
        PointerInfo pointer = MouseInfo.getPointerInfo();
        if (pointer != null && containsPhysical(pointer.getLocation())) {
            getCursor().set(pointer.getLocation());
        } else {
            getCursor().set(new Point(getCursor().getX(), getCursor().getY()));
        }
        activeWindow.setVisible(false);
    }

    @Override public void dispose() { super.dispose(); }
    @Override public void moveActiveWindow(final int x, final int y) {}
    @Override public void restoreWindows() {}
    @Override public Area getActiveWindow() { return activeWindow; }
    @Override public String getActiveWindowTitle() { return null; }
    @Override public long getActiveWindowId() { return 0; }
    @Override public synchronized void refreshCache() { nextRefresh = 0; }

    @Override
    public synchronized Area getWorkAreaAt(int x, int y) {
        for (Area area : workAreas.values()) {
            if (area.contains(x, y)) return area;
        }
        Area area = workAreas.get(primary);
        return area == null ? getScreen() : area;
    }

    public synchronized Area getWorkArea() {
        Area area = workAreas.get(primary);
        return area == null ? getScreen() : area;
    }

    @Override
    public synchronized Collection<Area> getScreens() {
        return new ArrayList<>(physicalAreas.values());
    }

    private List<String> keys() { return new ArrayList<>(work.keySet()); }
    private List<Rectangle> workRectangles() { return new ArrayList<>(work.values()); }
    private int previousIndex(List<String> keys, Area old) {
        if (old != null) for (int i = 0; i < keys.size(); i++) if (workAreas.get(keys.get(i)) == old) return i;
        return -1;
    }

    /** A per-mascot monitor, not the virtual bounding box. Keep its identity across ticks. */
    public synchronized Area workAreaAt(Point anchor, Area previous, boolean multiscreen) {
        List<String> ids = keys();
        int i = MonitorGeometry.select(workRectangles(), anchor, previousIndex(ids, previous),
                ids.indexOf(primary), multiscreen);
        return i < 0 ? getWorkArea() : workAreas.get(ids.get(i));
    }

    public synchronized Area physicalAreaFor(Area area) {
        for (String id : keys()) if (workAreas.get(id) == area) return physicalAreas.get(id);
        return getScreen();
    }

    public synchronized boolean containsPhysical(Point p) {
        for (Rectangle r : physical.values()) if (r.contains(p)) return true;
        return false;
    }

    public synchronized boolean openEdge(Area area, Point p, MonitorGeometry.Side side) {
        return MonitorGeometry.opens(workRectangles(), area.toRectangle(), p, side);
    }

    /** Restore anchors stranded in gaps or on a disconnected monitor, while preserving intentional offscreen spawning. */
    public synchronized Point recover(Point anchor, Area previous, boolean multiscreen) {
        List<String> ids = keys();
        int old = previousIndex(ids, previous);
        boolean changed = previous != null && (old < 0 || previous.getDleft() != 0
                || previous.getDright() != 0 || previous.getDtop() != 0 || previous.getDbottom() != 0);
        return MonitorGeometry.recover(workRectangles(), getScreen().toRectangle(), anchor,
                old, ids.indexOf(primary), multiscreen, changed);
    }
}
