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

/** The turtle after the banana rum: it goes about, now faster, now slower, and not always where it was going; and it has the hiccups. Pictures: Ring (a ring), Hic. */
public class Tipsy extends BorderedAction {
    private int step, hic, wait, stay;
    private double rest;
    private boolean over;

    public Tipsy(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); step = 0; hic = -1; wait = 50; stay = 0; rest = 0; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int ring = this.eval("Ring", Number.class, 1).intValue(), n = this.eval("Hic", Number.class, 0).intValue();
        if (hic >= 0) {
            a.apply(m, ring + hic);
            if (++hic >= n) { hic = -1; wait = 70 + (int) (Math.random() * 110); step = 0; if (Math.random() < 0.45) m.setLookRight(!m.isLookRight()); }
            return;
        }
        a.apply(m, step % ring);
        step++;
        if (step % ring == 0 || step % ring == ring / 2) {                          // upright: here it can change without a jump
            if (!Props.tipsy(m)) { over = true; return; }
            if (n > 0 && wait <= 0) { hic = 0; Props.hic(m); return; }
            stay = Math.random() < 0.18 ? ring / 2 : 0;
        }
        wait--;
        if (stay > 0) { stay--; return; }
        rest += (0.75 + 0.75 * Math.sin(4 * Math.PI * step / ring + 1.1) * Math.sin(2 * Math.PI * step / ring)) * Double.parseDouble(com.group_finity.mascot.Main.getInstance().getProperties().getProperty("Scaling", "1.0")) * 1.25;
        int go = (int) rest; rest -= go;
        if (go <= 0) return;
        Point was = m.getAnchor(), to = new Point(was.x + (m.isLookRight() ? go : -go), was.y);
        m.setAnchor(to);
        com.group_finity.mascot.environment.Area w = m.getEnvironment().getWorkArea();
        if (to.x < w.getLeft() + 34 || to.x > w.getRight() - 34 || b != null && !b.isOn(to)) { m.setAnchor(was); m.setLookRight(!m.isLookRight()); }
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
