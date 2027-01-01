package com.group_finity.mascot.action;

import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.animation.Animation;
import com.group_finity.mascot.environment.Border;
import com.group_finity.mascot.action.LostGroundException;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.neuro.Frames;
import com.group_finity.mascot.neuro.Music;
import com.group_finity.mascot.neuro.NeuroCfg;
import com.group_finity.mascot.neuro.Songs;
import com.group_finity.mascot.script.VariableMap;
import java.awt.Point;
import java.util.List;
import java.util.ResourceBundle;

/**
 * Somebody else sings: goes to a place beside her, sits down and moves the head to the beat until the song is over.
 * The pictures, one step each: walking (Walk), running (Run), sitting down (Down; getting up is the same backwards), and the rest, once to and fro in so many beats (Beats).
 */
public class Listen extends BorderedAction {
    private int phase, step;                                                                        // 0 on the way, 1 sits down, 2 listens, 3 gets up; with the light stick: 4 gets up, 5 raises it, 6 waves, 7 takes it down (then sits down again: 1)
    private double from;
    private boolean over;

    public Listen(String name, ResourceBundle schema, List<Animation> animations, VariableMap context) { super(name, schema, animations, context); }

    private int number(String name, int without) throws VariableException { return this.eval(name, Number.class, without).intValue(); }

    @Override public void init(Mascot mascot) throws VariableException { super.init(mascot); phase = step = 0; over = false; }

    @Override protected void tick() throws LostGroundException, VariableException {
        super.tick();
        Mascot m = this.getMascot();
        Border b = this.getBorder();
        if (b != null && !b.isOn(m.getAnchor())) throw new LostGroundException();
        Animation a = this.getAnimation();
        if (a == null) { over = true; return; }
        int walk = number("Walk", 0), run = number("Run", 0), down = number("Down", 0), beats = Math.max(1, number("Beats", 4)), first = walk + run, glow = number("GlowIn", 0) + number("Glow", 0), sway = a.getDuration() - first - down - glow;
        Point to = Songs.seat(m);
        if (to == null && phase < 3) { if (phase == 0) { over = true; a.apply(m, first); return; } step = phase == 1 ? Math.max(0, down - step) : 0; phase = 3; }
        if (phase == 0) {
            int d = to.x - m.getAnchor().x, far = Math.abs(d);
            if (far > 5) {
                boolean fast = run > 0 && far > 170;
                m.setLookRight(d > 0);
                a.apply(m, fast ? walk + step % run : step % Math.max(1, walk));
                step++;
                if ((to.x - m.getAnchor().x > 0) != (d > 0)) m.setAnchor(new Point(to.x, m.getAnchor().y));      // not past it
                return;
            }
            phase = 1; step = 0;
            m.setLookRight(Songs.stage() > m.getAnchor().x);
        }
        if (phase == 1) { if (step < down) { a.apply(m, first + step++); return; } phase = 2; from = Math.ceil(Music.ahead() - 0.2); }
        if (phase == 2 && glow > 0 && to != null && Songs.loud() && NeuroCfg.on("SongGlow")) { phase = 4; step = 0; }
        if (phase >= 4) {
            int in = number("GlowIn", 12), wave = glow - in, up = a.getDuration() - glow;
            if (phase == 4) { int i = down - 1 - step++; if (i > 0) { a.apply(m, first + i); return; } phase = 5; from = Math.ceil(Music.ahead() + 0.35); }
            if (phase == 5) { double p = 1 - (from - Music.ahead()); if (p < 1) { a.apply(m, up + (int) (Math.max(0, p) * in)); return; } phase = 6; }
            if (phase == 6) {
                double p = Math.max(0, Music.ahead() - from) / 2;                                    // to and fro: 2 beats
                if ((to == null || !Songs.loud()) && p - Math.floor(p) < 0.12) { phase = 7; step = 0; }
                else { int i = (int) ((p - Math.floor(p)) * wave); if (!Frames.on()) i -= i % 6; a.apply(m, up + in + i); return; }
            }
            int i = in - 1 - step++;
            if (i > 0) { a.apply(m, up + i); return; }
            a.apply(m, up);
            if (to == null) { over = true; return; }
            phase = 1; step = 0;
            return;
        }
        if (phase == 2) {
            double p = Math.max(0, Music.ahead() - from) / beats;
            int i = (int) ((p - Math.floor(p)) * sway);
            if (!Frames.on()) i -= i % Math.max(1, sway / (2 * beats));
            a.apply(m, first + down + i);
            return;
        }
        int i = down - 1 - step++;
        if (i <= 0) over = true;
        a.apply(m, first + Math.max(0, i));
    }

    @Override public boolean hasNext() throws VariableException { return !over && super.hasNext(); }
}
