package com.group_finity.mascot.environment;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.generic.GenericEnvironment;

import java.awt.Point;

/**
 * Mascot-scoped environment wrapper providing screen/window borders, NeuroPet multi-monitor
 * recovery, and page-element ledges on top of the JDK 25 {@link Environment}.
 */
public class MascotEnvironment {
    private final Environment impl;
    private final Mascot mascot;
    private Area currentWorkArea;

    public static volatile Area mockWindow = null;
    public static volatile Location mockCursor = null;
    private static volatile Location lastCursor = new Location();

    public MascotEnvironment(Mascot mascot) {
        this.mascot = mascot;
        this.impl = NativeFactory.getInstance().getEnvironment();
        this.impl.init();
    }

    private GenericEnvironment linuxDesktop() {
        return impl instanceof GenericEnvironment ge && com.sun.jna.Platform.isLinux() ? ge : null;
    }

    private boolean multiscreen() {
        return Main.getInstance().getSettings().multiscreen;
    }

    private Area implWorkArea() {
        return impl instanceof GenericEnvironment ge
                ? ge.getWorkArea()
                : impl.getWorkAreaAt(mascot.getAnchor());
    }

    /** Work area; in full screen down to the edge of the screen. */
    private Area ground() {
        return com.group_finity.mascot.neuro.Ledges.ground(implWorkArea());
    }

    /** Before the first mascot moves in a step of the engine. */
    public void step() {
        GenericEnvironment linux = linuxDesktop();
        if (linux != null) {
            Point home = com.group_finity.mascot.neuro.Screens.middle();
            if (home != null) {
                currentWorkArea = linux.workAreaAt(home, currentWorkArea, true);
                com.group_finity.mascot.neuro.Ledges.gather(currentWorkArea);
                return;
            }
            Point p = linux.recover(mascot.getAnchor(), currentWorkArea, multiscreen());
            if (!p.equals(mascot.getAnchor())) {
                mascot.setAnchor(p);
            }
            currentWorkArea = linux.workAreaAt(p, currentWorkArea, multiscreen());
            return;
        }
        com.group_finity.mascot.neuro.Ledges.step(implWorkArea(), impl.getScreens());
    }

    public Area getWorkArea() {
        return getWorkArea(false);
    }

    public Area getWorkArea(Boolean ignoreSettings) {
        GenericEnvironment linux = linuxDesktop();
        if (com.group_finity.mascot.neuro.Screens.fixed()) {
            currentWorkArea = linux != null
                    ? linux.workAreaAt(com.group_finity.mascot.neuro.Screens.middle(), currentWorkArea, true)
                    : ground();
            return currentWorkArea;
        }
        if (linux != null) {
            currentWorkArea = linux.workAreaAt(mascot.getAnchor(), currentWorkArea,
                    ignoreSettings || multiscreen());
            return currentWorkArea;
        }
        if (currentWorkArea != null) {
            if (ignoreSettings || multiscreen()) {
                Area g = ground();
                if (currentWorkArea != g && currentWorkArea.toRectangle().contains(g.toRectangle())
                        && g.contains(mascot.getAnchor().x, mascot.getAnchor().y)) {
                    currentWorkArea = g;
                    return currentWorkArea;
                }
                if (currentWorkArea.contains(mascot.getAnchor().x, mascot.getAnchor().y)) {
                    return currentWorkArea;
                }
            } else {
                return currentWorkArea;
            }
        }
        Area g = ground();
        if (g.contains(mascot.getAnchor().x, mascot.getAnchor().y)) {
            currentWorkArea = g;
            return currentWorkArea;
        }
        for (Area area : impl.getScreens()) {
            if (area.contains(mascot.getAnchor().x, mascot.getAnchor().y)) {
                currentWorkArea = area;
                return currentWorkArea;
            }
        }
        currentWorkArea = g;
        return currentWorkArea;
    }

    public Area getActiveIE() {
        if (mockWindow != null) {
            return mockWindow;
        }
        if (com.group_finity.mascot.neuro.Ledges.active()) {
            return com.group_finity.mascot.neuro.Ledges.area(mascot, com.group_finity.mascot.NeuroExtras.NO_WINDOW);
        }
        Area thing = com.group_finity.mascot.neuro.Ledges.thing(mascot);
        if (thing != null) {
            return thing;
        }
        Area activeIE = impl.getActiveWindow();
        if (com.group_finity.mascot.neuro.Screens.elsewhere(activeIE)) {
            return com.group_finity.mascot.NeuroExtras.NO_WINDOW;
        }
        if (currentWorkArea != null && !multiscreen()
                && !currentWorkArea.toRectangle().intersects(activeIE.toRectangle())) {
            return new Area();
        }
        if (com.group_finity.mascot.NeuroExtras.topOutOfSight(activeIE, impl.getScreens())) {
            return com.group_finity.mascot.NeuroExtras.NO_WINDOW;
        }
        return activeIE;
    }

    public String getActiveIETitle() {
        return impl.getActiveWindowTitle();
    }

    public long getActiveWindowId() {
        return impl.getActiveWindowId();
    }

    public Border getCeiling() {
        return getCeiling(false);
    }

