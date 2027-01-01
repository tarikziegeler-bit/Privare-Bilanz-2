package de.autoklang.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Auto + Radio-EQ + Handymikrofon: Verzoegerung, Taktabweichung, Raumklang, Umgebungsgeraeusch, Stoerfaelle. */
final class CarSimulator implements MeasurementRunner.AudioIo {
    enum Fault { NONE, NOISE_SUPPRESSION, VOLUME_JUMP, HORN, RADIO_FADES_IN, MIC_AGC, DROPOUTS, EQ_CHANGED, DISCONNECTED }

    final Random rnd;
    final double[][] peaks; // {f, q, db}
    final double lowCut, latency, drift, rightGain;
    final int delayL, delayR;
    double volume = 0.25, noise = 0.0008, micGain = 1, trueDbPerStep = 1;
    double qFactor = 1;
    EqProfile eq;
    int[] steps;
    Fault fault = Fault.NONE;
    boolean userTurnsUp = true, mono;
    int jumpAt = 28;

    private final float[] pink = PINK;
    private final List<Biquad> chainL = new ArrayList<>(), chainR = new ArrayList<>();
    private final double[] ringL = new double[4096], ringR = new double[4096], echo = new double[4096];
    private final List<long[]> commands = new ArrayList<>();
    private long t;
    private double fade = 1, agc = 1, agcPower;
    private int quiet;
    private double brown, ns = 1, slow, floor;
    private MeasurementRunner.Output out = MeasurementRunner.Output.SILENCE;

    private static final float[] GAUSS = new float[1 << 20];
    static {
        Random r = new Random(5);
        for (int i = 0; i < GAUSS.length; i++) GAUSS[i] = (float) r.nextGaussian();
    }
    private static final float[] PINK = TestSignal.pinkPeriod();
    private int g;

    /** Vorberechnetes Rauschen, Zyklus ueber 10 s lang. */
    private double gauss() { return GAUSS[g++ & (GAUSS.length - 1)]; }

    CarSimulator(long seed) {
        rnd = new Random(seed);
        g = rnd.nextInt(GAUSS.length);
        peaks = new double[4][];
        for (int i = 0; i < 4; i++)
            peaks[i] = new double[] {60 * Math.pow(2, rnd.nextDouble() * 7.3), 0.5 + rnd.nextDouble() * 1.5, rnd.nextDouble() * 18 - 9};
        lowCut = 35 + rnd.nextDouble() * 50;
        latency = 0.05 + rnd.nextDouble() * 1.2;
        drift = 1 + (rnd.nextDouble() - 0.5) * 2e-4;
        rightGain = 0.7 + rnd.nextDouble() * 0.6;
        delayL = 100 + rnd.nextInt(50);
        delayR = 170 + rnd.nextInt(120);
    }

    void build() {
        for (List<Biquad> c : List.of(chainL, chainR)) {
            c.clear();
            c.add(Biquad.highPass(lowCut));
            for (double[] p : peaks) c.add(Biquad.peak(p[0], p[1], p[2]));
            if (eq == null) continue;
            int last = eq.freqs.length - 1;
            for (int i = 0; i <= last; i++) {
                double g = steps[i] * trueDbPerStep;
                if (eq.tone && i == 0) c.add(Biquad.lowShelf(eq.freqs[0] * 1.6 * qFactor, g));
                else if (eq.tone && i == last) c.add(Biquad.highShelf(eq.freqs[last] * 0.5 / qFactor, g));
                else c.add(Biquad.peak(eq.freqs[i], (eq.tone ? 0.6 : 1.2) * qFactor, g));
            }
        }
        commands.clear();
        t = 0;
    }

    final List<MeasurementRunner.Output> played = new ArrayList<>();

    @Override public void play(MeasurementRunner.Output o) {
        played.add(o);
        commands.add(new long[] {t + (long) (latency * 48000), o.ordinal()});
    }

