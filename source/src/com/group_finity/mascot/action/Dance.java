package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Frames;
import com.group_finity.mascot.neuro.Music;
import com.group_finity.mascot.script.VariableMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.WeakHashMap;

/**
 * Dances on the spot. Which picture is seen is told by the beat of the music (see Music), not by the time, so everybody who dances does the same at the same moment.
 * <p>
 * The pictures are, one step each: getting into it (In), one figure after the other, coming out of it (Out). Beat: so many pictures belong to one beat.
 * The way in ends, and the way out begins, in the pose the figures have at the beats named in Home (counted from the beginning of the first figure).
 */
public class Dance extends BorderedAction {
    private static final int BEATS = 16;
    /** For how many beats she shall dance the next time; and where she was when somebody just clicked on her: then it goes on there. */
    private static final Map<Mascot, Integer> wanted = Collections.synchronizedMap(new WeakHashMap<Mascot, Integer>());
    private static final Map<Mascot, double[]> last = Collections.synchronizedMap(new WeakHashMap<Mascot, double[]>());
    /** The music has stopped: everybody ends at this beat. */
    private static volatile double stop = Double.MAX_VALUE;

    private double from, until;
    private int whole;
    private String[] home;
    private boolean over;

    public Dance(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    public static void beats(Mascot m, int beats) { wanted.put(m, Math.max(4, beats)); stop = Double.MAX_VALUE; }
    public static void stop() { stop = Music.beats(); }

    private int number(String name, int without) throws VariableException { return this.eval(name, Number.class, without).intValue(); }

    /** The first beat from x on at which one can come in and leave. */
    private double door(double x) {
        double start = Math.floor(x / whole) * whole;
        for (int n = 0; n < 3; n++, start += whole) for (String h : home) if (start + Integer.parseInt(h.trim()) >= x - 1e-6) return start + Integer.parseInt(h.trim());
        return Math.ceil(x);
    }

    @Override public void init(Mascot mascot) throws VariableException {
        super.init(mascot);
        int beat = number("Beat", 12);
        double now = Music.ahead(), in = number("In", 0) / (double) beat;
        Animation a = this.getAnimation();
        home = this.eval("Home", String.class, "0").split(",");
        whole = a == null ? 1 : Math.max(1, (a.getDuration() - number("In", 0) - number("Out", 0)) / beat);
        Integer n = wanted.remove(mascot);
        double[] before = last.remove(mascot);
        over = false;
        if (n == null && before != null && now >= before[2] && now - before[2] < 1.2 && now < before[1]) { from = before[0]; until = before[1]; return; }
        if (n == null) stop = Double.MAX_VALUE;                                                 // not because of the music
        from = door(now + in + 0.15) - in;
        until = door(from + in + (n == null ? BEATS : n) - 0.5);
    }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Border b = this.getBorder();
        if (b != null && !b.isOn(this.getMascot().getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int beat = number("Beat", 12), in = number("In", 0), out = number("Out", 0), all = a.getDuration(), at;
        double now = Music.ahead(), end = Math.max(from + in / (double) beat, stop < until ? Math.min(until, door(stop)) : until);
        last.put(this.getMascot(), new double[]{from, until, now});
        if (now < from) at = 0;
        else if (now >= end) {
            at = (int) ((now - end) * beat);
            if (at >= out) { over = true; at = out - 1; }
            at += all - out;
        } else if (now < from + in / (double) beat) at = Math.min(in - 1, (int) ((now - from) * beat));
        else {
            long k = (long) Math.floor(now * beat), n = all - in - out;                         // the figures take turns, for everybody at the same time
            if (n <= 0) { over = true; return; }
            at = in + (int) (((k % n) + n) % n);
        }
        if (!Frames.on()) at -= at % (beat / 2);                                                // without pictures in between: two for a beat
        a.apply(this.getMascot(), at);
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
