package com.group_finity.mascot.neuro;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Locale;

/**
 * Listens through a new song once, on this PC, and writes its 「.sing」: the beats, the loud parts, and how far the mouth is open.
 * What sounds in the middle, as high as a voice, counts as the voice; with the times of the words the mouth stays shut between the lines. The songs that came with their own .sing
 * were done more exactly (tools_src/songs/score.py takes the voice out of the song first), this here is what can be had in a few seconds.
 */
final class Score {
    private Score() {}

    // ------------------------------------------------------------ the sound of a file

    static final class Sound { short[] l = new short[1 << 20], r = new short[1 << 20]; int n; double rate; }

    interface Plat extends StdCallLibrary { int MFStartup(int version, int flags); int MFCreateMediaType(PointerByReference out); }
    interface Read extends StdCallLibrary { int MFCreateSourceReaderFromURL(WString url, Pointer attributes, PointerByReference out); }
    private static Guid.GUID.ByReference id(String s) { return new Guid.GUID.ByReference(new Guid.GUID("{" + s + "}")); }
    private static int call(Pointer p, int number, Object... args) {
        Object[] a = new Object[args.length + 1];
        a[0] = p;
        System.arraycopy(args, 0, a, 1, args.length);
        return Function.getFunction(p.getPointer(0).getPointer((long) number * Native.POINTER_SIZE), Function.ALT_CONVENTION).invokeInt(a);
    }
    private static void ok(int h, String what) throws IOException { if (h < 0) throw new IOException(what + " " + Integer.toHexString(h)); }
    private static void free(Pointer p) { if (p != null) call(p, 2); }

    /** Every two samples made into one: up to 11 kHz is more than enough here. */
    static Sound sound(File f) throws IOException {
        Sound s = new Sound(); int[] h = new int[2]; boolean[] half = {false};
        decode(f, rate -> s.rate = rate / 2.0, (l, r) -> {
            if (!half[0]) { h[0] = l; h[1] = r; half[0] = true; return; }
            half[0] = false;
            if (s.n == s.l.length) { s.l = Arrays.copyOf(s.l, s.n * 2); s.r = Arrays.copyOf(s.r, s.n * 2); }
            s.l[s.n] = (short) ((h[0] + l) / 2); s.r[s.n++] = (short) ((h[1] + r) / 2);
            if (s.n > 1200 * s.rate) throw new IOException("longer than 20 minutes");
        });
        if (s.n < 5 * s.rate) throw new IOException("too short");
        return s;
    }

    /** A thread of its own: what Windows needs for reading sound is made ready once, and the thread of the windows is left as it is. */
    private static final java.util.concurrent.ExecutorService READER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NeuroRead"); t.setDaemon(true); return t; });
    private static File had; private static byte[] sound; private static int rate;                                  // the last one: its length is asked first, then it is played

    /** A recording as it is, one channel; what Java itself cannot read (m4a). */
    static synchronized javax.sound.sampled.AudioInputStream clip(File f) throws IOException {
        if (!f.equals(had)) {
            int[] r = {0}; java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(1 << 18);
            try { READER.submit(() -> { decode(f, x -> r[0] = x, (l, q) -> { int v = (l + q) / 2; b.write(v); b.write(v >> 8); if (b.size() > 60000000) throw new IOException("too long"); }); return null; }).get(5, java.util.concurrent.TimeUnit.SECONDS); }
            catch (Exception e) { throw new IOException(f.getName(), e); }
            if (b.size() == 0) throw new IOException("nothing in it: " + f.getName());
            sound = b.toByteArray(); rate = r[0]; had = f;
        }
        return new javax.sound.sampled.AudioInputStream(new java.io.ByteArrayInputStream(sound), new javax.sound.sampled.AudioFormat(rate, 16, 1, true, false), sound.length / 2);
    }