    @Override public float[] record(int n) {
        float[] x = new float[n];
        for (int i = 0; i < n; i++, t++) {
            while (!commands.isEmpty() && commands.get(0)[0] <= t)
                out = MeasurementRunner.Output.values()[(int) commands.remove(0)[1]];
            double pos = t * drift;
            long k = (long) pos;
            double fr = pos - k;
            double s = pink[(int) (k % pink.length)] * (1 - fr) + pink[(int) ((k + 1) % pink.length)] * fr;
            if (fault == Fault.DISCONNECTED) s = 0;
            double v = volume;
            if (fault == Fault.VOLUME_JUMP && t > 48000L * jumpAt) v *= 0.4;
            double l = out == MeasurementRunner.Output.BOTH || out == MeasurementRunner.Output.LEFT ? s * v : 0;
            double r = out == MeasurementRunner.Output.BOTH || out == MeasurementRunner.Output.RIGHT ? s * v * rightGain : 0;
            if (mono) l = r = (l + r) / 2;
            if (fault == Fault.RADIO_FADES_IN) {
                // Radio schaltet bei Stille stumm und regelt danach ueber viele Sekunden wieder hoch
                quiet = l == 0 && r == 0 ? quiet + 1 : 0;
                if (quiet > 48000) fade = 0.5;
                fade += (1 - fade) / (48000 * 8);
                l *= fade;
                r *= fade;
            }
            // Bluetooth-Aussetzer: alle 9 s fehlen 0,3 s
            if (fault == Fault.DROPOUTS && t % (48000 * 9) < 14400) l = r = 0;
            if (fault == Fault.EQ_CHANGED && t == 48000L * jumpAt) {
                chainL.add(Biquad.lowShelf(900, 9));
                chainR.add(Biquad.lowShelf(900, 9));
            }
            for (Biquad b : chainL) l = b.next(l);
            for (Biquad b : chainR) r = b.next(r);
            int m = (int) (t & 4095);
            ringL[m] = l;
            ringR[m] = r;
            double y = ringL[(int) ((t - delayL) & 4095)] + ringR[(int) ((t - delayR) & 4095)];
            y += 0.35 * echo[(int) ((t - 390) & 4095)] - 0.2 * echo[(int) ((t - 611) & 4095)];
            echo[m] = y;
            brown = brown * 0.995 + gauss() * noise;
            y += brown + gauss() * noise * 0.3;
            if (fault == Fault.HORN && t > 48000L * jumpAt && t < 48000L * jumpAt + 24000) y += 0.3 * Math.sin(t * 0.06);
            if (fault == Fault.NOISE_SUPPRESSION) {
                // Wie ein echter Rauschfilter: Rauschschaetzung folgt nach oben langsam, nach unten schnell
                slow += (y * y - slow) / 2400;
                floor += (slow - floor) / (slow < floor ? 4800 : 48000);
                ns += ((slow > 3 * floor ? 1 : 0.25) - ns) / 2400;
                y *= ns;
            }
            if (fault == Fault.MIC_AGC) {
                agcPower += (y * y - agcPower) / 4800;
                double want = Math.min(3, 0.05 / Math.sqrt(agcPower + 1e-9));
                agc += (want - agc) / (48000 * (want < agc ? 0.3 : 6));
                y *= agc;
            }
            y = Math.max(-1, Math.min(1, y * micGain));
            x[i] = (float) (Math.round(y * 32767) / 32767.0);
        }
        return x;
    }

    /** Der Nutzer folgt der Anzeige am Handy. */
    MeasurementRunner.Listener user() {
        return new MeasurementRunner.Listener() {
            public void onPhase(MeasurementRunner.Phase p, double x) {}
            public void onLevel(double level, MeasurementRunner.Hint h) {
                if (!userTurnsUp) return;
                if (h == MeasurementRunner.Hint.LOUDER) volume *= 1.3;
                if (h == MeasurementRunner.Hint.QUIETER) volume *= 0.7;
            }
        };
    }

    /** Wahrer Klang inklusive EQ, ohne Raum und Rauschen. */
    double[] truth() {
        double[] r = new double[Bands.COUNT];
        List<Biquad> c = chainL;
        for (int b = 0; b < r.length; b++) for (Biquad q : c) r[b] += q.db(Bands.CENTERS[b]);
        return r;
    }
}
