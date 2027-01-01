package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Cookie;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.List;
import java.util.ResourceBundle;

/** Her cookie is in the hand of the user: she runs after it, hops for it with both arms up, and takes it back when it comes low enough (Cookie). Pictures, one step each: Walk, Run, In (lifts her arms), and the rest: one hop. */
public class Want extends BorderedAction {
    private int step, beg;
    private boolean over;

    public Want(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); step = 0; beg = -1; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int walk = this.eval("Walk", Number.class, 28).intValue(), run = this.eval("Run", Number.class, 20).intValue(), in = this.eval("In", Number.class, 6).intValue(), first = walk + run, hop = a.getDuration() - first - in;
        Point to = Cookie.wanted(m);
        if (to == null) {                                                                           // it is gone: the arms down again
            if (beg <= 0) { over = true; a.apply(m, first); return; }
            beg = Math.min(beg, in) - 1;
            a.apply(m, first + beg);
            if (beg <= 0) over = true;
            return;
        }
        int d = to.x - m.getAnchor().x, far = Math.abs(d);
        if (Cookie.lies(m)) {                                                                       // it lies on the floor: arms down, and there she runs
            if (beg > 0) { beg = Math.min(beg, in) - 2; a.apply(m, first + Math.max(0, beg)); return; }
            beg = -1;
            if (far <= 14) { over = Cookie.picks(m); a.apply(m, first); return; }
        }
        if (Cookie.awaits(m)) { if (beg < 0 || far > 40) m.setLookRight(d > 0); }                       // it is thrown to her: she stands and waits for it
        else if (beg >= in && (beg - in) % hop != 0 ? false : far > (beg >= 0 ? 46 : 12)) {               // a hop that has begun is finished first
            beg = -1;
            Point was = m.getAnchor();
            m.setLookRight(d > 0);
            a.apply(m, far > 40 && run > 0 ? walk + step % run : step % walk);
            step++;
            if ((to.x - m.getAnchor().x > 0) != (d > 0)) m.setAnchor(new Point(to.x, m.getAnchor().y));
            if (b == null || b.isOn(m.getAnchor())) return;
            m.setAnchor(was);                                                                       // the edge of a window: no farther
        }
        beg = beg < 0 ? 0 : beg + 1;
        a.apply(m, first + (beg < in ? beg : in + (beg - in) % hop));
        if (beg >= in && Cookie.reaches(m)) over = Cookie.regained(m);
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
