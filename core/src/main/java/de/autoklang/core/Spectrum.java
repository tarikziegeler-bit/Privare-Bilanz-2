package de.autoklang.core;

import java.util.Arrays;

/** Terzband-Leistungen, robust gegen kurze Stoergeraeusche (Median ueber Abschnitte). */
final class Spectrum {
    private final Fft fft;
    private final double[] window;

    Spectrum(int size) {
        fft = new Fft(size);
        window = new double[size];
        for (int i = 0; i < size; i++) window[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / size);
    }

    /** [Abschnitt][Band] mit 50 % Ueberlappung. */
    double[][] segments(float[] x) {
        int n = fft.n, count = x.length < n ? 0 : 1 + (x.length - n) / (n / 2);
        double[][] out = new double[count][];
        for (int s = 0; s < count; s++) out[s] = bands(x, s * (n / 2));
        return out;
    }

    /**
     * Umfasst das Fenster zwei Signalperioden, liegen alle Signallinien auf geraden Bins. Unter 500 Hz zaehlen
     * nur diese: sonst haengt das Ergebnis vom zufaelligen Startzeitpunkt der Aufnahme ab. Darueber mittelt es
     * sich heraus, und alle Bins machen unempfindlich gegen Taktabweichungen des Autoradios.
     */
    double[] bands(float[] x, int offset) {
        int n = fft.n;
        double[] re = new double[n], im = new double[n];
        for (int i = 0; i < n; i++) re[i] = x[offset + i] * window[i];
        fft.transform(re, im);
        double[] p = new double[Bands.COUNT];
        double hz = (double) TestSignal.RATE / n;
        for (int b = 0; b < p.length; b++) {
            int from = Math.max(1, (int) Math.ceil(Bands.low(b) / hz)), to = (int) Math.ceil(Bands.high(b) / hz);
            for (int k = from; k < Math.max(to, from + 1); k++) {
                if (n == 2 * TestSignal.PERIOD && Bands.CENTERS[b] < 500 && k % 2 == 1) continue;
                p[b] += re[k] * re[k] + im[k] * im[k];
            }
            p[b] *= 16.0 / 3 / n / n; // Einseitig, Hann-korrigiert: Leistung im Zeitbereich
        }
        return p;
    }

    static double[] median(double[][] seg) {
        double[] out = new double[Bands.COUNT];
        for (int b = 0; b < out.length; b++) {
            double[] v = new double[seg.length];
            for (int s = 0; s < seg.length; s++) v[s] = seg[s][b];
            Arrays.sort(v);
            int m = v.length / 2;
            out[b] = v.length % 2 == 1 ? v[m] : (v[m - 1] + v[m]) / 2;
        }
        return out;
    }

    /** Gesamtpegel in dB im angegebenen Bereich. */
    static double level(double[] p, double fromHz, double toHz) {
        double sum = 0;
        for (int b = 0; b < p.length; b++) if (Bands.in(b, fromHz, toHz)) sum += p[b];
        return Bands.db(sum);
    }
}
