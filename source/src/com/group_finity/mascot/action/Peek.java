package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Hide;
import com.group_finity.mascot.script.VariableMap;
import java.util.List;
import java.util.ResourceBundle;

/** Hide and seek: she stands (and blinks) where Hide puts her. */
public class Peek extends ActionBase {
    private boolean over;
    public Peek(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }
    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); over = false; }
    @Override protected void tick() throws LostGroundException, VariableException {
        Mascot m = this.getMascot(); if (!Hide.step(m)) { over = true; return; }
        Animation a = this.getAnimation(); if (a != null) a.apply(m, this.getTime());
    }
    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
