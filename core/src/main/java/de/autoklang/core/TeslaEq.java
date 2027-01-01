package de.autoklang.core;

import java.util.stream.IntStream;

/** Der Tesla-Equalizer: fuenf Regler in dB, von -8 bis +8 in Schritten von 0,5. */
public final class TeslaEq {
    public static final int BANDS = 5;
    public static final double MAX = 8, STEP = 0.5;
    public static final int RATE = Biquad.RATE;

    /**
     * Mittenfrequenzen aus einer Messung am Model 3 (2025) mit kalibriertem Mikrofon: Die Regler wirken auf
     * 26-94, 94-354, 354-1330, 1330-5560 und 5560-16500 Hz; hier steht jeweils die geometrische Mitte.
     * teslamotorsclub.com/tmc/threads/2024-tesla-model3-long-range-sound-system-measurement.328826
     */
    private static final double[] FREQS = {50, 180, 690, 2700, 9600};
    /** Ergibt an den Bandgrenzen etwa die halbe Wirkung, so wie dort gemessen. */
    private static final double Q = 0.72;

    /** Angestrebte Lautheit; laesst Platz fuer Anhebungen. */
    private static final double TARGET_DB = -20, PEAK = 0.97;

    private TeslaEq() {}

    /** Auf die Rasterung im Auto runden. */
    public static double[] snap(double[] db) {
        double[] r = new double[BANDS];
        for (int i = 0; i < BANDS; i++) r[i] = Math.max(-MAX, Math.min(MAX, Math.round(db[i] / STEP) * STEP)) + 0.0;
        return r;
    }

    static double response(double[] db, double f) {
        double s = 0;
        for (int i = 0; i < BANDS; i++) s += Biquad.peak(FREQS[i], Q, db[i]).db(f);
        return s;
    }

    /**
     * Rechnet zwei Klangvarianten einer Stereo-Schleife. Beide sind danach gleich laut, sonst gewinnt im Vergleich
     * fast immer die lautere.
     */
    public static float[][] render(short[] loop, double[] a, double[] b) {
        double[][] db = {a, b};
        float[][] out = new float[2][];
        double[] gain = new double[2], peak = new double[2];
        IntStream.range(0, 2).parallel().forEach(v -> {
            out[v] = filter(loop, db[v]);
            gain[v] = Math.pow(10, (TARGET_DB - loudness(out[v])) / 20);
            for (float x : out[v]) peak[v] = Math.max(peak[v], Math.abs(x));
        });
        double over = Math.max(1, Math.max(peak[0] * gain[0], peak[1] * gain[1]) / PEAK);
        for (int v = 0; v < 2; v++) {
            float g = (float) (gain[v] / over);
            for (int i = 0; i < out[v].length; i++) out[v][i] *= g;
        }
        return out;
    }

    private static float[] filter(short[] loop, double[] db) {
        float[] out = new float[loop.length];
        int warm = Math.min(loop.length, RATE); // Einschwingen mit dem Schleifenende, damit es am Uebergang nicht knackt
        for (int c = 0; c < 2; c++) {
            Biquad[] eq = new Biquad[BANDS];
            for (int i = 0; i < BANDS; i++) eq[i] = Biquad.peak(FREQS[i], Q, db[i]);
            for (int i = -warm + c; i < loop.length; i += 2) {
                double x = loop[i < 0 ? i + loop.length : i] / 32768.0;
                for (Biquad q : eq) x = q.next(x);
                if (i >= 0) out[i] = (float) x;
            }
        }
        return out;
    }

    /** Gehoerrichtig bewerteter Pegel nach dem Prinzip von ITU-R BS.1770. */
    static double loudness(float[] stereo) {
        double sum = 1e-12;
        for (int c = 0; c < 2; c++) {
            Biquad low = Biquad.highPass(38), high = Biquad.highShelf(1500, 4);
            for (int i = c; i < stereo.length; i += 2) {
                double x = high.next(low.next(stereo[i]));
                sum += x * x;
            }
        }
        return 10 * Math.log10(sum / (stereo.length / 2));
    }
}
