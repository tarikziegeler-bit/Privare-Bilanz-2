package de.autoklang.core;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class EqOptimizerTest {
    private static Measurement of(java.util.function.DoubleUnaryOperator f) {
        double[] r = new double[Bands.COUNT], c = new double[Bands.COUNT];
        Arrays.fill(c, 1);
        for (int b = 0; b < r.length; b++) r[b] = f.applyAsDouble(Bands.CENTERS[b]);
        return new Measurement(r, c, 0);
    }

    @Test public void perfectCarNeedsNothing() {
        for (int n : new int[] {2, 3, 5, 7, 10, 13})
            for (Target t : Target.values())
                assertArrayEquals(new int[n], EqOptimizer.suggest(of(t::at), t, EqProfile.preset(n, 6), new int[n]).steps);
    }

    @Test public void directionsAreRight() {
        for (int n : new int[] {3, 5, 7, 10, 13}) {
            EqProfile eq = EqProfile.preset(n, 10);
            Target t = Target.BALANCED;
            int[] boomy = EqOptimizer.suggest(of(f -> t.at(f) + (f < 160 ? 7 : 0)), t, eq, new int[n]).steps;
            assertTrue(n + " Bass runter " + Arrays.toString(boomy), boomy[n > 7 ? 1 : 0] < 0);
            int[] thin = EqOptimizer.suggest(of(f -> t.at(f) - (f < 160 ? 7 : 0)), t, eq, new int[n]).steps;
            assertTrue(n + " Bass rauf " + Arrays.toString(thin), thin[n > 7 ? 1 : 0] > boomy[n > 7 ? 1 : 0] + 3);
            int[] sharp = EqOptimizer.suggest(of(f -> t.at(f) + (f > 5000 ? 7 : 0)), t, eq, new int[n]).steps;
            assertTrue(n + " Hoehen runter " + Arrays.toString(sharp), sharp[n - (n > 5 ? 2 : 1)] < 0);
        }
    }

    @Test public void teslaStaysInRangeAndHitsTheRightSlider() {
        EqProfile eq = EqProfile.tesla();
        Target t = Target.BALANCED;
        assertArrayEquals(new int[5], EqOptimizer.suggest(of(t::at), t, eq, new int[5]).steps);
        for (int i = 0; i < 5; i++) {
            final int k = i;
            int[] s = EqOptimizer.suggest(of(f -> t.at(f) + 5 * eq.shape(k, f)), t, eq, new int[5]).steps;
            for (int j = 0; j < 5; j++) if (j != i) assertTrue(i + ": " + Arrays.toString(s), s[i] < s[j] - 3);
        }
        for (int s : EqOptimizer.suggest(of(f -> f < 1000 ? 30 : -30), t, eq, new int[5]).steps)
            assertTrue(s >= -16 && s <= 12);
    }

    @Test public void limitsAreRespected() {
        for (int max : new int[] {3, 5, 7, 12, 20})
            for (int n : new int[] {3, 7, 13}) {
                EqProfile eq = EqProfile.preset(n, max);
                for (int s : EqOptimizer.suggest(of(f -> f < 1000 ? -30 : 30), Target.BASS, eq, new int[n]).steps) {
                    assertTrue(Math.abs(s) <= max);
                    assertTrue(s * eq.dbPerStep <= EqOptimizer.MAX_BOOST_DB + 1e-6);
                }
            }
    }

    @Test public void missingSubBassIsNotBoosted() {
        Target t = Target.BALANCED;
        int[] s = EqOptimizer.suggest(of(f -> t.at(f) - (f < 70 ? 25 : 0)), t, EqProfile.preset(10, 12), new int[10]).steps;
        assertTrue(Arrays.toString(s), s[0] <= 1 && s[1] <= 1);
    }

    @Test public void invalidProfilesAreRejected() {
        for (double[] f : new double[][] {{}, {10}, {100, 100}, {500, 200}, {Double.NaN}})
            assertThrows(IllegalArgumentException.class, () -> new EqProfile(f, 6, 1, false));
    }

    /**
     * Gesamttest: messen, Vorschlag einstellen, nachmessen, nachbessern. Das Radio weicht dabei absichtlich
     * von den Annahmen der App ab (andere Filterbreite, andere Wirkung pro Stufe).
     */
    @Test public void improvesRandomCars() throws Exception {
        int cars = 100;
        // [Auto] = Abweichung vorher, nach dem Einstellen, nach dem Nachmessen
        double[][] e = java.util.stream.IntStream.range(0, cars).parallel().mapToObj(i -> {
            try { return tune(i); } catch (Exception x) { throw new AssertionError("Auto " + i, x); }
        }).toArray(double[][]::new);
        int better1 = 0, better2 = 0, worse = 0;
        double sum0 = 0, sum1 = 0, sum2 = 0, worstRise = -99;
        for (double[] c : e) {
            sum0 += c[0]; sum1 += c[1]; sum2 += c[2];
            if (c[1] < c[0]) better1++;
            if (c[2] < c[0]) better2++;
            double rise = Math.max(c[1], c[2]) - c[0];
            if (rise > 0.3) worse++;
            worstRise = Math.max(worstRise, rise);
        }
        System.out.printf("%d Autos: Abweichung vom Ziel %.2f dB -> %.2f dB -> nach Nachmessen %.2f dB; verbessert %d / %d; schlechtester Fall %+.2f dB%n",
                cars, sum0 / cars, sum1 / cars, sum2 / cars, better1, better2, worstRise);
        assertEquals("verschlechtert", 0, worse);
        assertTrue(better1 >= 97 && better2 >= 97);
        assertTrue(sum1 < 0.75 * sum0);
        assertTrue(sum2 <= sum1);
    }

    private static double[] tune(int i) throws Exception {
        int[] kinds = {3, 5, 7, 10, 13}, ranges = {5, 6, 7, 9, 10, 12, 14};
        CarSimulator car = new CarSimulator(1000 + i);
        boolean tesla = i % 4 == 3;
        EqProfile eq = tesla ? EqProfile.tesla() : EqProfile.preset(kinds[i % kinds.length], ranges[i % ranges.length]);
        int n = eq.freqs.length;
        car.eq = eq;
        car.trueDbPerStep = eq.dbPerStep * (tesla ? 0.9 + 0.2 * car.rnd.nextDouble() : 0.6 + 0.8 * car.rnd.nextDouble());
        car.qFactor = 0.75 + 0.6 * car.rnd.nextDouble();
        Target t = Target.values()[i % 3];
        int[] s0 = new int[n];
        Measurement m0 = measure(car, s0);
        int[] s1 = EqOptimizer.suggest(m0, t, eq, s0).steps;
        Measurement m1 = measure(car, s1);
        EqProfile refined = eq.withDbPerStep(EqOptimizer.refineDbPerStep(eq, m0, s0, m1, s1));
        Measurement m2 = measure(car, EqOptimizer.suggest(m1, t, refined, s1).steps);
        return new double[] {EqOptimizer.error(m0.response, m0, t), EqOptimizer.error(m1.response, m0, t),
                EqOptimizer.error(m2.response, m0, t)};
    }

    private static Measurement measure(CarSimulator car, int[] steps) throws Exception {
        car.steps = steps;
        car.build();
        return new MeasurementRunner(car, car.user()).run();
    }
}
