package de.autoklang.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class MeasurementTest {
    private static Measurement measure(CarSimulator car) throws Exception {
        car.build();
        return new MeasurementRunner(car, car.user()).run();
    }

    private static void expect(MeasurementException.Reason reason, CarSimulator car) throws Exception {
        try {
            measure(car);
            fail("Messung haette abbrechen muessen: " + reason);
        } catch (MeasurementException e) {
            assertEquals(reason, e.reason);
        }
    }

    private static float[] twice(float[] p) {
        float[] x = java.util.Arrays.copyOf(p, 2 * p.length);
        System.arraycopy(p, 0, x, p.length, p.length);
        return x;
    }

    @Test public void resultDoesNotDependOnStartTime() {
        float[] p = twice(twice(TestSignal.pinkPeriod()));
        Spectrum s = new Spectrum(2 * TestSignal.PERIOD);
        double[] a = s.bands(p, 0);
        for (int off : new int[] {777, 12345, 30001}) {
            double[] b = s.bands(p, off);
            for (int i = 0; i < a.length; i++) assertEquals("Band " + i, Bands.db(a[i]), Bands.db(b[i]), 0.6);
        }
    }

    @Test public void signalIsPinkAndDoesNotClip() {
        float[] p = TestSignal.pinkPeriod();
        double[] lv = new Spectrum(2 * TestSignal.PERIOD).bands(twice(p), 0);
        double total = 0;
        for (float v : p) { assertTrue(Math.abs(v) <= 0.7001); total += v * v / (double) p.length; }
        for (int b = 14; b < lv.length; b++) assertEquals("Band " + b, Bands.db(lv[16]), Bands.db(lv[b]), 0.7);
        for (int b = 3; b < 13; b++) assertEquals("Band " + b, Bands.db(lv[12]), Bands.db(lv[b]), 1.0);
        System.out.printf("Testsignal: %.1f dBFS RMS%n", Bands.db(total));
        assertTrue(Bands.db(total) > -20);
    }

    /** Trifft die Messung den echten Klang trotz Bluetooth-Verzoegerung, Taktabweichung und Raumklang? */
    @Test public void measuresTrueResponse() throws Exception {
        double worst = 0;
        for (int seed = 0; seed < 12; seed++) {
            CarSimulator car = new CarSimulator(seed);
            Measurement m = measure(car);
            double[] d = car.truth();
            double mean = 0, sq = 0;
            int n = 0;
            for (int b = 0; b < d.length; b++) { d[b] -= m.response[b]; if (Bands.in(b, 250, 10000)) { mean += d[b]; n++; } }
            for (int b = 0; b < d.length; b++) if (Bands.in(b, 250, 10000)) sq += Math.pow(d[b] - mean / n, 2);
            double rms = Math.sqrt(sq / n);
            worst = Math.max(worst, rms);
            double expected = -20 * Math.log10(car.rightGain);
            assertEquals("Balance", expected, m.balanceDb, 0.8);
        }
        System.out.printf("Messabweichung ab 250 Hz, schlechtester Fall: %.2f dB%n", worst);
        assertTrue("" + worst, worst < 1.5);
    }

    @Test public void shortHornDoesNotMatter() throws Exception {
        Measurement clean = measure(new CarSimulator(3));
        for (int second : new int[] {18, 26, 33}) {
            CarSimulator car = new CarSimulator(3);
            car.fault = CarSimulator.Fault.HORN;
            car.jumpAt = second;
            Measurement m = measure(car);
            for (int i = 4; i < 27; i++) assertEquals("Band " + i, clean.response[i], m.response[i], 1.0);
        }
    }

    @Test public void rejectsDisconnectedCar() throws Exception {
        CarSimulator c = new CarSimulator(1);
        c.fault = CarSimulator.Fault.DISCONNECTED;
        expect(MeasurementException.Reason.TOO_QUIET, c);
    }

    @Test public void rejectsTooQuiet() throws Exception {
        CarSimulator c = new CarSimulator(1);
        c.volume = 0.0005;
        c.userTurnsUp = false;
        expect(MeasurementException.Reason.TOO_QUIET, c);
    }

    /** Fehlalarm aus dem ersten Praxistest: nichts verstellt, trotzdem "Lautstaerke geaendert". */
    @Test public void levelChangesDoNotMatter() throws Exception {
        for (CarSimulator.Fault fault : new CarSimulator.Fault[] {CarSimulator.Fault.RADIO_FADES_IN,
                CarSimulator.Fault.MIC_AGC, CarSimulator.Fault.DROPOUTS, CarSimulator.Fault.NOISE_SUPPRESSION}) {
            for (int seed = 2; seed < 5; seed++) check(seed, fault, 28);
        }
        for (int second = 12; second <= 40; second += 2) check(2, CarSimulator.Fault.VOLUME_JUMP, second);
    }

    private final java.util.Map<Integer, Measurement> clean = new java.util.HashMap<>();

    private void check(int seed, CarSimulator.Fault fault, int second) throws Exception {
        if (!clean.containsKey(seed)) clean.put(seed, measure(new CarSimulator(seed)));
        CarSimulator c = new CarSimulator(seed);
        c.fault = fault;
        c.jumpAt = second;
        String name = fault + " Auto " + seed + " Sekunde " + second;
        Measurement m;
        try { m = measure(c); } catch (MeasurementException e) { throw new AssertionError(name + ": " + e.reason, e); }
        double sq = 0, w = 0;
        for (int b = 0; b < Bands.COUNT; b++) if (Bands.in(b, 50, 10000) && m.confidence[b] > 0.5) {
            sq += Math.pow(m.response[b] - clean.get(seed).response[b], 2);
            w++;
        }
        assertTrue(name + ": " + Math.sqrt(sq / w) + " dB", Math.sqrt(sq / w) < 1);
    }

    @Test public void soundIsNeverPausedDuringMeasurement() throws Exception {
        CarSimulator c = new CarSimulator(1);
        measure(c);
        // Stille nur vor dem ersten und nach dem letzten Ton
        int first = c.played.indexOf(MeasurementRunner.Output.BOTH);
        int last = c.played.lastIndexOf(MeasurementRunner.Output.BOTH);
        assertFalse(c.played.toString(), c.played.subList(first, last).contains(MeasurementRunner.Output.SILENCE));
    }

    @Test public void rejectsEqualizerChange() throws Exception {
        for (int second : new int[] {20, 27, 33}) {
            CarSimulator c = new CarSimulator(2);
            c.fault = CarSimulator.Fault.EQ_CHANGED;
            c.jumpAt = second;
            expect(MeasurementException.Reason.UNSTABLE, c);
        }
    }

    @Test public void monoRadioIsAccepted() throws Exception {
        CarSimulator c = new CarSimulator(4);
        c.mono = true;
        assertEquals(-20 * Math.log10(c.rightGain), measure(c).balanceDb, 0.5);
    }

    @Test public void loudSurroundingsAreFlaggedNotHidden() throws Exception {
        CarSimulator c = new CarSimulator(5);
        c.noise = 0.02;
        try { assertTrue(measure(c).noisy()); } catch (MeasurementException e) {
            assertTrue(e.reason.name(), e.reason == MeasurementException.Reason.TOO_QUIET
                    || e.reason == MeasurementException.Reason.NOISE_CHANGED);
        }
    }
}
