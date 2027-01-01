package de.autoklang.core;

/** Sucht die Reglerstufen, mit denen der gemessene Klang dem Ziel am naechsten kommt. */
public final class EqOptimizer {
    /** Mehr Anhebung ueberlastet Lautsprecher, statt den Klang zu verbessern. */
    public static final double MAX_BOOST_DB = 6;
    static final double MAX_CUT_DB = 9;

    public static final class Suggestion {
        public final int[] steps;
        /** Erwarteter Frequenzgang nach dem Einstellen. */
        public final double[] predicted;
        /** Mittlere Abweichung vom Ziel in dB, vorher und erwartet nachher. */
        public final double errorBefore, errorAfter;

        Suggestion(int[] steps, double[] predicted, double before, double after) {
            this.steps = steps;
            this.predicted = predicted;
            this.errorBefore = before;
            this.errorAfter = after;
        }
    }

    private EqOptimizer() {}

    /** @param current Reglerstellung waehrend der Messung */
    public static Suggestion suggest(Measurement m, Target target, EqProfile eq, int[] current) {
        int n = eq.freqs.length;
        if (current.length != n) throw new IllegalArgumentException("Reglerzahl passt nicht");
        double[] w = weights(m, target);
        double[] want = wanted(m, target, w);
        double[][] h = new double[n][Bands.COUNT];
        for (int i = 0; i < n; i++)
            for (int b = 0; b < Bands.COUNT; b++) h[i][b] = eq.dbPerStep * eq.shape(i, Bands.CENTERS[b]);

        int hi = Math.min(eq.maxStep, Math.max(1, (int) Math.floor(MAX_BOOST_DB / eq.dbPerStep + 1e-9)));
        int lo = -Math.min(eq.maxStep, Math.max(1, (int) Math.floor(MAX_CUT_DB / eq.dbPerStep + 1e-9)));
        int[] best = null;
        double bestCost = Double.MAX_VALUE;
        int[][] starts = {new int[n], current.clone()};
        for (int[] s : starts) {
            for (int i = 0; i < n; i++) s[i] = Math.max(lo, Math.min(hi, s[i]));
            double c = descend(s, current, want, w, h, eq, lo, hi);
            if (c < bestCost) { bestCost = c; best = s; }
        }
        double[] predicted = m.response.clone();
        for (int i = 0; i < n; i++)
            for (int b = 0; b < Bands.COUNT; b++) predicted[b] += (best[i] - current[i]) * h[i][b];
        double before = error(m.response, m, target), after = error(predicted, m, target);
        // Fuer einen unhoerbaren Gewinn soll niemand am Radio drehen.
        if (before - after < 0.3) return new Suggestion(current.clone(), m.response.clone(), before, before);
        return new Suggestion(best, predicted, before, after);
    }

    /** Gewichtete mittlere Abweichung vom Ziel (Gesamtlautstaerke herausgerechnet). */
    public static double error(double[] response, Measurement m, Target target) {
        double[] w = weights(m, target);
        double[] d = new double[Bands.COUNT];
        for (int b = 0; b < d.length; b++) d[b] = response[b] - target.at(Bands.CENTERS[b]);
        return Math.sqrt(residual(d, w));
    }

