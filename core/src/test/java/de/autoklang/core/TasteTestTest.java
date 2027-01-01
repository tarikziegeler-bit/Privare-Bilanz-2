package de.autoklang.core;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import org.junit.Test;

/** Simulierte Zuhoerer mit eigener Lieblingseinstellung, die unsicher und manchmal falsch antworten. */
public class TasteTestTest {
    private static final double[] START = {-1, 1, 3, 3, -2.5};

    /** Hoerbarer Klangunterschied in dB, ohne reine Lautstaerke. */
    private static double distance(double[] x, double[] y) {
        double m = 0, s = 0;
        for (int i = 0; i < 5; i++) m += (x[i] - y[i]) / 5;
        for (int i = 0; i < 5; i++) s += Math.pow(x[i] - y[i] - m, 2);
        return Math.sqrt(s / 5);
    }

    private static TasteTest run(double[] ideal, Random r, double noise, double slip, double deadZone) {
        TasteTest t = new TasteTest(START, r.nextLong());
        while (!t.finished()) {
            double d = distance(t.b(), ideal) - distance(t.a(), ideal) + noise * r.nextGaussian();
            if (r.nextDouble() < slip) d = r.nextGaussian();
            t.answer(Math.abs(d) < deadZone ? TasteTest.Answer.SAME : d > 0 ? TasteTest.Answer.A : TasteTest.Answer.B);
        }
        return t;
    }

    private static void population(String name, double spread, double noise, double slip, double deadZone, double maxRatio) {
        int n = 300;
        double[][] d = java.util.stream.IntStream.range(0, n).parallel().mapToObj(k -> {
            Random r = new Random(1000 + k);
            double[] ideal = new double[5];
            for (int i = 0; i < 5; i++) ideal[i] = Math.max(-8, Math.min(8, START[i] + spread * r.nextGaussian()));
            return new double[] {distance(START, ideal), distance(run(ideal, r, noise, slip, deadZone).result(), ideal)};
        }).toArray(double[][]::new);
        double before = 0, after = 0;
        int better = 0, worse = 0;
        for (double[] x : d) {
            before += x[0] / n;
            after += x[1] / n;
            if (x[1] < x[0] - 0.01) better++;
            if (x[1] > x[0] + 0.5) worse++;
        }
        System.out.printf(Locale.GERMANY, "%s: Abstand zum Wunschklang %.2f -> %.2f dB; besser %d, spuerbar schlechter %d von %d%n",
                name, before, after, better, worse, n);
        assertTrue(name, after < before * maxRatio);
        assertTrue(name + " schlechter: " + worse, worse <= n / 20);
    }

    @Test public void attentiveListeners() { population("Aufmerksam", 3, 0.3, 0.02, 0.2, 0.55); }
    @Test public void unsureListeners() { population("Unsicher", 3, 0.8, 0.08, 0.3, 0.75); }
    @Test public void almostHappyListeners() { population("Fast zufrieden", 1, 0.5, 0.05, 0.3, 1.0); }

    @Test public void noPreferenceKeepsOldValues() {
        TasteTest t = new TasteTest(START, 1);
        while (!t.finished()) t.answer(TasteTest.Answer.SAME);
        assertFalse(t.improved());
        assertArrayEquals(START, t.result(), 0);
    }

    @Test public void lastQuestionIsOldAgainstNew() {
        for (int seed = 0; seed < 6; seed++) {
            TasteTest t = new TasteTest(START, seed);
            while (t.question() < TasteTest.QUESTIONS) t.answer(t.a()[0] > t.b()[0] ? TasteTest.Answer.A : TasteTest.Answer.B);
            boolean oldIsA = Arrays.equals(t.a(), START);
            assertTrue(oldIsA || Arrays.equals(t.b(), START));
            double[] neu = oldIsA ? t.b() : t.a();
            assertTrue(neu[0] > START[0] + 1); // wer immer mehr Bass waehlt, bekommt mehr Bass
            boolean takeNew = seed % 2 == 0;
            t.answer(oldIsA == takeNew ? TasteTest.Answer.B : TasteTest.Answer.A);
            assertEquals(takeNew, t.improved());
            assertArrayEquals(takeNew ? neu : START, t.result(), 0);
        }
    }

    @Test public void questionsAreAudibleAndInRange() {
        for (double[] start : new double[][] {START, {8, 8, 8, 8, 8}, {-8, 8, -8, 8, -8}, new double[5]}) {
            Random r = new Random(3);
            TasteTest t = new TasteTest(start, 5);
            while (!t.finished()) {
                for (double v : t.a()) assertTrue(Math.abs(v) <= 8);
                for (double v : t.b()) assertTrue(Math.abs(v) <= 8);
                if (t.question() < TasteTest.QUESTIONS) assertTrue(distance(t.a(), t.b()) > 1);
                t.answer(TasteTest.Answer.values()[r.nextInt(3)]);
            }
        }
    }
}
