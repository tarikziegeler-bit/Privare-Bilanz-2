package de.autoklang.core;

import java.util.Random;

/**
 * Periodisches rosa Rauschen: jede FFT-Linie von 20 Hz bis 20 kHz mit 1/sqrt(f)-Amplitude.
 * Weil es exakt periodisch ist, streut die Messung nicht, und die Bluetooth-Verzoegerung ist egal.
 */
public final class TestSignal {
    public static final int RATE = 48000;
    public static final int PERIOD = 1 << 15;
    private static final double PEAK = 0.7;

    private TestSignal() {}

    public static float[] pinkPeriod() {
        double[] re = new double[PERIOD], im = new double[PERIOD];
        Random rnd = new Random(20);
        int from = (int) Math.ceil(20.0 * PERIOD / RATE), to = (int) (20000.0 * PERIOD / RATE);
        for (int k = from; k <= to; k++) {
            double a = 1 / Math.sqrt(k), p = 2 * Math.PI * rnd.nextDouble();
            re[k] = a * Math.cos(p);
            im[k] = a * Math.sin(p);
        }
        new Fft(PERIOD).transform(re, im); // Realteil ist die gewuenschte Kosinussumme
        double max = 0;
        for (double v : re) max = Math.max(max, Math.abs(v));
        float[] out = new float[PERIOD];
        for (int i = 0; i < PERIOD; i++) out[i] = (float) (re[i] / max * PEAK);
        return out;
    }
}
