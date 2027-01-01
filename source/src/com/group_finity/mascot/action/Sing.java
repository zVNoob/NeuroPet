package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Frames;
import com.group_finity.mascot.neuro.Songs;
import com.group_finity.mascot.script.VariableMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.WeakHashMap;

/**
 * Sings at the microphone. The place in the song tells which picture is seen (see Songs): how she moves goes with its beat, the mouth with its voice.
 * <p>
 * The pictures are, one step each (P for a beat): she takes the microphone (P); quiet (2P), loud (2P), from quiet to loud (P), from loud to quiet (P), each of these three
 * times: mouth shut, a little open, wide open; she lets go of it (P).
 */
public class Sing extends BorderedAction {
    /** When she stood there the last time (step counter and time): a click on her starts the action anew, but she does not take the microphone again. */
    private static final Map<Mascot, Long> stood = Collections.synchronizedMap(new WeakHashMap<Mascot, Long>());

    /** Is she in it, no longer waiting for the beat? */
    private static final Map<Mascot, Boolean> begun = Collections.synchronizedMap(new WeakHashMap<Mascot, Boolean>());
    static boolean begun(Mascot m) { return Boolean.TRUE.equals(begun.get(m)); }

    private int step, out;
    private boolean in, over;

    public Sing(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    /** Does she stand there, ready to sing? */
    public static boolean ready(Mascot m) { Long t = stood.get(m); return t != null && System.currentTimeMillis() - t < 400; }

    @Override public void init(Mascot mascot) throws VariableException {
        super.init(mascot);
        step = 0; out = -1; over = false;
        in = ready(mascot);
    }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Border b = this.getBorder();
        if (b != null && !b.isOn(this.getMascot().getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int P = this.eval("Beat", Number.class, 12).intValue(), at, all = a.getDuration();
        Songs.Look l = Songs.look(this.getMascot());
        if (l == null || out >= 0) {                                                                // the song is over
            at = all - P + Math.max(0, ++out);
            if (at >= all) { over = true; at = all - 1; }
            if (step < P / 2 && !in) over = true;                                                   // she has not even begun
        } else {
            if (step < P && !in) at = step++;
            else {
                stood.put(this.getMascot(), System.currentTimeMillis());
                double q = l.beat;
                if (!in) {                                                                          // waits for a beat at which one can come in
                    if (l.moving && (l.kind == 'a' && q % 2 < 0.2 || l.kind == 'u')) in = true;
                    else if (l.moving && l.kind == 'b' && q % 2 >= 1) { l.kind = 'u'; q -= Math.floor(q); if (q > 0.9) in = true; }
                    else { l.kind = 'a'; q = 0; }
                }
                begun.put(this.getMascot(), in);
                double way = in ? -1 : Ride.way(this.getMascot());
                if (way >= 0) {                                                                     // the turtle is on its way to her: once from side to side, and there it is
                    int i = way < 1 ? (int) (way * 2 * P) : (int) ((way - 1) * P + 0.01);
                    if (!Frames.on()) i -= i % (P / 2);
                    a.apply(this.getMascot(), way < 1 ? P + Math.min(i, 2 * P - 1) : 19 * P + Math.min(i, P - 1));
                    return;
                }
                boolean two = l.kind == 'a' || l.kind == 'b';
                int n = two ? 2 * P : P, k = l.kind == 'a' ? 0 : l.kind == 'b' ? 6 * P : l.kind == 'u' ? 12 * P : 15 * P, i = Math.max(0, Math.min(n - 1, (int) ((two ? q % 2 : Math.min(q, 0.999)) * P)));
                if (!Frames.on()) i -= i % (P / 2);
                at = P + k + l.mouth * n + i;
            }
        }
        a.apply(this.getMascot(), Math.min(at, all - 1));
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