    /**
     * Bestimmt aus zwei Messungen, wie viel dB eine Stufe an diesem Radio wirklich bewirkt.
     * Liefert den bisherigen Wert, wenn zu wenig verstellt wurde oder das Ergebnis unplausibel ist.
     */
    public static double refineDbPerStep(EqProfile eq, Measurement before, int[] stepsBefore,
                                         Measurement after, int[] stepsAfter) {
        double[] x = new double[Bands.COUNT], y = new double[Bands.COUNT], w = new double[Bands.COUNT];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < eq.freqs.length; i++)
                x[b] += (stepsAfter[i] - stepsBefore[i]) * eq.shape(i, Bands.CENTERS[b]);
            y[b] = after.response[b] - before.response[b];
            w[b] = Bands.in(b, 40, 12500) ? before.confidence[b] * after.confidence[b] : 0;
        }
        double sw = 0, mx = 0, my = 0, xx = 0, xy = 0, yy = 0;
        for (int b = 0; b < w.length; b++) { sw += w[b]; mx += w[b] * x[b]; my += w[b] * y[b]; }
        if (sw < 5) return eq.dbPerStep;
        mx /= sw; my /= sw;
        for (int b = 0; b < w.length; b++) {
            xx += w[b] * (x[b] - mx) * (x[b] - mx);
            xy += w[b] * (x[b] - mx) * (y[b] - my);
            yy += w[b] * (y[b] - my) * (y[b] - my);
        }
        if (xx / sw < 0.5 || yy / sw < 0.5 || xy <= 0 || xy * xy / (xx * yy) < 0.6) return eq.dbPerStep;
        return Math.max(Math.max(0.25, eq.dbPerStep / 2), Math.min(Math.min(3, eq.dbPerStep * 2), xy / xx));
    }

    private static double[] weights(Measurement m, Target target) {
        double[] w = new double[Bands.COUNT];
        for (int b = 0; b < w.length; b++) {
            double f = Bands.CENTERS[b];
            // Randbereiche: Handymikrofone sind dort ungenau.
            double trust = f < 38 ? 0.05 : f < 60 ? 0.5 : f > 14000 ? 0.1 : f > 11000 ? 0.4 : 1;
            w[b] = trust * m.confidence[b];
        }
        // Was der Lautsprecher im Tiefbass nicht kann, holt kein Regler zurueck.
        for (int b = Bands.COUNT - 1; b >= 0; b--) {
            if (Bands.in(b, 20, 80) && target.at(Bands.CENTERS[b]) - m.response[b] > 13) {
                for (int k = b; k >= 0; k--) w[k] *= 0.05;
                break;
            }
        }
        return w;
    }

    /** Gewuenschte Aenderung je Band, geglaettet; schmale Ausloeschungen werden nicht aufgefuellt. */
    private static double[] wanted(Measurement m, Target target, double[] w) {
        double[] raw = new double[Bands.COUNT], out = new double[Bands.COUNT];
        for (int b = 0; b < raw.length; b++)
            raw[b] = Math.min(8, target.at(Bands.CENTERS[b]) - m.response[b]);
        for (int b = 0; b < raw.length; b++) {
            double s = 0, sw = 1e-9;
            for (int k = Math.max(0, b - 2); k <= Math.min(raw.length - 1, b + 2); k++) {
                double g = Math.exp(-(k - b) * (k - b) / 2.0) * (w[k] + 1e-6);
                s += g * raw[k];
                sw += g;
            }
            out[b] = s / sw;
        }
        return out;
    }

    private static double descend(int[] s, int[] cur, double[] want, double[] w, double[][] h, EqProfile eq, int lo, int hi) {
        double cost = cost(s, cur, want, w, h, eq);
        boolean improved = true;
        while (improved) {
            improved = false;
            for (int i = 0; i < s.length; i++) {
                for (int j = i; j < s.length; j++) {
                    for (int di = -2; di <= 2; di++) {
                        for (int dj = i == j ? 0 : -2; dj <= (i == j ? 0 : 2); dj++) {
                            int oi = s[i], oj = s[j];
                            s[i] += di;
                            s[j] += dj;
                            if (s[i] >= lo && s[i] <= hi && s[j] >= lo && s[j] <= hi) {
                                double c = cost(s, cur, want, w, h, eq);
                                if (c < cost - 1e-9) { cost = c; improved = true; continue; }
                            }
                            s[j] = oj;
                            s[i] = oi;
                        }
                    }
                }
            }
        }
        return cost;
    }

    private static double cost(int[] s, int[] cur, double[] want, double[] w, double[][] h, EqProfile eq) {
        double[] d = want.clone();
        double reg = 0;
        for (int i = 0; i < s.length; i++) {
            for (int b = 0; b < d.length; b++) d[b] -= (s[i] - cur[i]) * h[i][b];
            double g = s[i] * eq.dbPerStep;
            // Im Zweifel nahe an 0 bleiben, und lieber absenken als anheben.
            reg += 0.02 * g * g + (g > 0 ? 0.04 * g * g : 0);
        }
        // Benachbarte Regler nicht gegeneinander arbeiten lassen.
        for (int i = 1; i < s.length; i++) {
            double g = (s[i] - s[i - 1]) * eq.dbPerStep;
            reg += 0.01 * g * g;
        }
        return residual(d, w) + reg / s.length;
    }

    private static double residual(double[] d, double[] w) {
        double sw = 1e-9, mean = 0, sum = 0;
        for (int b = 0; b < d.length; b++) { sw += w[b]; mean += w[b] * d[b]; }
        mean /= sw;
        for (int b = 0; b < d.length; b++) sum += w[b] * (d[b] - mean) * (d[b] - mean);
        return sum / sw;
    }
}
