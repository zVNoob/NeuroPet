package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Frames;
import com.group_finity.mascot.neuro.HeadSeat;
import com.group_finity.mascot.neuro.Songs;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.WeakHashMap;

/**
 * The turtle jumps on the head of the one who sings (once round in its shell on the way), and sings Vedal's part from there. Its pictures have the same numbers as hers (see Sing), once for each of the girls,
 * and the movement of her head is in them: it only has to stay in one place. When she is gone, it falls down.
 */
public class Ride extends ActionBase {
    private static final Map<Mascot, Long> sat = Collections.synchronizedMap(new WeakHashMap<Mascot, Long>());
    /** Is it up there? */
    public static boolean up(Mascot m) { Long t = sat.get(m); return t != null && System.currentTimeMillis() - t < 400; }

    /** For the one it jumps to: 0..1 on the way, 1..2 coming down on her head; below 0: no. */
    static double way(Mascot on) { double[] w = ways.get(on); return w != null && System.nanoTime() - w[1] < 2e8 ? w[0] : -1; }
    private static final Map<Mascot, double[]> ways = Collections.synchronizedMap(new WeakHashMap<Mascot, double[]>());
    private static void way(Mascot on, double p) { ways.put(on, new double[]{p, System.nanoTime()}); }

    private Point from;
    private static final int CROUCH = 6, AIR = 24, LAND = 12;                                        // pictures of the way up (put_ride.py)
    private int step, steps, lost, down;
    private boolean over;
    private Point goal;

    public Ride(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    @Override public void init(Mascot mascot) throws VariableException {
        super.init(mascot);
        from = new Point(mascot.getAnchor());
        step = lost = 0; down = -1; over = false; goal = null;
        steps = up(mascot) ? -1 : 0;                                                                // only clicked on: it sits there already
    }

    @Override protected void tick() throws LostGroundException, VariableException {
        Mascot m = this.getMascot();
        Animation a = this.getAnimation();
        if (a != null && (down >= 0 || HeadSeat.leaves(m) && steps < 0)) { hop(m, a); return; }
        Mascot on = Songs.mount(m);
        boolean song = on != null;
        if (on == null) on = HeadSeat.mount(m);
        if (on != null && !song && HeadSeat.leaves(m) && steps < 0) { hop(m, a); return; }
        if (a == null || on == null && (steps >= 0 || ++lost > 4)) throw new LostGroundException();
        if (on == null) return;
        int P = this.eval("Beat", Number.class, 12).intValue(), who = 0, jump = 54 * P;
        Point to = new Point(on.getAnchor());
        String[] seats = this.eval("Seat", String.class, "").trim().split("\\s+");
        for (int i = 0; i < seats.length; i++) if (seats[i].startsWith(on.getImageSet() + "=")) {
            String[] p = seats[i].substring(seats[i].indexOf('=') + 1).split(",");
            double s = Songs.scaling();
            who = i;
            to.translate((int) Math.round(Integer.parseInt(p[0]) * s * (on.isLookRight() ? -1 : 1)), (int) Math.round(Integer.parseInt(p[1]) * s));
        }
        if (steps >= 0) {                                                                           // through the air
            if (steps == 0) { steps = (int) Math.max(15, Math.min(38, from.distance(to) / 16)); if (to.x != from.x) m.setLookRight(to.x > from.x); }
            way(on, Math.min(0.999, step / (double) (CROUCH + steps)));
            if (step < CROUCH) { a.apply(m, jump + step++); return; }                                // gets ready
            double p = Math.min(1, (++step - CROUCH) / (double) steps), h = 46 + 0.12 * Math.abs(to.x - from.x);
            m.setAnchor(new Point((int) Math.round(from.x + (to.x - from.x) * p), (int) Math.round(from.y + (to.y - from.y) * p - 4 * h * p * (1 - p))));
            if (p > 0.5) m.setLookRight(on.isLookRight());                                          // it is in its shell just now: nobody sees it turn round
            if (p < 1) { a.apply(m, jump + CROUCH + Math.min(AIR - 1, (int) (p * AIR))); return; }
            m.setAnchor(to);
            m.setLookRight(on.isLookRight());
            int l = step - CROUCH - steps;                                                          // on her head: flat, and up again
            if (l < LAND && !(song && Sing.begun(on))) {                                                      // while she sings already there is no time for that
                way(on, 1 + l / (double) LAND);
                a.apply(m, jump + CROUCH + AIR + who * LAND + l); return; }
            steps = -1;
            HeadSeat.seated(m);
        }
        sat.put(m, System.currentTimeMillis());
        m.setLookRight(on.isLookRight());
        m.setAnchor(to);
        if (!song) {                                                                                // only sitting there
            int i = (int) (HeadSeat.beat() % 2 * P);
            if (!Frames.on()) i -= i % (P / 2);
            a.apply(m, who * 18 * P + i);
            return;
        }
        Songs.Look l = Songs.look(m);
        int at = 0;
        if (l != null) {
            boolean in = Sing.begun(on), two = !in || l.kind == 'a' || l.kind == 'b';
            char k = in ? l.kind : 'a';
            int n = two ? 2 * P : P, i = !in ? 0 : Math.max(0, Math.min(n - 1, (int) ((two ? l.beat % 2 : Math.min(l.beat, 0.999)) * P)));
            if (!Frames.on()) i -= i % (P / 2);
            at = (k == 'a' ? 0 : k == 'b' ? 6 * P : k == 'u' ? 12 * P : 15 * P) + l.mouth * n + i;
        }
        a.apply(m, who * 18 * P + at);
    }

    /** Down again, beside her: through the air as it came, and then it stands up. */
    private void hop(Mascot m, Animation a) throws VariableException {
        int P = this.eval("Beat", Number.class, 12).intValue(), jump = 54 * P, air = 20;
        if (down < 0) {
            down = 0; from = new Point(m.getAnchor());
            Mascot her = HeadSeat.mount(m);
            int floor = her == null ? from.y : her.getAnchor().y, far = (int) (112 * Songs.scaling()), l = m.getEnvironment().getWorkArea().getLeft() + far, r = m.getEnvironment().getWorkArea().getRight() - far;
            boolean right = m.isLookRight();
            if (right ? from.x + far > r : from.x - far < l) right = !right;
            goal = new Point(from.x + (right ? far : -far), floor);
            m.setLookRight(right);
        }
        double p = Math.min(1, ++down / (double) air), h = 34 * Songs.scaling();
        if (p < 1) {
            m.setAnchor(new Point((int) Math.round(from.x + (goal.x - from.x) * p), (int) Math.round(from.y + (goal.y - from.y) * p * p - 4 * h * p * (1 - p))));
            a.apply(m, jump + CROUCH + Math.min(AIR - 1, (int) (p * AIR)));
            return;
        }
        m.setAnchor(goal);
        int k = CROUCH - 1 - (down - air);                                                          // flat on its feet, and up
        a.apply(m, jump + Math.max(0, k));
        if (k <= 0) { over = true; HeadSeat.down(m); }
    }

    @Override public boolean hasNext() throws VariableException { return !over; }
}
