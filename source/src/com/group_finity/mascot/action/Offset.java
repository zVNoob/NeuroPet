package com.group_finity.mascot.action;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.script.VariableMap;

import java.util.ResourceBundle;

/**
 * Action for offsetting. Reads scaling before {@code super.init()} so {@code apply()} sees the scale factor.
 */
public class Offset extends InstantAction {
    private static final String PARAMETER_OFFSETX = "X";
    private static final int DEFAULT_OFFSETX = 0;

    private static final String PARAMETER_OFFSETY = "Y";
    private static final int DEFAULT_OFFSETY = 0;

    private double scaling;

    public Offset(final String name, final ResourceBundle schema, final VariableMap context) {
        super(name, schema, context);
    }

    @Override
    public void init(final Mascot mascot) throws VariableException {
        scaling = Main.getInstance().getSettings().scaling;
        super.init(mascot);
    }

    @Override
    protected void apply() throws VariableException {
        getMascot().getAnchor().translate(
                (int) (getOffsetX() * scaling),
                (int) (getOffsetY() * scaling));
    }

    private int getOffsetX() throws VariableException {
        return eval(getSchema().getString(PARAMETER_OFFSETX), Number.class, DEFAULT_OFFSETX).intValue();
    }

    private int getOffsetY() throws VariableException {
        return eval(getSchema().getString(PARAMETER_OFFSETY), Number.class, DEFAULT_OFFSETY).intValue();
    }
}