    public Border getCeiling(boolean ignoreSeparator) {
        if (getActiveIE().getBottomBorder().isOn(mascot.getAnchor())) {
            return getActiveIE().getBottomBorder();
        }
        if (getWorkArea().getTopBorder().isOn(mascot.getAnchor())
                && allowScreenBorder(ignoreSeparator, MonitorGeometry.Side.TOP)) {
            return getWorkArea().getTopBorder();
        }
        return NotOnBorder.INSTANCE;
    }

    public ComplexArea getComplexScreen() {
        return impl.getComplexScreen();
    }

    public Location getCursor() {
        if (mockCursor != null) {
            return mockCursor;
        }
        Location c = impl.getCursor();
        Area s = impl.getScreen();
        GenericEnvironment linux = linuxDesktop();
        if (linux != null && !linux.containsPhysical(new Point(c.getX(), c.getY()))) {
            return lastCursor;
        }
        if (c.getX() < s.getLeft() - 2 || c.getX() > s.getRight() + 2
                || c.getY() < s.getTop() - 2 || c.getY() > s.getBottom() + 2) {
            return lastCursor;
        }
        if (lastCursor.getX() != c.getX() || lastCursor.getY() != c.getY()) {
            Location l = new Location();
            l.setX(c.getX());
            l.setY(c.getY());
            lastCursor = l;
        }
        return Math.abs(c.getDx()) > 3000 || Math.abs(c.getDy()) > 3000 ? lastCursor : c;
    }

    public Border getFloor() {
        return getFloor(false);
    }

    public Border getFloor(boolean ignoreSeparator) {
        if (getActiveIE().getTopBorder().isOn(mascot.getAnchor())) {
            return getActiveIE().getTopBorder();
        }
        if (getWorkArea().getBottomBorder().isOn(mascot.getAnchor())
                && allowScreenBorder(ignoreSeparator, MonitorGeometry.Side.BOTTOM)) {
            return getWorkArea().getBottomBorder();
        }
        return NotOnBorder.INSTANCE;
    }

    public Area getScreen() {
        GenericEnvironment linux = linuxDesktop();
        if (linux != null) {
            return linux.physicalAreaFor(getWorkArea());
        }
        if (com.group_finity.mascot.neuro.Screens.mockAll != null) {
            return com.group_finity.mascot.neuro.Screens.mockAll;
        }
        return impl.getScreen();
    }

    public Border getWall() {
        return getWall(false);
    }

    public Border getWall(boolean ignoreSeparator) {
        if (mascot.isLookRight()) {
            if (getActiveIE().getLeftBorder().isOn(mascot.getAnchor())) {
                return getActiveIE().getLeftBorder();
            }
            if (getWorkArea().getRightBorder().isOn(mascot.getAnchor())
                    && allowScreenBorder(ignoreSeparator, MonitorGeometry.Side.RIGHT)) {
                return getWorkArea().getRightBorder();
            }
        } else {
            if (getActiveIE().getRightBorder().isOn(mascot.getAnchor())) {
                return getActiveIE().getRightBorder();
            }
            if (getWorkArea().getLeftBorder().isOn(mascot.getAnchor())
                    && allowScreenBorder(ignoreSeparator, MonitorGeometry.Side.LEFT)) {
                return getWorkArea().getLeftBorder();
            }
        }
        return NotOnBorder.INSTANCE;
    }

    public void moveActiveIE(Point point) {
        if (com.group_finity.mascot.neuro.Ledges.active() || com.group_finity.mascot.neuro.Ledges.thing(mascot) != null) {
            return;
        }
        com.group_finity.mascot.neuro.Reach.move(impl, mascot, point);
    }

    public void moveActiveIE(int x, int y) {
        moveActiveIE(new Point(x, y));
    }

    public void restoreIE() {
        com.group_finity.mascot.neuro.Reach.restore(impl);
    }

    public void refreshWorkArea() {
        getWorkArea(true);
    }

    private boolean allowScreenBorder(boolean ignoreSeparator, MonitorGeometry.Side side) {
        if (com.group_finity.mascot.neuro.Screens.fixed()) {
            return true;
        }
        GenericEnvironment linux = linuxDesktop();
        if (linux != null) {
            return !multiscreen() || !linux.openEdge(getWorkArea(), mascot.getAnchor(), side);
        }
        if (!ignoreSeparator) {
            return true;
        }
        return side == MonitorGeometry.Side.TOP || side == MonitorGeometry.Side.BOTTOM
                ? isScreenTopBottom() : isScreenLeftRight();
    }

    private boolean isScreenTopBottom() {
        Point location = mascot.getAnchor();
        int count = 0;
        for (Area area : impl.getScreens()) {
            if (area.getTopBorder().isOn(location)) count++;
            if (area.getBottomBorder().isOn(location)) count++;
        }
        if (count == 0) {
            for (Area area : impl.getComplexWorkArea().getAreas()) {
                if (area.getTopBorder().isOn(location)) count++;
                if (area.getBottomBorder().isOn(location)) count++;
            }
        }
        return count == 1;
    }

    private boolean isScreenLeftRight() {
        Point location = mascot.getAnchor();
        int count = 0;
        for (Area area : impl.getScreens()) {
            if (area.getLeftBorder().isOn(location)) count++;
            if (area.getRightBorder().isOn(location)) count++;
        }
        if (count == 0) {
            for (Area area : impl.getComplexWorkArea().getAreas()) {
                if (area.getLeftBorder().isOn(location)) count++;
                if (area.getRightBorder().isOn(location)) count++;
            }
        }
        return count == 1;
    }
}
