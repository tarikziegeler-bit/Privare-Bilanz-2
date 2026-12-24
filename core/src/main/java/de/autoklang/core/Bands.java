package de.autoklang.core;

/** Terzbaender von 25 Hz bis 16 kHz. */
public final class Bands {
    public static final double[] CENTERS = new double[29];
    public static final int COUNT = CENTERS.length;

    static {
        for (int i = 0; i < COUNT; i++) CENTERS[i] = 1000 * Math.pow(10, (i - 16) / 10.0);
    }

    private Bands() {}

    static double low(int b) { return CENTERS[b] * Math.pow(10, -0.05); }
    static double high(int b) { return CENTERS[b] * Math.pow(10, 0.05); }
    static boolean in(int b, double fromHz, double toHz) {
        return CENTERS[b] >= fromHz * 0.98 && CENTERS[b] <= toHz * 1.02;
    }
    static double db(double power) { return 10 * Math.log10(Math.max(power, 1e-20)); }
}
