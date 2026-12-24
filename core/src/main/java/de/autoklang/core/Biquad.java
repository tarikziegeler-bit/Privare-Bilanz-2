package de.autoklang.core;

/** Standard-EQ-Filter (RBJ Audio EQ Cookbook) bei 48 kHz. */
final class Biquad {
    private final double b0, b1, b2, a1, a2;
    private double x1, x2, y1, y2;

    private Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
        this.b0 = b0 / a0; this.b1 = b1 / a0; this.b2 = b2 / a0; this.a1 = a1 / a0; this.a2 = a2 / a0;
    }

    static Biquad peak(double f, double q, double db) {
        double a = Math.pow(10, db / 40), w = w(f), al = Math.sin(w) / 2 / q, c = Math.cos(w);
        return new Biquad(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a);
    }

    static Biquad lowShelf(double f, double db) { return shelf(f, db, 1); }
    static Biquad highShelf(double f, double db) { return shelf(f, db, -1); }

    private static Biquad shelf(double f, double db, int s) {
        double a = Math.pow(10, db / 40), w = w(f), c = s * Math.cos(w), al = Math.sin(w) / 2 / 0.6;
        double r = 2 * Math.sqrt(a) * al;
        return new Biquad(a * (a + 1 - (a - 1) * c + r), s * 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - r),
                a + 1 + (a - 1) * c + r, -s * 2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - r);
    }

    static Biquad highPass(double f) {
        double w = w(f), c = Math.cos(w), al = Math.sin(w) / 2 / 0.7071;
        return new Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al);
    }

    private static double w(double f) { return 2 * Math.PI * Math.min(f, 21000) / TestSignal.RATE; }

    double db(double f) {
        double w = w(f), c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
        double nr = b0 + b1 * c1 + b2 * c2, ni = b1 * s1 + b2 * s2, dr = 1 + a1 * c1 + a2 * c2, di = a1 * s1 + a2 * s2;
        return 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
    }

    double next(double x) {
        double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
        x2 = x1; x1 = x; y2 = y1; y1 = y;
        return y;
    }
}
