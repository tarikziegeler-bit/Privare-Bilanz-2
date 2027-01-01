package de.autoklang.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Findet die Lieblingseinstellung aus A/B-Vergleichen. Nach jeder Antwort wird geschaetzt, wo sie liegt; die naechste
 * Frage prueft die Richtung, die noch am unsichersten ist. Zum Schluss treten alte und neue Einstellung blind
 * gegeneinander an, und nur wenn die neue gewinnt, wird sie empfohlen.
 */
public final class TasteTest {
    public enum Answer { A, B, SAME }

    public static final int QUESTIONS = 16;
    private static final int N = TeslaEq.BANDS, SAMPLES = 20000, BURN_IN = 4000;
    /** Erwartete Abweichung vom Startwert je Regler in dB und wie aehnlich Nachbarregler gewuenscht werden. */
    private static final double SPREAD = 2.5, NEIGHBOUR = 0.4;
    /** Je groesser, desto vorsichtiger wird eine einzelne Antwort gewertet. */
    private static final double DOUBT = 10, SLIP = 0.05;

    private final double[] start;
    private final Random rnd;
    private final double[][] precision;
    private final List<double[][]> pairs = new ArrayList<>();
    private final List<Answer> answers = new ArrayList<>();
    private final double[] mean;
    private final double[][] cov = new double[N][N];
    private double[][] pair;
    private boolean newIsA, newWon;

    /** @param start bisherige Reglerstellung in dB */
    public TasteTest(double[] start, long seed) {
        this.start = TeslaEq.snap(start);
        mean = this.start.clone();
        rnd = new Random(seed);
        for (int i = 0; i < N; i++) for (int j = 0; j < N; j++)
            cov[i][j] = SPREAD * SPREAD * Math.pow(NEIGHBOUR, Math.abs(i - j));
        precision = invert(cov);
        pair = nextPair();
    }

    /** Laufende Nummer der aktuellen Frage ab 1. */
    public int question() { return Math.min(answers.size() + 1, QUESTIONS); }

    public boolean finished() { return answers.size() == QUESTIONS; }

    /** Die beiden Einstellungen der aktuellen Frage in dB. */
    public double[] a() { return pair[0].clone(); }
    public double[] b() { return pair[1].clone(); }

    public void answer(Answer x) {
        if (finished()) throw new IllegalStateException();
        pairs.add(pair);
        answers.add(x);
        if (finished()) {
            newWon = x == (newIsA ? Answer.A : Answer.B);
            return;
        }
        learn();
        if (answers.size() == QUESTIONS - 1) {
            newIsA = rnd.nextBoolean();
            double[] n = TeslaEq.snap(mean);
            pair = newIsA ? new double[][] {n, start.clone()} : new double[][] {start.clone(), n};
        } else pair = nextPair();
    }

    /** true, wenn die neue Einstellung den direkten Vergleich mit der alten gewonnen hat. */
    public boolean improved() { return newWon; }

    /** Empfohlene Reglerstellung, im Zweifel die bisherige. */
    public double[] result() { return newWon ? TeslaEq.snap(mean) : start.clone(); }

    /** Alle Regler gemeinsam verschieben ist nur lauter oder leiser und zaehlt nicht als Klangunterschied. */
    private static double distance(double[] x, double[] ideal) {
        double m = 0, s = 0;
        for (int i = 0; i < N; i++) m += (x[i] - ideal[i]) / N;
        for (int i = 0; i < N; i++) s += (x[i] - ideal[i] - m) * (x[i] - ideal[i] - m);
        return s;
    }

    private double[][] nextPair() {
        // Richtung der groessten Unsicherheit (Potenzmethode), ohne den reinen Lautstaerkeanteil
        double[] d = new double[N];
        for (int i = 0; i < N; i++) d[i] = i - 2 + 0.3 * rnd.nextGaussian();
        double spread = 0;
        for (int k = 0; k < 60; k++) {
            double[] e = new double[N];
            for (int i = 0; i < N; i++) for (int j = 0; j < N; j++) e[i] += cov[i][j] * d[j];
            double m = 0, len = 0;
            for (double v : e) m += v / N;
            for (int i = 0; i < N; i++) { e[i] -= m; len += e[i] * e[i]; }
            len = Math.sqrt(len);
            for (int i = 0; i < N; i++) d[i] = e[i] / len;
            spread = Math.sqrt(len);
        }
        double size = Math.max(2.5, Math.min(4, spread * 1.2)) * (rnd.nextBoolean() ? 1 : -1);
        double[][] p = new double[2][N];
        for (int i = 0; i < N; i++) {
            p[0][i] = clamp(mean[i] + size * d[i]);
            p[1][i] = clamp(mean[i] - size * d[i]);
        }
        return p;
    }

    private static double clamp(double v) { return Math.max(-TeslaEq.MAX, Math.min(TeslaEq.MAX, v)); }

    private double logPosterior(double[] ideal) {
        double l = 0;
        for (int i = 0; i < N; i++) {
            if (Math.abs(ideal[i]) > TeslaEq.MAX) return Double.NEGATIVE_INFINITY;
            for (int j = 0; j < N; j++) l -= 0.5 * (ideal[i] - start[i]) * precision[i][j] * (ideal[j] - start[j]);
        }
        for (int k = 0; k < answers.size(); k++) {
            double[][] p = pairs.get(k);
            double a = 1 / (1 + Math.exp((distance(p[0], ideal) - distance(p[1], ideal)) / DOUBT));
            a = SLIP + (1 - 2 * SLIP) * a;
            switch (answers.get(k)) {
                case A: l += Math.log(a); break;
                case B: l += Math.log(1 - a); break;
                default: l += Math.log(4 * a * (1 - a));
            }
        }
        return l;
    }

    /** Mittelwert und Streuung der moeglichen Lieblingseinstellungen mit dem Metropolis-Verfahren. */
    private void learn() {
        double[] x = mean.clone(), sum = new double[N];
        double[][] sq = new double[N][N];
        double p = logPosterior(x);
        for (int s = -BURN_IN; s < SAMPLES; s++) {
            double[] y = x.clone();
            for (int i = 0; i < N; i++) y[i] += 0.8 * rnd.nextGaussian();
            double q = logPosterior(y);
            if (Math.log(rnd.nextDouble()) < q - p) { x = y; p = q; }
            if (s < 0) continue;
            for (int i = 0; i < N; i++) {
                sum[i] += x[i] / SAMPLES;
                for (int j = 0; j < N; j++) sq[i][j] += x[i] * x[j] / SAMPLES;
            }
        }
        for (int i = 0; i < N; i++) {
            mean[i] = sum[i];
            for (int j = 0; j < N; j++) cov[i][j] = sq[i][j] - sum[i] * sum[j];
        }
    }

    private static double[][] invert(double[][] m) {
        double[][] a = new double[N][2 * N], r = new double[N][N];
        for (int i = 0; i < N; i++) { System.arraycopy(m[i], 0, a[i], 0, N); a[i][N + i] = 1; }
        for (int c = 0; c < N; c++) { // positiv definit, daher ohne Zeilentausch
            double v = a[c][c];
            for (int j = 0; j < 2 * N; j++) a[c][j] /= v;
            for (int i = 0; i < N; i++) if (i != c) {
                double f = a[i][c];
                for (int j = 0; j < 2 * N; j++) a[i][j] -= f * a[c][j];
            }
        }
        for (int i = 0; i < N; i++) System.arraycopy(a[i], N, r[i], 0, N);
        return r;
    }
}
