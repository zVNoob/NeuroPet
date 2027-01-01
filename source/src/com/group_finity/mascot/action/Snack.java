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

/**
 * Goes to a cookie (or to somebody who has one), takes it and eats it in so many bites. Where it is and whether it is still there: Cookie.
 * Pictures, one step each: Walk, Run, In (picks it up from the floor), Gets (it is put into her hands), Catch (jumps and catches it), Snatch (jumps and takes it out of the hand of the user), these four once more for a cookie with one bite, two and three gone (Sets), Bites times the same number, Out: afterwards.
 */
public class Snack extends BorderedAction {
    private int phase, step, way, set;                                         // 0 on the way, 1 takes it, 2 eats, 3 is done (or it has been taken away)
    private boolean over;

    public Snack(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    private int number(String name, int without) throws VariableException { return this.eval(name, Number.class, without).intValue(); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); phase = step = way = set = 0; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int walk = number("Walk", 0), run = number("Run", 0), floor = number("In", 1), bites = Math.max(1, number("Bites", 4)), first = walk + run, out = number("Out", floor);
        int[] ways = {floor, number("Gets", 0), number("Catch", 0), number("Snatch", 0)};
        int sets = Math.max(1, number("Sets", 1)), in = (ways[0] + ways[1] + ways[2] + ways[3]) * sets, one = (a.getDuration() - first - in - out) / bites;
        if (phase == 0) {
            if (step == 0 && way == 0) { way = Cookie.comesFlying(m); set = Math.min(sets - 1, Cookie.eaten(m)); }                    // 2 it flies to her, 3 out of the hand
            if (way > 1 && ways[way] > 0) {                                              // the cookie goes into the hands of the picture
                if (step == (way == 2 ? 4 : 6) && !Cookie.take(m)) { over = true; a.apply(m, first + in + one * bites + out - 1); return; }
                a.apply(m, begin(ways, first) + step);
                if (++step >= ways[way]) { phase = 2; step = 0; }
                return;
            }
            Point to = Cookie.place(m);
            if (to == null) { over = true; a.apply(m, first + in + one * bites + out - 1); return; }
            int d = to.x - m.getAnchor().x, far = Math.abs(d);
            if (far > 5) {
                boolean fast = run > 0 && far > 22;
                m.setLookRight(d > 0);
                a.apply(m, fast ? walk + step % run : step % Math.max(1, walk));
                step++;
                if (far > 30 && number("Slow", 1) == 1) { a.apply(m, fast ? walk + step % run : step % Math.max(1, walk)); step++; }          // the turtle hurries
                if ((to.x - m.getAnchor().x > 0) != (d > 0)) m.setAnchor(new Point(to.x, m.getAnchor().y));
                return;
            }
            way = Cookie.fromHand(m) && ways[1] > 0 ? 1 : 0; set = Math.min(sets - 1, Cookie.eaten(m));
            if (!Cookie.take(m)) { over = true; a.apply(m, first + in + one * bites + out - 1); return; }
            phase = 1; step = 0;
        }
        int n = Cookie.bites(m);
        if (n < 0 && phase < 3) { phase = 3; step = 0; }                       // gone: somebody has it now
        if (phase == 1) { a.apply(m, begin(ways, first) + step++); if (step >= ways[way]) { phase = 2; step = 0; } return; }
        if (phase == 2) {
            int slow = Math.max(1, number("Slow", 1)), chew = number("Chew", 0), i = step / slow;                      // the bite, and then she chews for a while: the pictures from Chew on, so many Times
            a.apply(m, first + in + n * one + (i < chew ? i : chew + (i - chew) % (one - chew)));
            if (step == slow && Cookie.waits(m)) step--;                         // its owner is coming: the last bite can wait
            if (step == (chew > 0 ? 4 : 3) * slow) Cookie.crunch(m);
            if (n == 0 && step == 1 || n == bites - 1 && step == 0) Cookie.alone(m, n == 0);
            if (++step >= slow * (chew + (one - chew) * Math.max(1, number("Times", 1)))) { step = 0; if (!Cookie.bitten(m, bites)) { phase = 3; } }
            return;
        }
        a.apply(m, first + in + one * bites + step);
        if (++step >= out) over = true;
    }

    /** The first picture of this way to get it. */
    private int begin(int[] ways, int first) { int n = first; for (int i = 0; i < way; i++) n += ways[i]; return n + set * (ways[0] + ways[1] + ways[2] + ways[3]); }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
