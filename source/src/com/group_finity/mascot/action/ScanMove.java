package com.group_finity.mascot.action;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.neuro.Cookie;
import com.group_finity.mascot.neuro.Errand;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.script.VariableMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.ResourceBundle;

/**
 * Neuro Combined: ScanMove with partner lookup by affordance or by image set ("@Set"),
 * alternatives separated by '|', grace period when target briefly stops broadcasting,
 * same-floor snapping, and a "target" script variable.
 */
public class ScanMove extends BorderedAction {
    private static final Logger log = LoggerFactory.getLogger(ScanMove.class);

    private static final String PARAMETER_BEHAVIOR = "Behaviour";
    private static final String DEFAULT_BEHAVIOR = "";

    private static final String PARAMETER_TARGETBEHAVIOR = "TargetBehaviour";
    private static final String DEFAULT_TARGETBEHAVIOR = "";

    private static final int GRACE_TICKS = 25;

    private WeakReference<Mascot> target;
    private int lastSeen = 0;
    private boolean fired = false;

    public ScanMove(final String name, final ResourceBundle schema, final List<Animation> animations,
                    final VariableMap context) {
        super(name, schema, animations, context);
    }

    @Override
    public boolean hasNext() throws VariableException {
        if (getMascot().getManager() == null) {
            return super.hasNext();
        }
        if (fired || !super.hasNext()) {
            return false;
        }
        String spec = getAffordance();
        Mascot t = target == null ? null : target.get();
        if (t == null) {
            t = NeuroExtras.findTarget(getMascot(), spec);
            if (t == null) {
                return false;
            }
            target = new WeakReference<>(t);
            lastSeen = getTime();
            Errand.runsTo(getMascot(), t);
        }
        if (t.getManager() == null || t.isDragging() || Cookie.dines(t)) {
            return false;
        }
        if (NeuroExtras.stillValid(getMascot(), t, spec) || Errand.inTheAir(t)) {
            lastSeen = getTime();
        } else if (getTime() - lastSeen > GRACE_TICKS) {
            return false;
        }
        putVariable("target", t);
        return true;
    }

    @Override
    protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot self = getMascot();
        if (getBorder() != null && !getBorder().isOn(self.getAnchor())) {
            log.info("Lost Ground ({},{})", self, this);
            throw new LostGroundException();
        }
        Mascot t = target == null ? null : target.get();
        if (t == null) {
            return;
        }
        int targetX = t.getAnchor().x;
        int targetY = t.getAnchor().y;
        if (self.getAnchor().x != targetX) {
            self.setLookRight(self.getAnchor().x < targetX);
        }
        Animation animation = getAnimation();
        if (animation != null) {
            animation.apply(self, getTime());
        }
        Point anchor = self.getAnchor();
        if (self.isLookRight() && anchor.x >= targetX || !self.isLookRight() && anchor.x <= targetX) {
            anchor.setLocation(targetX, anchor.y);
        }
        if (Math.abs(anchor.y - targetY) <= 4) {
            anchor.setLocation(anchor.x, targetY);
        }
        if (anchor.x == targetX && anchor.y == targetY && !t.isDragging() && t.getManager() != null) {
            String b = getBehavior();
            String tb = getTargetBehavior();
            fired = true;
            NeuroExtras.markBusy(self, 6000);
            NeuroExtras.markBusy(t, 6000);
            if ("Tuteling".equals(t.getImageSet())) {
                NeuroExtras.markRest(t, 20000);
            }
            log.info("NeuroInteract: {}[{}] {} -> {}[{}] {}", self, self.getImageSet(), b, t, t.getImageSet(), tb);
            try {
                self.setBehavior(Main.getInstance().getConfiguration(self.getImageSet()).buildBehavior(b));
                t.setBehavior(Main.getInstance().getConfiguration(t.getImageSet()).buildBehavior(tb));
            } catch (Exception e) {
                log.warn("NeuroInteract failed", e);
            }
        }
    }

    private String getBehavior() throws VariableException {
        return eval(getSchema().getString(PARAMETER_BEHAVIOR), String.class, DEFAULT_BEHAVIOR);
    }

    private String getTargetBehavior() throws VariableException {
        return eval(getSchema().getString(PARAMETER_TARGETBEHAVIOR), String.class, DEFAULT_TARGETBEHAVIOR);
    }
}
