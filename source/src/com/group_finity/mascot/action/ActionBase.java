package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.MascotEnvironment;
import com.group_finity.mascot.script.Variable;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.script.VariableMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Abstract class that implements common functionality of actions, preserving NeuroPet's
 * {@link com.group_finity.mascot.neuro.Frames} dynamic animation switching and {@code Stay} duration scaling.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public abstract class ActionBase implements Action {
    private static final Logger log = LoggerFactory.getLogger(ActionBase.class);

    private static final String PARAMETER_DURATION = "Duration";
    private static final int DEFAULT_DURATION = Integer.MAX_VALUE;

    private static final String PARAMETER_CONDITION = "Condition";
    private static final boolean DEFAULT_CONDITION = true;

    private static final String PARAMETER_DRAGGABLE = "Draggable";
    private static final boolean DEFAULT_DRAGGABLE = true;

    private static final String PARAMETER_AFFORDANCE = "Affordance";
    private static final String DEFAULT_AFFORDANCE = "";

    private final String name;
    private final ResourceBundle schema;
    private final List<Animation> animations;
    private final VariableMap variables;
    private final ReadWriteLock variableLock = new ReentrantReadWriteLock();
    private Mascot mascot;
    private int startTime;
    private String neuroWhich;
    private Map<String, List<Animation>> neuroLists;

    public ActionBase(final String name, final ResourceBundle schema, final List<Animation> animations,
                      final VariableMap context) {
        this.name = name;
        this.schema = schema;
        this.animations = animations;
        this.variables = context;
    }

    @Override
    public String toString() {
        String nameString = name == null ? "anonymous" : "name=" + name;
        return "Action[" + nameString + ",className=" + getClass().getSimpleName() + ']';
    }

    @Override
    public void init(final Mascot mascot) throws VariableException {
        if (mascot == null) {
            return;
        }

        setMascot(mascot);
        setTime(0);

        putVariable("mascot", mascot);
        putVariable("action", this);

        variableLock.writeLock().lock();
        try {
            getVariables().init();
        } finally {
            variableLock.writeLock().unlock();
        }

        if (!animations.isEmpty()) {
            for (final Animation animation : animations) {
                animation.init();
            }
        }
        if (neuroLists != null) {
            for (List<Animation> list : neuroLists.values()) {
                if (list != null) {
                    for (final Animation animation : list) {
                        animation.init();
                    }
                }
            }
        }
    }

    @Override
    public void next() throws LostGroundException, VariableException {
        if (getMascot() == null) {
            return;
        }

        resetVariables();

        if (!getMascot().getAffordances().isEmpty()) {
            getMascot().getAffordances().clear();
        }
        if (!getAffordance().trim().isEmpty()) {
            getMascot().getAffordances().add(getAffordance());
        }

        refreshHotspots();
        tick();
    }

    private void resetVariables() {
        variableLock.writeLock().lock();
        try {
            getVariables().resetValues();
        } finally {
            variableLock.writeLock().unlock();
        }

        if (!getAnimations().isEmpty()) {
            for (final Animation animation : getAnimations()) {
                animation.resetCondition();
            }
        }
    }

    protected abstract void tick() throws LostGroundException, VariableException;

    @Override
    public boolean hasNext() throws VariableException {
        return getMascot() != null && getTime() < getDuration() && isEffective();
    }

    protected void refreshHotspots() {
        ReadWriteLock lock = getMascot().getHotspotLock();
        lock.writeLock().lock();
        try {
            Animation animation = getAnimation();
            if (animation != null) {
                getMascot().setHotspots(animation.getHotspots());
            }
        } catch (VariableException e) {
            getMascot().clearHotspots();
        } finally {
            lock.writeLock().unlock();
        }
    }

    private String getName() {
        return name;
    }

    protected ResourceBundle getSchema() {
        return schema;
    }

    protected List<Animation> getAnimations() {
        List<Animation> l = animations;
        String actionName = name != null ? name : "";
        String which = actionName.isEmpty() || mascot == null
                ? null : com.group_finity.mascot.neuro.Frames.which(mascot, actionName, l);
        if (which != null) {
            if (neuroLists == null) {
                neuroLists = new HashMap<>();
            }
            List<Animation> other = neuroLists.get(which);
            if (other == null && !neuroLists.containsKey(which)) {
                other = com.group_finity.mascot.neuro.Frames.build(mascot, which, actionName);
                if (other != null) {
                    for (Animation animation : other) {
                        animation.init();
                    }
                }
                neuroLists.put(which, other);
            }
            if (other != null) {
                l = other;
            }
        }
        if (which == null ? neuroWhich != null : !which.equals(neuroWhich)) {
            neuroWhich = which;
            for (Animation animation : l) {
                animation.resetCondition();
            }
        }
        return l;
    }

    /** The pictures an action was made with (for {@link com.group_finity.mascot.neuro.Frames}). */
    public static List<Animation> neuroAnimations(Action a) {
        return a instanceof ActionBase ab ? ab.animations : null;
    }

    protected Animation getAnimation() throws VariableException {
        List<Animation> list = getAnimations();
        if (!list.isEmpty()) {
            variableLock.readLock().lock();
            try {
                for (final Animation animation : list) {
                    if (animation.isEffective(getVariables())) {
                        return animation;
                    }
                }
            } finally {
                variableLock.readLock().unlock();
            }
        }
        return null;
    }

    protected VariableMap getVariables() {
        return variables;
    }

    protected void putVariable(final String key, final Object value) {
        variableLock.writeLock().lock();
        try {
            getVariables().put(key, value);
        } finally {
            variableLock.writeLock().unlock();
        }
    }

    protected ReadWriteLock getVariableLock() {
        return variableLock;
    }

    protected Mascot getMascot() {
        return mascot;
    }

    private void setMascot(final Mascot mascot) {
        this.mascot = mascot;
    }

    protected MascotEnvironment getEnvironment() {
        return getMascot().getEnvironment();
    }

    protected int getTime() {
        return getMascot().getTime() - startTime;
    }

    protected void setTime(final int time) {
        startTime = getMascot().getTime() - time;
    }

    private int getDuration() throws VariableException {
        int d = eval(schema.getString(PARAMETER_DURATION), Number.class, DEFAULT_DURATION).intValue();
        return this instanceof Stay ? com.group_finity.mascot.NeuroExtras.scaleStay(d) : d;
    }

    private boolean isEffective() throws VariableException {
        return eval(schema.getString(PARAMETER_CONDITION), Boolean.class, DEFAULT_CONDITION);
    }

    public boolean isDraggable() throws VariableException {
        return eval(schema.getString(PARAMETER_DRAGGABLE), Boolean.class, DEFAULT_DRAGGABLE);
    }

    protected String getAffordance() throws VariableException {
        return eval(schema.getString(PARAMETER_AFFORDANCE), String.class, DEFAULT_AFFORDANCE);
    }

    protected <T> T eval(final String name, final Class<T> type, final T defaultValue) throws VariableException {
        variableLock.readLock().lock();
        try {
            final Variable variable = getVariables().getRawMap().get(name);
            if (variable != null) {
                return type.cast(variable.get(getVariables()));
            }
        } finally {
            variableLock.readLock().unlock();
        }
        return defaultValue;
    }
}
