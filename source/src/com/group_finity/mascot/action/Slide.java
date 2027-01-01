package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Shell;
import com.group_finity.mascot.neuro.Songs;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.List;
import java.util.ResourceBundle;

/**
 * The turtle has been pushed while it hides in its shell: it slides over the floor like a curling stone and whirls round, bounces off the edges of the screen and off the others, and comes to rest.
 * Pictures: once round (Round), then tipping over a little after a bump (Bump). See Shell.
 */
public class Slide extends BorderedAction {
    private double v, x, turn;
    private int bump;
    private boolean over;

    public Slide(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException {
        super.init(mascot);
        v = Shell.push(mascot);
        x = mascot.getAnchor().x;
        turn = 0; bump = -1; over = false;
        mascot.setLookRight(false);
    }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) { Shell.falls(m, v); throw new LostGroundException(); }
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int round = this.eval("Round", Number.class, 24).intValue(), tip = a.getDuration() - round;
        double big = Songs.scaling(), side = 32 * big;
        if (Math.abs(m.getAnchor().x - x) > 3) x = m.getAnchor().x;                            // somebody has moved it
        x += v;
        Area w = m.getEnvironment().getWorkArea();
        boolean hit = false;
        if (x < w.getLeft() + side && v < 0 || x > w.getRight() - side && v > 0) { x = v < 0 ? w.getLeft() + side : w.getRight() - side; hit = Math.abs(v) > 5 * big; v *= -0.72; }
        double after = Shell.meets(m, x, v);
        if (after != v) { hit = true; v = after; }
        if (hit) { bump = 0; Shell.bumped(m); }
        turn += v * 0.14 / big;
        v *= 0.976;
        v -= Math.signum(v) * Math.min(Math.abs(v), 0.1 * big);
        int p = (int) Math.floor(turn) % round;
        if (p < 0) p += round;
        boolean slow = Math.abs(v) < 1.6 * big;
        if (slow && p != 0) { turn += turn >= 0 ? 1 : -1; if (Math.abs(v) < 0.8 * big) v = Math.signum(v == 0 ? turn : v) * 0.8 * big; }                // the last bit of the way round: it ends as it was before
        int i = p;
        if (bump >= 0) { if (bump < tip && slow) i = round + bump; if (++bump >= tip) bump = -1; }
        a.apply(m, i);
        m.setAnchor(new Point((int) Math.round(x), m.getAnchor().y));
        if (slow && p == 0) { over = true; Shell.rests(m); }
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
