package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Props;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.List;
import java.util.ResourceBundle;

/** Goes to one of the things of Props (a bottle, a memory module) and drinks or eats it. Pictures, one step each: Walk, Run, In (picks it up), Gets (it is put into her hands), then all of it; the last ones (Idle, a ring): waits below the mouse that holds it. */
public class Taste extends BorderedAction {
    private int phase, step, way;                                              // 0 on the way, 1 has it
    private boolean over;

    public Taste(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    private int number(String name) throws VariableException { return this.eval(name, Number.class, 0).intValue(); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); phase = step = way = 0; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int walk = number("Walk"), run = number("Run"), in = number("In"), gets = number("Gets"), idle = number("Idle"), first = walk + run, body = a.getDuration() - first - in - gets - idle;
        if (phase == 0) {
            Point to = Props.place(m);
            if (to == null) { over = true; a.apply(m, 0); return; }
            int d = to.x - m.getAnchor().x, far = Math.abs(d);
            if (far > (Props.waits(m) ? 9 : 4)) {
                m.setLookRight(d > 0);
                boolean fast = run > 0 && far > 22;
                for (int i = far > 40 ? Math.max(1, number("Fast")) : 1; i > 0; i--) { a.apply(m, fast ? walk + step % run : step % Math.max(1, walk)); step++; }
                if ((to.x - m.getAnchor().x > 0) != (d > 0)) m.setAnchor(new Point(to.x, m.getAnchor().y));
                return;
            }
            if (Props.waits(m) && !Props.reaches(m)) { a.apply(m, idle > 0 ? first + in + gets + body + step++ % idle : 0); return; }
            way = Props.take(m);
            if (way < 0) { over = true; a.apply(m, 0); return; }
            phase = 1; step = way == 0 ? 0 : way == 1 ? in : in + gets + 40;       // 40: one bite with its chewing is gone already
        }
        int now = step++;
        if (way == 0 && step == in) step = in + gets;
        if (now >= in + gets && !Props.step(m, now - in - gets)) { over = true; a.apply(m, 0); return; }
        a.apply(m, first + now);
        if (step >= in + gets + body) { over = true; Props.done(m); }
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
