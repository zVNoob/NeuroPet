package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Roles;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.List;
import java.util.ResourceBundle;

/** Has a part in something that several of them do together (Roles: paper-scissors-stone, a photograph): goes to its place, turns round and shows the picture it is told. Pictures, one step each: Walk, Run, and the rest. */
public class Role extends BorderedAction {
    private int step;
    private boolean over;

    public Role(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); step = 0; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        Roles.Part p = Roles.of(m);
        if (a == null) { over = true; return; }
        int walk = this.eval("Walk", Number.class, 0).intValue(), run = this.eval("Run", Number.class, 0).intValue(), first = walk + run;
        if (p == null) { over = true; a.apply(m, first); return; }
        int d = p.x - m.getAnchor().x, far = Math.abs(d);
        if (!p.there && far > 3) {
            Point was = m.getAnchor();
            m.setLookRight(d > 0);
            int hurry = "Tuteling".equals(m.getImageSet()) && far > 8 ? 3 : 1;                       // everybody waits for the turtle
            for (int i = 0; i < hurry; i++) { a.apply(m, run > 0 && far > 150 ? walk + step % run : step % Math.max(1, walk)); step++; }
            if ((p.x - m.getAnchor().x > 0) != (d > 0)) m.setAnchor(new Point(p.x, m.getAnchor().y));       // not past it
            if (b == null || b.isOn(m.getAnchor())) return;
            m.setAnchor(was);                                                                       // the edge of a window: here, then
        }
        p.there = true;
        m.setLookRight(p.right);
        a.apply(m, first + Math.max(0, Math.min(a.getDuration() - first - 1, p.picture(System.currentTimeMillis()))));
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
