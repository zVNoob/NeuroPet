package com.group_finity.mascot.action;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.NeuroExtras;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.MascotEnvironment;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.script.VariableMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.util.List;
import java.util.ResourceBundle;

/**
 * Falling action with NeuroPet's thrown-velocity hook and upward-jump takeoff guard.
 */
public class Fall extends ActionBase {
    private static final Logger log = LoggerFactory.getLogger(Fall.class);

    private static final String PARAMETER_INITIALVX = "InitialVX";
    private static final int DEFAULT_INITIALVX = 0;

    private static final String PARAMETER_INITIALVY = "InitialVY";
    private static final int DEFAULT_INITIALVY = 0;

    private static final String PARAMETER_RESISTANCEX = "ResistanceX";
    private static final double DEFAULT_RESISTANCEX = 0.05;

    private static final String PARAMETER_RESISTANCEY = "ResistanceY";
    private static final double DEFAULT_RESISTANCEY = 0.1;

    private static final String PARAMETER_GRAVITY = "Gravity";
    private static final double DEFAULT_GRAVITY = 2;

    private static final String VARIABLE_VELOCITYX = "VelocityX";
    private static final String VARIABLE_VELOCITYY = "VelocityY";

    private double velocityX;
    private double velocityY;
    private double modX;
    private double modY;
    protected double scaling;
    private int neuroGen = -1;
    private boolean neuroOff = false;

    public Fall(final String name, final ResourceBundle schema, final List<Animation> animations,
                final VariableMap context) {
        super(name, schema, animations, context);
    }

    @Override
    public void init(final Mascot mascot) throws VariableException {
        super.init(mascot);
        neuroOff = false;
        scaling = Main.getInstance().getSettings().scaling;
        velocityX = getInitialVx() * scaling;
        velocityY = getInitialVy() * scaling;
        double[] neuroPending = NeuroExtras.takePendingVelocity(mascot);
        if (neuroPending != null) {
            velocityX = neuroPending[0];
            velocityY = neuroPending[1];
        }
        neuroGen = NeuroExtras.takeThrowGeneration(mascot);
    }

    @Override
    public boolean hasNext() throws VariableException {
        if (!super.hasNext()) {
            return false;
        }

        final Point anchor = getMascot().getAnchor();
        boolean onFloor = getEnvironment().getFloor().isOn(anchor);
        boolean onWall = getEnvironment().getWall().isOn(anchor);
        // Jump starts on the floor: don't immediately cancel on the first tick before leaving the ground.
        if (!neuroOff && velocityY < -1.0 && !onWall) {
            onFloor = false;
        }
        return (velocityY < 0 || !onFloor) && !onWall;
    }

    @Override
    protected void tick() throws LostGroundException, VariableException {
        neuroOff = true;
        final Mascot mascot = getMascot();
        if (velocityX != 0) {
            mascot.setLookRight(velocityX > 0);
        }

        velocityX = velocityX - velocityX * getResistanceX();
        velocityY = velocityY - velocityY * getResistanceY() + getGravity() * scaling;

        putVariable(getSchema().getString(VARIABLE_VELOCITYX), velocityX);
        putVariable(getSchema().getString(VARIABLE_VELOCITYY), velocityY);

        modX += velocityX % 1;
        modY += velocityY % 1;

        final int dx = (int) Math.round(velocityX + modX);
        final int dy = (int) Math.round(velocityY + modY);

        modX %= 1;
        modY %= 1;

        int dev = Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)));
        final Point anchor = mascot.getAnchor();
        final int initialX = anchor.x;
        final int initialY = anchor.y;
        final MascotEnvironment environment = getEnvironment();

        OUTER:
        for (int i = 0; i <= dev; i++) {
            int x = initialX + dx * i / dev;
            int y = initialY + dy * i / dev;

            if (dy > 0) {
                for (int j = -80; j <= 0; j++) {
                    anchor.setLocation(x, y + j);
                    if (environment.getFloor(true).isOn(anchor)) {
                        break OUTER;
                    }
                }
            } else {
                anchor.setLocation(x, y);
            }
            if (environment.getWall(true).isOn(anchor)) {
                break;
            }
        }

        if (neuroGen >= 0) {
            double[] neuroV = NeuroExtras.onThrownTick(mascot, velocityX, velocityY, neuroGen);
            if (neuroV != null) {
                velocityX = neuroV[0];
                velocityY = neuroV[1];
            }
        }

        getAnimation().apply(mascot, getTime());
    }

    private int getInitialVx() throws VariableException {
        return eval(getSchema().getString(PARAMETER_INITIALVX), Number.class, DEFAULT_INITIALVX).intValue();
    }

    private int getInitialVy() throws VariableException {
        return eval(getSchema().getString(PARAMETER_INITIALVY), Number.class, DEFAULT_INITIALVY).intValue();
    }

    private double getResistanceX() throws VariableException {
        return eval(getSchema().getString(PARAMETER_RESISTANCEX), Number.class, DEFAULT_RESISTANCEX).doubleValue();
    }

    private double getResistanceY() throws VariableException {
        return eval(getSchema().getString(PARAMETER_RESISTANCEY), Number.class, DEFAULT_RESISTANCEY).doubleValue();
    }

    private double getGravity() throws VariableException {
        return eval(getSchema().getString(PARAMETER_GRAVITY), Number.class, DEFAULT_GRAVITY).doubleValue();
    }
}
