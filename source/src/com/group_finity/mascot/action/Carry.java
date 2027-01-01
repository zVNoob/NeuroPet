package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Frames;
import com.group_finity.mascot.neuro.HeadSeat;
import com.group_finity.mascot.script.VariableMap;
import java.util.List;
import java.util.ResourceBundle;

/** She has the turtle on her head and rocks a little with it (HeadSeat, Ride). Pictures, one step each: In (from standing), 2 beats of rocking, and what she does when it comes down on her (one beat). They have the numbers of its pictures, so that both move as one. */
public class Carry extends BorderedAction {
    private int step, out;
    private boolean over;

    public Carry(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); step = 0; out = -1; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int P = this.eval("Beat", Number.class, 12).intValue(), in = this.eval("In", Number.class, 8).intValue(), at;
        if (out >= 0) { at = in - 1 - out++; if (at <= 0) { over = true; at = 0; } }
        else if (step < in) at = step++;
        else {
            double way = Ride.way(m);
            int i;
            if (!HeadSeat.sits() && way >= 1) i = 2 * P + Math.min(P - 1, (int) ((way - 1) * P + 0.01));
            else if (!HeadSeat.sits() && way >= 0) i = Math.min(2 * P - 1, (int) (way * 2 * P));
            else i = (int) (HeadSeat.beat() % 2 * P);
            if (!HeadSeat.carried(m) && (i % (2 * P) < 2 || step++ > in + 4 * P)) { out = 0; i = 0; }       // it is gone: she stands still again
            if (!Frames.on()) i -= i % (P / 2);
            at = in + i;
        }
        a.apply(m, Math.min(at, a.getDuration() - 1));
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
