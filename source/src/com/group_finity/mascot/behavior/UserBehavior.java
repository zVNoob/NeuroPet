package com.group_finity.mascot.behavior;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.action.Action;
import com.group_finity.mascot.action.ActionBase;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.animation.Hotspot;
import com.group_finity.mascot.config.BehaviorInstantiationException;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.MascotEnvironment;
import com.group_finity.mascot.neuro.Cookie;
import com.group_finity.mascot.neuro.Errand;
import com.group_finity.mascot.neuro.Petting;
import com.group_finity.mascot.neuro.PutDown;
import com.group_finity.mascot.neuro.Screens;
import com.group_finity.mascot.script.VariableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;

/**
 * Simple {@link Behavior} implementation preserving NeuroPet's petting, cookie snatched-from-hand,
 * errand continuation, put-down, and single-screen hooks on the JDK 25 engine.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public class UserBehavior implements Behavior {
    private static final Logger log = LoggerFactory.getLogger(UserBehavior.class);

    public static final String BEHAVIORNAME_CHASEMOUSE = "ChaseMouse";
    public static final String BEHAVIORNAME_FALL = "Fall";
    public static final String BEHAVIORNAME_DRAGGED = "Dragged";
    public static final String BEHAVIORNAME_THROWN = "Thrown";

    private enum HotspotState {
        INACTIVE,
        ACTIVE_NULL,
        ACTIVE
    }

    private final String name;
    private final Action action;
    private final Configuration configuration;
    private Mascot mascot;

    public UserBehavior(final String name, final Action action, final Configuration configuration) {
        this.name = name;
        this.action = action;
        this.configuration = configuration;
    }

    @Override
    public String toString() {
        return "Behavior[name=" + name + ']';
    }

    @Override
    public synchronized void init(final Mascot mascot) throws BehaviorExecutionException {
        if (mascot == null) {
            return;
        }
        this.mascot = mascot;
        log.info("Initializing behavior \"{}\" for mascot \"{}\"", name, mascot);
        Errand.begins(mascot, name);
        try {
            action.init(mascot);
            if (!action.hasNext()) {
                try {
                    mascot.setBehavior(configuration.buildNextBehavior(name, mascot));
                } catch (final BehaviorInstantiationException e) {
                    throw new BehaviorExecutionException(String.format(Main.getInstance().getLanguageBundle().getString("FailedInitialiseFollowingBehaviourErrorMessage"), e.getBehaviorName()), e);
                }
            }
        } catch (final VariableException e) {
            throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("VariableEvaluationErrorMessage"), e);
        }
    }

    @Override
    public synchronized void mousePressed(final MouseEvent event) throws BehaviorExecutionException {
        if (mascot == null) {
            return;
        }
        if (SwingUtilities.isLeftMouseButton(event)) {
            if (Cookie.snatch(mascot, event.getPoint())) {
                return;
            }
            if (Petting.press(mascot, event.getPoint())) {
                return;
            }
            boolean handled = false;
            if (!mascot.getHotspots().isEmpty() && !Petting.handle(mascot, event.getPoint())) {
                Point cursorPos = event.getPoint();
                for (final Hotspot hotspot : mascot.getHotspots()) {
                    if (hotspot.contains(mascot, cursorPos) && configuration.isBehaviorEnabled(hotspot.getBehaviour(), mascot)) {
                        handled = true;
                        mascot.setHotspotClicked(true);
                        if (hotspot.getBehaviour() != null) {
                            try {
                                mascot.setBehavior(configuration.buildBehavior(hotspot.getBehaviour(), mascot));
                            } catch (final BehaviorInstantiationException e) {
                                throw new BehaviorExecutionException(String.format(Main.getInstance().getLanguageBundle().getString("FailedInitialiseFollowingBehaviourErrorMessage"), hotspot.getBehaviour()), e);
                            }
                        }
                        break;
                    }
                }
            }
            if (!handled && action != null && action instanceof ActionBase actionBase) {
                try {
                    handled = !actionBase.isDraggable();
                } catch (VariableException ex) {
                    throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("FailedDragActionInitialiseErrorMessage"), ex);
                }
            }
            if (!handled) {
                try {
                    mascot.setBehavior(configuration.buildBehavior(configuration.getSchema().getString(BEHAVIORNAME_DRAGGED)));
                    mascot.setDragging(true);
                } catch (final BehaviorInstantiationException e) {
                    throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("FailedDragActionInitialiseErrorMessage"), e);
                }
            }
        }
    }

    @Override
    public synchronized void mouseReleased(final MouseEvent event) throws BehaviorExecutionException {
        if (mascot == null) {
            return;
        }
        if (SwingUtilities.isLeftMouseButton(event)) {
            Petting.release(mascot);
            mascot.setHotspotClicked(false);
            if (mascot.isDragging()) {
                try {
                    mascot.setDragging(false);
                    NeuroExtras.markUserThrow(mascot);
                    mascot.setBehavior(configuration.buildBehavior(configuration.getSchema().getString(BEHAVIORNAME_THROWN)));
                } catch (final BehaviorInstantiationException e) {
                    throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("FailedDropActionInitialiseErrorMessage"), e);
                }
            }
        }
    }

    @Override
    public synchronized void next() throws BehaviorExecutionException {
        if (mascot == null || mascot.getBehavior() != this) {
            return;
        }

        try {
            if (action.hasNext()) {
                action.next();
            }
            if (mascot.getBehavior() != this) {
                return;
            }
            if (PutDown.step(mascot, name)) {
                return;
            }
            if (Petting.touched(mascot) && Petting.hold(mascot, !action.hasNext(),
                    !(action instanceof ActionBase ab) || ab.isDraggable())) {
                return;
            }
            if (Errand.goesOn(mascot, name, action, !action.hasNext())) {
                return;
            }

            HotspotState hotspotState = HotspotState.INACTIVE;
            if (mascot.isHotspotClicked()) {
                if (!mascot.getHotspots().isEmpty()) {
                    Point cursorPos = mascot.getCursorPosition();
                    for (final Hotspot hotspot : mascot.getHotspots()) {
                        if (hotspot.contains(mascot, cursorPos)) {
                            hotspotState = HotspotState.ACTIVE_NULL;
                            if (hotspot.getBehaviour() != null) {
                                hotspotState = HotspotState.ACTIVE;
                                try {
                                    mascot.setBehavior(configuration.buildBehavior(hotspot.getBehaviour(), mascot));
                                } catch (final BehaviorInstantiationException e) {
                                    throw new BehaviorExecutionException(String.format(Main.getInstance().getLanguageBundle().getString("FailedInitialiseFollowingBehaviourErrorMessage"), e.getBehaviorName()), e);
                                }
                            }
                            break;
                        }
                    }
                }
                if (hotspotState == HotspotState.INACTIVE) {
                    mascot.setHotspotClicked(false);
                }
            }

            if (hotspotState != HotspotState.ACTIVE) {
                if (action.hasNext()) {
                    Rectangle mascotBounds = mascot.getBounds();
                    Area screen = getEnvironment().getScreen();
                    if (mascotBounds.getX() + mascotBounds.getWidth() <= screen.getLeft()
                            || screen.getRight() <= mascotBounds.getX()
                            || screen.getBottom() <= mascotBounds.getY()) {
                        log.info("Out of the screen bounds ({}, {})", mascot, this);
                        Area area = !Screens.fixed() && Main.getInstance().getSettings().multiscreen
                                ? screen : getEnvironment().getWorkArea();
                        mascot.getAnchor().setLocation(
                                (int) (Math.random() * Math.max(1, area.getWidth() - 2)) + area.getLeft() + 1,
                                area.getTop() - 256);
                        try {
                            mascot.setBehavior(configuration.buildBehavior(configuration.getSchema().getString(BEHAVIORNAME_FALL)));
                        } catch (final BehaviorInstantiationException e) {
                            throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("FailedFallingActionInitialiseErrorMessage"), e);
                        }
                    }
                } else {
                    log.info("Completed behavior \"{}\" for mascot \"{}\"", name, mascot);
                    try {
                        mascot.setBehavior(configuration.buildNextBehavior(name, mascot));
                    } catch (final BehaviorInstantiationException e) {
                        throw new BehaviorExecutionException(String.format(Main.getInstance().getLanguageBundle().getString("FailedInitialiseFollowingBehaviourErrorMessage"), e.getBehaviorName()), e);
                    }
                }
            }
        } catch (final LostGroundException e) {
            if (mascot.getBehavior() != this) {
                return;
            }
            if (e.getMessage() != null) {
                log.info("Lost ground ({}, {}): {}", mascot, this, e.getMessage());
            } else {
                log.info("Lost ground ({}, {})", mascot, this);
            }
            mascot.setHotspotClicked(false);
            mascot.setDragging(false);
            Errand.fell(mascot, name);
            try {
                mascot.setBehavior(configuration.buildBehavior(configuration.getSchema().getString(BEHAVIORNAME_FALL)));
            } catch (final BehaviorInstantiationException ex) {
                throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("FailedFallingActionInitialiseErrorMessage"), ex);
            }
        } catch (final VariableException e) {
            throw new BehaviorExecutionException(Main.getInstance().getLanguageBundle().getString("VariableEvaluationErrorMessage"), e);
        }
    }

    public String getName() {
        return name;
    }

    protected MascotEnvironment getEnvironment() {
        return mascot.getEnvironment();
    }
}