    /** The whole song as a .wav, as good as it is. */
    static void plain(File f, File to) throws IOException {
        try {
            READER.submit(() -> {
                int[] r = {0}; long[] n = {0};
                try (java.io.RandomAccessFile w = new java.io.RandomAccessFile(to, "rw"); java.nio.channels.FileChannel ch = w.getChannel()) {
                    w.setLength(0);
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(1 << 18).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                    b.position(44);
                    decode(f, x -> r[0] = x, (a, c) -> {
                        if (!b.hasRemaining()) { b.flip(); while (b.hasRemaining()) ch.write(b); b.clear(); }
                        b.putShort((short) a).putShort((short) c);
                        if (++n[0] > 3600L * 48000) throw new IOException("too long");
                    });
                    if (n[0] == 0) throw new IOException("nothing in it");
                    b.flip(); while (b.hasRemaining()) ch.write(b);
                    int bytes = (int) (n[0] * 4);
                    b.clear();
                    b.put("RIFF".getBytes("US-ASCII")).putInt(36 + bytes).put("WAVEfmt ".getBytes("US-ASCII")).putInt(16).putShort((short) 1).putShort((short) 2).putInt(r[0]).putInt(r[0] * 4).putShort((short) 4).putShort((short) 16)
                        .put("data".getBytes("US-ASCII")).putInt(bytes).flip();
                    while (b.hasRemaining()) ch.write(b, b.position());
                }
                return null;
            }).get(90, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) { throw new IOException(f.getName(), e); }
    }

    private interface Rate { void is(int rate); }
    private interface Frame { void at(int l, int r) throws IOException; }

    private static void decode(File f, Rate start, Frame to) throws IOException {
        if (com.sun.jna.Platform.isLinux()) {
            LinuxSongDecoder decoder = LinuxSongDecoder.require();
            start.is(LinuxSongDecoder.RATE);
            decoder.decode(f, (bytes, length) -> {
                java.nio.ByteBuffer samples = java.nio.ByteBuffer.wrap(bytes, 0, length)
                        .order(java.nio.ByteOrder.nativeOrder());
                while (samples.hasRemaining()) to.at(samples.getShort(), samples.getShort());
            });
            return;
        }
        boolean com = Ole32.INSTANCE.CoInitializeEx(null, 0).intValue() >= 0;
        Pointer reader = null, type = null, now = null;
        try {
            Plat plat = Native.load("mfplat", Plat.class);
            ok(plat.MFStartup(0x00020070, 1), "start");
            PointerByReference o = new PointerByReference();
            ok(Native.load("mfreadwrite", Read.class).MFCreateSourceReaderFromURL(new WString(f.getAbsoluteFile().toPath().normalize().toString()), null, o), "open");
            reader = o.getValue();
            ok(plat.MFCreateMediaType(o), "type");
            type = o.getValue();
            ok(call(type, 24, id("48eba18e-f8c9-4687-bf11-0a74c9f96a8f"), id("73647561-0000-0010-8000-00AA00389B71")), "audio");
            ok(call(type, 24, id("f7e34c9a-42e8-4714-b74b-cb29d72c35e5"), id("00000001-0000-0010-8000-00AA00389B71")), "pcm");
            int audio = 0xFFFFFFFD;
            ok(call(reader, 7, audio, null, type), "decoder");
            int ch = 0, bits = 16;
            Memory flags = new Memory(8), size = new Memory(8);
            PointerByReference sample = new PointerByReference(), buffer = new PointerByReference(), bytes = new PointerByReference();
            while (true) {
                sample.setValue(null);
                ok(call(reader, 9, audio, 0, null, flags, null, sample), "read");
                Pointer p = sample.getValue();
                if (p != null) try {
                    if (ch == 0 || (flags.getInt(0) & 0x20) != 0) {                                                 // only with the first sound it is sure what it is (before that Windows takes m4a for twice the rate, in stereo)
                        free(now); now = null;
                        ok(call(reader, 6, audio, o), "format"); now = o.getValue();
                        Memory n = new Memory(8);
                        ok(call(now, 7, id("5faeeae7-0290-4c31-9e8a-c534f68d9dba"), n), "rate"); int rate = n.getInt(0);
                        ok(call(now, 7, id("37e48bf5-645e-4c5b-89de-ada9e29b696a"), n), "channels"); int c = Math.max(1, n.getInt(0));
                        ok(call(now, 7, id("f2deb57f-40fa-4764-aa33-ed4f2d1ff669"), n), "bits"); bits = n.getInt(0); if (bits != 16 && bits != 24) throw new IOException("bits " + bits);
                        ch = c; start.is(rate);
                    }
                    ok(call(p, 41, buffer), "buffer");
                    Pointer b = buffer.getValue();
                    try {
                        ok(call(b, 3, bytes, null, size), "lock");
                        short[] x;
                        if (bits == 16) x = bytes.getValue().getShortArray(0, size.getInt(0) / 2);
                        else { byte[] y = bytes.getValue().getByteArray(0, size.getInt(0)); x = new short[y.length / 3]; for (int i = 0; i < x.length; i++) x[i] = (short) (y[3 * i + 1] & 255 | y[3 * i + 2] << 8); }      // flac: the upper two of three bytes
                        call(b, 4);
                        for (int i = 0; i + ch <= x.length; i += ch) {
                            int l = x[i];
                            to.at(l, ch > 1 ? x[i + 1] : l);
                        }
                    } finally { free(b); }
                } finally { free(p); }
                if ((flags.getInt(0) & 2) != 0) break;                                                              // the end
                if ((flags.getInt(0) & 1) != 0) throw new IOException("broken");
            }
        } finally { free(now); free(type); free(reader); if (com) Ole32.INSTANCE.CoUninitialize(); }
    }

    // ------------------------------------------------------------ what is in it

    private static final int N = 1024;
    private static final float[] WIN = new float[N], COS = new float[N / 2], SIN = new float[N / 2];
    static { for (int i = 0; i < N; i++) WIN[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N)); for (int i = 0; i < N / 2; i++) { COS[i] = (float) Math.cos(2 * Math.PI * i / N); SIN[i] = (float) -Math.sin(2 * Math.PI * i / N); } }
    private static void fft(float[] re, float[] im) {
        for (int i = 1, j = 0; i < N; i++) { int b = N >> 1; for (; (j & b) != 0; b >>= 1) j ^= b; j ^= b; if (i < j) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
        for (int len = 2; len <= N; len <<= 1) {
            int h = len / 2, st = N / len;
            for (int i = 0; i < N; i += len) for (int k = 0; k < h; k++) {
                float c = COS[k * st], s = SIN[k * st], xr = re[i + k + h] * c - im[i + k + h] * s, xi = re[i + k + h] * s + im[i + k + h] * c;
                re[i + k + h] = re[i + k] - xr; im[i + k + h] = im[i + k] - xi; re[i + k] += xr; im[i + k] += xi;
            }
        }
    }

    static final double STEP = 0.01;                                                                                // the hits: every hundredth of a second
    private static final int BANDS = 32, PER = 25;                                                                  // the mouth: 25 a second

    /** What one listens to: how much is struck anew, how loud all is, how loud the voice (25 a second). */
    static final class Heard { double seconds; double[] hits, loud, voice; float[][] mid, all; }

    static Heard listen(Sound s) {
        Heard h = new Heard();
        h.seconds = s.n / s.rate;
        int n = (int) (h.seconds / STEP), m = (int) (h.seconds * PER);
        h.hits = new double[n]; h.loud = new double[m]; h.voice = new double[m]; h.mid = new float[m][BANDS]; h.all = new float[m][BANDS];
        double[] em = new double[BANDS], sm = new double[BANDS], sa = new double[BANDS];
        int[] band = new int[N / 2];
        for (int k = 1; k < N / 2; k++) { double f = k * s.rate / N; band[k] = f < 40 ? -1 : (int) Math.min(BANDS - 1, BANDS * Math.log(f / 40) / Math.log(10000 / 40.0)); }
        band[0] = -1;
        int low = (int) Math.ceil(280 * N / s.rate), high = (int) (3400 * N / s.rate);
        float[] re = new float[N], im = new float[N];
        double[] old = new double[BANDS], older = new double[BANDS], e = new double[BANDS];
        int done = -1; double sum = 0, loud = 0; int cnt = 0;
        for (int i = 0; i < n; i++) {
            int a = (int) (i * STEP * s.rate) - N / 2;
            for (int k = 0; k < N; k++) { int q = a + k; boolean in = q >= 0 && q < s.n; re[k] = in ? WIN[k] * s.l[q] / 32768f : 0; im[k] = in ? WIN[k] * s.r[q] / 32768f : 0; }      // left and right in one go
            fft(re, im);
            Arrays.fill(e, 0); Arrays.fill(em, 0);
            double voice = 0;
            for (int k = 1; k < N / 2; k++) {
                double xr = re[k], xi = im[k], yr = re[N - k], yi = im[N - k];
                double lr = (xr + yr) / 2, li = (xi - yi) / 2, rr = (xi + yi) / 2, ri = (yr - xr) / 2;
                double mr = (lr + rr) / 2, mi = (li + ri) / 2, dr = (lr - rr) / 2, di = (li - ri) / 2, mid = mr * mr + mi * mi, side = dr * dr + di * di;
                if (band[k] >= 0) { e[band[k]] += mid + side; em[band[k]] += mid; }
                if (k >= low && k <= high) { double c = Math.sqrt(mid) - 1.2 * Math.sqrt(side); if (c > 0) voice += c * c; }      // only what is in the middle
            }
            double flux = 0, all = 0;
            for (int b = 0; b < BANDS; b++) { all += e[b]; double v = Math.log10(1e-7 + e[b]); flux += Math.max(0, v - Math.max(old[b], older[b])); older[b] = old[b]; old[b] = v; }
            h.hits[i] = i < 3 ? 0 : flux;
            int j = Math.min(m - 1, (int) (i * STEP * PER));
            if (j != done) { if (done >= 0) { h.voice[done] = Math.sqrt(sum / cnt); h.loud[done] = Math.sqrt(loud / cnt); for (int b = 0; b < BANDS; b++) { h.mid[done][b] = (float) Math.log10(1e-7 + sm[b] / cnt); h.all[done][b] = (float) Math.log10(1e-7 + sa[b] / cnt); } } done = j; Arrays.fill(sm, 0); Arrays.fill(sa, 0); sum = loud = 0; cnt = 0; }
            sum += voice; loud += all; cnt++; for (int b = 0; b < BANDS; b++) { sm[b] += em[b]; sa[b] += e[b]; }
        }
        if (done >= 0 && cnt > 0) { h.voice[done] = Math.sqrt(sum / cnt); h.loud[done] = Math.sqrt(loud / cnt); }
        for (int j = Math.max(1, done); j < m; j++) { h.mid[j] = h.mid[j - 1]; h.all[j] = h.all[j - 1]; }
        // against what is around it: half a second to each side
        double[] a = mean(h.hits, 50);
        double dev = 0;
        for (int i = 0; i < n; i++) { h.hits[i] = Math.max(0, h.hits[i] - a[i]); dev += h.hits[i] * h.hits[i]; }
        dev = Math.sqrt(dev / n) + 1e-9;
        for (int i = 0; i < n; i++) h.hits[i] /= dev;
        return h;
    }

    private static double[] mean(double[] x, int w) {
        double[] s = new double[x.length + 1], o = new double[x.length];
        for (int i = 0; i < x.length; i++) s[i + 1] = s[i] + x[i];
        for (int i = 0; i < x.length; i++) { int a = Math.max(0, i - w), b = Math.min(x.length, i + w + 1); o[i] = (s[b] - s[a]) / (b - a); }
        return o;
    }
    private static double[] most(double[] x, int w) { double[] o = new double[x.length]; for (int i = 0; i < x.length; i++) for (int k = Math.max(0, i - w); k <= Math.min(x.length - 1, i + w); k++) o[i] = Math.max(o[i], x[k]); return o; }
    static double share(double[] x, double p) { double[] s = x.clone(); Arrays.sort(s); return s.length == 0 ? 0 : s[Math.max(0, Math.min(s.length - 1, (int) (p * (s.length - 1))))]; }

    // ------------------------------------------------------------ the beats

    private static double on(double[] e, double[] b, double shift, int from, int step) {
        double s = 0; int n = 0;
        for (int i = from; i < b.length; i += step) { int c = (int) Math.round((b[i] + shift) / STEP); double m = 0; for (int k = c - 3; k <= c + 3; k++) if (k >= 0 && k < e.length) m = Math.max(m, e[k]); s += m; n++; }
        return n == 0 ? 0 : s / n;
    }

    /** {@code bpm}: what the site says about it, 0 when nothing is known. */
    static double[] beats(double[] e, double seconds, double bpm) {
        int n = e.length;
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = (e[Math.max(0, i - 1)] + 2 * e[i] + e[Math.min(n - 1, i + 1)]) / 4;
        double best = -1, p = 50;
        for (int l = 28; l <= 120; l++) {                                                                           // 50 to 214 a minute
            double r = 0;
            for (int k = 1; k <= 4; k++) { double q = 0; int far = l * k; for (int i = 0; i + far < n; i++) q += x[i] * x[i + far]; r += q / Math.max(1, n - far) / k; }
            double way = Math.log(60 / (l * STEP) / 115) / Math.log(2);
            r *= Math.exp(-0.5 * way * way / 0.6);
            if (r > best) { best = r; p = l; }
        }
        if (bpm > 40 && bpm < 260) { double w = 60 / bpm / STEP; while (w < 39) w *= 2; while (w > 84) w /= 2; for (double k : new double[]{0.5, 1, 2}) if (Math.abs(p / (w * k) - 1) < 0.05) { p = w * k; break; } }
        // the way from hit to hit that is even and meets the strongest ones
        double[] c = new double[n]; int[] back = new int[n];
        for (int i = 0; i < n; i++) {
            double top = 0; int at = -1;
            for (int j = Math.max(0, (int) (i - 2 * p)); j <= i - p / 2; j++) { double g = Math.log((i - j) / p), v = c[j] - 200 * g * g; if (at < 0 || v > top) { top = v; at = j; } }
            c[i] = x[i] + (at < 0 ? 0 : Math.max(0, top)); back[i] = at >= 0 && top > 0 ? at : -1;
        }
        int i = n - 1;
        for (int k = Math.max(0, n - (int) (2 * p)); k < n; k++) if (c[k] > c[i]) i = k;
        int cnt = 0; int[] l = new int[n];
        for (; i >= 0; i = back[i]) l[cnt++] = i;
        double[] b = new double[cnt];
        for (int k = 0; k < cnt; k++) b[k] = l[cnt - 1 - k] * STEP;
        if (cnt < 8) return null;
        double step = middle(b);
        if (60 / step > 152) { int f = on(e, b, 0, 1, 2) > on(e, b, 0, 0, 2) ? 1 : 0; double[] q = new double[(cnt - f + 1) / 2]; for (int k = 0; k < q.length; k++) q[k] = b[f + 2 * k]; b = q; }
        else if (60 / step < 72) { double[] q = new double[cnt * 2 - 1]; for (int k = 0; k < cnt; k++) { q[2 * k] = b[k]; if (k + 1 < cnt) q[2 * k + 1] = (b[k] + b[k + 1]) / 2; } b = q; }
        step = middle(b);
        // most of them were made by a computer: one tempo all the way
        double share = 0, st = step, off = 0;
        for (double q = step * 0.985; q < step * 1.015; q += step * 0.00004) {
            double cs = 0, sn = 0;
            for (double t : b) { double a = 2 * Math.PI * (t / q); cs += Math.cos(a); sn += Math.sin(a); }
            double ph = Math.atan2(sn, cs) / (2 * Math.PI); int near = 0;
            for (double t : b) { double d = t / q - ph; if (Math.abs(d - Math.rint(d)) * q < 0.045) near++; }
            if (near > share * b.length) { share = near / (double) b.length; st = q; off = ph * q; }
        }
        if (share > 0.75) {
            double sk = 0, sb = 0, kk = 0, kb = 0; int m = 0;                                                       // the straight line through them
            for (double t : b) { double k = Math.rint((t - off) / st); if (Math.abs(t - off - k * st) < 0.045) { sk += k; sb += t; kk += k * k; kb += k * t; m++; } }
            double a = (m * kb - sk * sb) / Math.max(1e-9, m * kk - sk * sk), z = (sb - a * sk) / m;
            int from = (int) Math.floor(-z / a), to = (int) Math.ceil((seconds - z) / a);
            b = new double[to - from + 1];
            for (int k = from; k <= to; k++) b[k - from] = z + a * k;
            return b;
        }
        java.util.ArrayList<Double> o = new java.util.ArrayList<Double>();
        for (double t = b[0] - step; t > -step; t -= step) o.add(0, t);
        for (double t : b) o.add(t);
        while (o.get(o.size() - 1) < seconds) o.add(o.get(o.size() - 1) + step);
        double[] q = new double[o.size()];
        for (int k = 0; k < q.length; k++) q[k] = o.get(k);
        return q;
    }
    private static double middle(double[] b) { double[] d = new double[b.length - 1]; for (int i = 0; i < d.length; i++) d[i] = b[i + 1] - b[i]; return share(d, 0.5); }

    // ------------------------------------------------------------ does somebody sing, or is it only music?

    static final int EVERY = 5;                                                                                     // five times a second
    /** What tells a voice from instruments: the colour of the middle now and in the seconds around, how it moves, how much of all of it is in the middle; against the average of the song. */
    static float[][] marks(Heard h) {
        int m = h.mid.length, n = m / EVERY;
        float[][] x = new float[n][BANDS * 5];
        for (int b = 0; b < BANDS; b++) {
            double[] v = new double[m], q = new double[m], d = new double[m], w = new double[m]; double avg = 0, avw = 0;
            for (int i = 0; i < m; i++) { v[i] = h.mid[i][b]; w[i] = v[i] - h.all[i][b]; avg += v[i] / m; avw += w[i] / m; }
            for (int i = 0; i < m; i++) { v[i] -= avg; w[i] -= avw; q[i] = v[i] * v[i]; d[i] = i == 0 ? 0 : Math.abs(v[i] - (h.mid[i - 1][b] - avg)); }
            double[] a = mean(v, 10), l = mean(v, 50), s = mean(q, 10), c = mean(d, 10), o = mean(w, 10);
            for (int k = 0; k < n; k++) { int i = k * EVERY + EVERY / 2; x[k][b] = (float) a[i]; x[k][BANDS + b] = (float) l[i]; x[k][2 * BANDS + b] = (float) Math.sqrt(Math.max(0, s[i] - a[i] * a[i])); x[k][3 * BANDS + b] = (float) c[i]; x[k][4 * BANDS + b] = (float) o[i]; }
        }
        return x;
    }

    // ------------------------------------------------------------ who sings, and how loud is the voice?

    /** 25 a second: how much speaks for Neuro, for Evil, for Vedal (above 0: sings), for anybody at all; for an open mouth, for a wide open one. */
    static final class Who { float[][] who; float[] any, open, wide; }

    private static final int FB = 40;
    /** What the net gets to see: 40 bands of what is only in the middle, 40 of all of the middle, 25 a second. The same as feats() in tools_src/songs/who_net.py. */
    static float[][] seen(Sound s) {
        int n = (int) (s.n / s.rate * PER);
        int[] band = new int[N / 2];
        for (int k = 0; k < N / 2; k++) { double f = k * s.rate / N, b = f < 200 ? -1 : FB * Math.log(f / 200) / Math.log(10000 / 200.0); band[k] = b < 0 || b >= FB ? -1 : (int) b; }
        float[][] x = new float[n][2 * FB];
        float[] re = new float[N], im = new float[N]; double[] c2 = new double[FB], m2 = new double[FB];
        for (int i = 0; i < 2 * n; i++) {
            int a = (int) Math.round(i * s.rate / PER / 2) - N / 2;
            for (int k = 0; k < N; k++) { int q = a + k; boolean in = q >= 0 && q < s.n; re[k] = in ? WIN[k] * s.l[q] / 32768f : 0; im[k] = in ? WIN[k] * s.r[q] / 32768f : 0; }
            fft(re, im);
            Arrays.fill(c2, 0); Arrays.fill(m2, 0);
            for (int k = 1; k < N / 2; k++) {
                if (band[k] < 0) continue;
                double xr = re[k], xi = im[k], yr = re[N - k], yi = im[N - k];
                double lr = (xr + yr) / 2, li = (xi - yi) / 2, rr = (xi + yi) / 2, ri = (yr - xr) / 2;
                double mr = (lr + rr) / 2, mi = (li + ri) / 2, dr = (lr - rr) / 2, di = (li - ri) / 2, mid = Math.sqrt(mr * mr + mi * mi) / N, c = mid - 1.2 * Math.sqrt(dr * dr + di * di) / N;
                m2[band[k]] += mid * mid; if (c > 0) c2[band[k]] += c * c;
            }
            for (int b = 0; b < FB; b++) { x[i / 2][b] += (float) Math.log10(1e-9 + c2[b]) / 2; x[i / 2][FB + b] += (float) Math.log10(1e-9 + m2[b]) / 2; }
        }
        for (int b = 0; b < 2 * FB; b++) {                                                                          // against the average of the song
            double m = 0, v = 0;
            for (int i = 0; i < n; i++) m += x[i][b] / n;
            for (int i = 0; i < n; i++) v += (x[i][b] - m) * (x[i][b] - m) / n;
            double d = Math.sqrt(v) * 0.5 + 0.35;
            for (int i = 0; i < n; i++) x[i][b] = (float) ((x[i][b] - m) / d);
        }
        return x;
    }

    /** One layer: what the last one says, five moments of it that lie {@code gap} apart. [out][in][5] and [out] */
    private static float[][] layer(float[][] x, float[] w, float[] bias, int wide, int gap) {
        int n = x.length, in = x[0].length, out = bias.length;
        float[][] y = new float[n][out];
        for (int t = 0; t < n; t++) for (int o = 0; o < out; o++) {
            float q = bias[o];
            for (int k = 0; k < wide; k++) { int f = t + (k - wide / 2) * gap; if (f < 0 || f >= n) continue; float[] a = x[f]; for (int i = 0, j = o * in * wide + k; i < in; i++, j += wide) q += w[j] * a[i]; }
            y[t][o] = q;
        }
        return y;
    }
    private static float[] floats(java.io.DataInputStream in, int n) throws IOException { byte[] b = new byte[4 * n]; in.readFully(b); float[] f = new float[n]; java.nio.ByteBuffer.wrap(b).asFloatBuffer().get(f); return f; }
    static volatile File nets = null;                                                                               // test hook: other nets than those in the jar
    /** Several small nets that vote. They have learned from the voices of 17 songs, laid over the music of others in all kinds of turns (tools_src/songs/who_net.py). */
    static Who who(Sound s) throws IOException {
        float[][] x = seen(s);
        int n = x.length;
        Who r = new Who(); r.who = new float[3][n]; r.any = new float[n]; r.open = new float[n]; r.wide = new float[n];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(nets != null ? Files.newInputStream(nets.toPath()) : Score.class.getResourceAsStream("/neuro_who.bin")))) {
            int many = in.readInt();
            for (int v = 0; v < many; v++) {
                int c = in.readInt(); float[][] y = x;
                for (int l = 0; l < 4; l++) {
                    int from = l == 0 ? 2 * FB : c; float[] w = floats(in, c * from * 5), b = floats(in, c);
                    float[][] z = layer(y, w, b, 5, 1 << l);
                    for (int t = 0; t < n; t++) for (int o = 0; o < c; o++) z[t][o] = Math.max(0, z[t][o]) + (l == 0 ? 0 : y[t][o]);
                    y = z;
                }
                float[] w = floats(in, 6 * c), b = floats(in, 6);
                y = layer(y, w, b, 1, 1);
                for (int t = 0; t < n; t++) { for (int o = 0; o < 3; o++) r.who[o][t] += y[t][o] / many; r.any[t] += y[t][3] / many; r.open[t] += y[t][4] / many; r.wide[t] += y[t][5] / many; }
            }
        }
        return r;
    }

    private static double yes(double x) { return -Math.log(1 + Math.exp(-Math.max(-6, Math.min(6, x)))); }
    /**
     * Who has the word, 25 a second: bits 1 Neuro, 2 Evil, 4 Vedal, only among those who sing in this song ({@code can}). Changing costs something; hardly anything where a new line begins, a lot in the middle of one.
     */
    static int[] turns(Who w, int can, Lyrics words) {
        int n = w.any.length; int[] turn = new int[n];
        if (Integer.bitCount(can) < 2) { Arrays.fill(turn, can); return turn; }
        java.util.List<Integer> l = new java.util.ArrayList<Integer>();
        for (int k = 1; k < 8; k++) if ((k & ~can) == 0) l.add(k);
        int m = l.size(); double[] best = new double[m]; byte[][] from = new byte[n][m];
        boolean[] line = new boolean[n];
        if (words != null) for (Lyrics.Line x : words.all) for (int i = (int) Math.max(0, (x.at - 0.35) * PER); i < Math.min(n, (x.at + 0.25) * PER); i++) line[i] = true;
        for (int i = 0; i < n; i++) {
            double sure = 1 / (1 + Math.exp(-w.any[i])), cost = words == null ? 7 : line[i] ? 3 : 8;
            cost *= 0.35 + 0.65 * sure;                                                                             // in a rest it is cheap
            int top = 0; for (int k = 1; k < m; k++) if (best[k] > best[top]) top = k;
            double[] now = new double[m];
            for (int k = 0; k < m; k++) {
                boolean go = best[top] - cost > best[k];
                from[i][k] = (byte) (go ? top : k);
                double g = go ? best[top] - cost : best[k]; int set = l.get(k), more = Integer.bitCount(set) - 1;
                for (int o = 0; o < 3; o++) if ((can >> o & 1) != 0) g += 0.25 * sure * yes((set >> o & 1) != 0 ? w.who[o][i] : -w.who[o][i]);
                now[k] = g - 0.25 * sure * 0.3 * more;                                                              // rather one of them than all
            }
            best = now;
        }
        int k = 0; for (int j = 1; j < m; j++) if (best[j] > best[k]) k = j;
        for (int i = n - 1; i >= 0; i--) { turn[i] = l.get(k); k = from[i][k]; }
        return turn;
    }
    /** How far the mouth is open. */
    static int[] mouth(Who w) {
        int n = w.any.length; int[] m = new int[n];
        for (int i = 0; i < n; i++) m[i] = w.any[i] < -1.5 || w.open[i] <= 0 ? 0 : w.wide[i] > 0 ? 2 : 1;
        for (int i = 1; i < n - 1; i++) if (m[i] != m[i - 1] && m[i] != m[i + 1]) m[i] = Math.abs(m[i] - m[i - 1]) <= Math.abs(m[i] - m[i + 1]) ? m[i - 1] : m[i + 1];
        return m;
    }
    static String only(int[] mouth, int[] turn, int whom) { StringBuilder b = new StringBuilder(); for (int i = 0; i < mouth.length; i++) b.append((turn[i] & whom) != 0 ? mouth[i] : 0); return b.toString(); }

    // ------------------------------------------------------------ the loud parts, the mouth

    static String big(double[] loud, double[] b) {
        int n = b.length / 2;
        double[] g = new double[n], e = mean(loud, PER / 2);
        for (int i = 0; i < n; i++) { int f = (int) Math.max(0, Math.min(e.length - 2, b[2 * i] * PER)), t = (int) Math.max(f + 1, Math.min(e.length, b[Math.min(2 * i + 2, b.length - 1)] * PER)); double s = 0; for (int k = f; k < t; k++) s += 20 * Math.log10(e[k] + 1e-5); g[i] = s / (t - f); }
        double floor = share(g, 0.1);
        for (int i = 0; i < n; i++) g[i] = Math.max(g[i], floor);
        double[] s = mean(g, 2);
        double top = share(s, 0.92), low = share(s, 0.15), mid = Math.max(low + (top - low) * 0.62, top - 6);
        boolean on = false; int[] r = new int[n];
        for (int i = 0; i < n; i++) { on = s[i] > mid - (on ? 1 : -0.4); r[i] = on ? 1 : 0; }
        for (int i = 0, j; i < n; i = j) { j = i; while (j < n && r[j] == r[i]) j++; if (j - i < 4 && i > 0) Arrays.fill(r, i, j, r[i - 1]); }      // nothing shorter than 8 beats
        for (int i = 0, k = 0; i < n; i++) { k = r[i] > 0 ? k + 1 : 0; if (k > 16) { r[i] = 0; if (k == 20) k = 0; } }                              // the arm does not stay up for minutes
        StringBuilder o = new StringBuilder();
        for (int x : r) o.append(x);
        return o.toString();
    }

    private static float[][] net;
    /** Learned from 17 songs whose voices were taken out of the music (tools_src/songs/singing.py): four small nets that vote. */
    private static synchronized float[][] net() throws IOException {
        if (net == null) try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(Score.class.getResourceAsStream("/neuro_singing.txt"), StandardCharsets.UTF_8))) {
            java.util.List<float[]> l = new java.util.ArrayList<float[]>();
            for (String s; (s = r.readLine()) != null; ) { String[] p = s.trim().split(" "); float[] x = new float[p.length]; for (int i = 0; i < x.length; i++) x[i] = Float.parseFloat(p[i]); l.add(x); }
            net = l.toArray(new float[0][]);
        }
        return net;
    }
    /** How sure it is that somebody sings, five times a second. */
    static double[] sure(float[][] x) throws IOException {
        float[][] w = net();
        int in = w[0].length, nets = (w.length - 2) / 4;
        double[] p = new double[x.length], z = new double[in], o = new double[x.length];
        for (int t = 0; t < x.length; t++) {
            for (int i = 0; i < in; i++) z[i] = (x[t][i] - w[0][i]) / w[1][i];
            for (int k = 0; k < nets; k++) {
                float[] a = w[2 + 4 * k], b = w[3 + 4 * k], c = w[4 + 4 * k];
                double s = w[5 + 4 * k][0];
                for (int h = 0; h < b.length; h++) { double q = b[h]; for (int i = 0; i < in; i++) q += a[h * in + i] * z[i]; s += c[h] * Math.tanh(q); }
                p[t] += 1 / (1 + Math.exp(-s)) / nets;
            }
        }
        double[] by = {1, 2, 3, 2, 1};
        for (int t = 0; t < p.length; t++) for (int k = -2; k <= 2; k++) o[t] += by[k + 2] * p[Math.max(0, Math.min(p.length - 1, t + k))] / 9;
        return o;
    }
    /** The most believable course of it: changing between singing and not singing costs something. {@code lean}: how much more has to speak for a voice. */
    static boolean[] way(double[] p, double cost, double lean) {
        int n = p.length;
        double a = 0, b = 0;                                                                                        // somebody sings; nobody does
        boolean[] fa = new boolean[n], fb = new boolean[n], on = new boolean[n];
        for (int i = 0; i < n; i++) {
            double q = Math.max(0.02, Math.min(0.98, p[i])), x = Math.log(q / (1 - q)) - lean;
            fa[i] = b - cost > a; fb[i] = a - cost > b;
            double c = Math.max(a, b - cost) + x / 2, d = Math.max(b, a - cost) - x / 2;
            a = c; b = d;
        }
        boolean k = a > b;
        for (int i = n - 1; i >= 0; i--) { on[i] = k; if (k ? fa[i] : fb[i]) k = !k; }
        return on;
    }
    /** 25 a second: may the mouth move here? With the times of the words it only has to be not impossible. */
    static boolean[] sings(Heard h, boolean words) {
        boolean[] r = new boolean[h.voice.length];
        try {
            boolean[] on = way(sure(marks(h)), 4, words ? -1.5 : 0.4);
            for (int i = 0; i < r.length; i++) r[i] = on.length == 0 || on[Math.min(on.length - 1, i / EVERY)];
        } catch (Throwable t) { Arrays.fill(r, true); java.util.logging.Logger.getLogger(Score.class.getName()).log(java.util.logging.Level.INFO, "who sings", t); }
        return r;
    }

    static String mouth(double[] v, Lyrics words) { return mouth(v, words, null); }
    static String mouth(double[] v, Lyrics words, boolean[] sings) {
        int n = v.length;
        double[] e = new double[n];
        for (int i = 0; i < n; i++) e[i] = 0.25 * v[Math.max(0, i - 1)] + 0.5 * v[i] + 0.25 * v[Math.min(n - 1, i + 1)];
        boolean[] in = new boolean[n];
        if (words == null) Arrays.fill(in, true);
        else for (int i = 0; i < words.all.size(); i++) {
            Lyrics.Line l = words.all.get(i);
            if (l.text.isEmpty()) continue;
            int syllables = Math.max(3, Lang.han(l.text) + l.text.replaceAll("[^A-Za-z]+", " ").trim().length() / 3);
            double end = Math.min(Lyrics.end(words.all, i), l.at + Math.max(2.5, syllables * 0.55));                          // a pause after a short line
            for (int k = (int) Math.max(0, (l.at - 0.1) * PER); k < Math.min(n, end * PER); k++) in[k] = true;
        }
        if (sings != null) for (int i = 0; i < n; i++) in[i] &= sings[i];
        double[] sung = new double[n]; int c = 0;
        for (int i = 0; i < n; i++) if (in[i]) sung[c++] = e[i];
        sung = Arrays.copyOf(sung, c);
        double loud = Math.max(1e-6, share(sung, 0.85)), quiet = share(e, 0.05);
        double[] near = mean(most(e, 12), 6), low = new double[n];
        for (int i = 0; i < n; i++) { double q = 9; for (int k = Math.max(0, i - 25); k <= Math.min(n - 1, i + 25); k++) q = Math.min(q, e[k]); low[i] = q; }
        low = mean(low, 12);                                                                                        // what plays along lies below the voice all the time
        int[] m = new int[n];
        for (int i = 0; i < n; i++) {
            double span = Math.max(near[i] - low[i], loud * 0.22), q = (e[i] - low[i]) / span;
            m[i] = !in[i] || e[i] < quiet + loud * 0.10 ? 0 : q > 0.62 ? 2 : q > 0.22 ? 1 : 0;
        }
        for (int i = 1; i < n - 1; i++) if (m[i] != m[i - 1] && m[i] != m[i + 1]) m[i] = Math.abs(m[i] - m[i - 1]) <= Math.abs(m[i] - m[i + 1]) ? m[i - 1] : m[i + 1];      // no flicker
        StringBuilder o = new StringBuilder();
        for (int x : m) o.append(x);
        return o.toString();
    }

    // ------------------------------------------------------------ all of it

    private static final String MADE = "# made by the pet itself (Score.java, 3)";
    /** Made by an older version, whose mouth moved with the music as well? Then it is done again. */
    static boolean old(File sing) {
        try (java.io.BufferedReader r = Files.newBufferedReader(sing.toPath(), StandardCharsets.UTF_8)) { String l = r.readLine(); return l != null && l.startsWith("# made by the pet itself") && !l.equals(MADE); }
        catch (IOException e) { return false; }
    }

    /** Writes the .sing beside the song. {@code him}: the turtle sings in it. False: this Windows can not do it, then she sings to an even beat. */
    static boolean write(File song, double bpm, boolean him) {
        try {
            Sound sound = sound(song);
            Heard h = listen(sound);
            double[] b = beats(h.hits, h.seconds, bpm);
            if (b == null) return false;
            Ours.One ours = bpm > 0 ? null : Ours.of(song, h.seconds);
            if (ours == null || !Ours.words(song, ours)) Karaoke.words(song, h.seconds);
            Lyrics words = Lyrics.of(song);
            Songs.Song s = Songs.named(song);
            int girls = (s.who.contains("Neuron") ? 1 : 0) | (s.who.contains("Eviling") ? 2 : 0), can = (girls == 0 ? 1 : girls) | (him ? 4 : 0);
            String m, apart = null, his = null;
            try {
                Who w = who(sound);
                int[] open = mouth(w), turn = turns(w, can, words);
                m = only(open, turn, 3);
                if (girls == 3) apart = "neuro=" + only(open, turn, 1) + "\nevil=" + only(open, turn, 2) + "\n";
                if (him) his = only(open, turn, 4);
            } catch (Throwable t) { java.util.logging.Logger.getLogger(Score.class.getName()).log(java.util.logging.Level.WARNING, "who sings " + song.getName(), t); m = mouth(h.voice, words, sings(h, words != null)); if (him) his = m; }
            String n = song.getPath().substring(0, song.getPath().lastIndexOf('.'));
            StringBuilder o = new StringBuilder(MADE + "\n");
            o.append(String.format(Locale.ROOT, "seconds=%.2f\nbeats=", h.seconds));
            for (int i = 0; i < b.length; i++) o.append(i > 0 ? " " : "").append(String.format(Locale.ROOT, "%.3f", b[i]));
            o.append("\nbig=").append(big(h.loud, b)).append("\nmouth=").append(m).append('\n');
            if (apart != null) o.append(apart);
            if (him) o.append("him=").append(his).append('\n');
            double by = ours == null ? Double.NaN : Ours.later(ours, m, b);
            if (!Double.isNaN(by)) { o.setLength(0); o.append(Ours.sing(ours, by, h.seconds)); }
            File f = new File(n + ".sing"), part = new File(n + ".sing.part");
            Files.write(part.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(part.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Throwable t) { java.util.logging.Logger.getLogger(Score.class.getName()).log(java.util.logging.Level.WARNING, "score " + song.getName(), t); return false; }
    }
}
