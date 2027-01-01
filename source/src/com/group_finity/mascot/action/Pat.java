package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Petting;
import com.group_finity.mascot.script.VariableMap;
import java.util.List;
import java.util.ResourceBundle;

/** A hand strokes the head: it leans to where the hand is and gives way under it. Pictures: 9 leans (left to right) x 3 (how far down), put_pat.py; Petting tells which one. */
public class Pat extends BorderedAction {
    private int step;

    public Pat(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); step = 0; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        step++;
        if (a != null) a.apply(m, Math.min(a.getDuration() - 1, Petting.lean(m)));
    }

    @Override public boolean hasNext() throws VariableException { return super.hasNext() && (step < 3 || Petting.isOn(this.getMascot())); }
}
