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

    @Test public void rejectsNoiseSuppression() throws Exception {
        for (int seed = 0; seed < 6; seed++) {
            CarSimulator c = new CarSimulator(seed);
            c.fault = CarSimulator.Fault.NOISE_SUPPRESSION;
            expect(MeasurementException.Reason.MIC_PROCESSED, c);
        }
    }

    @Test public void rejectsVolumeChange() throws Exception {
        // Zu verschiedenen Zeitpunkten waehrend der Messung leiser gedreht
        for (int second = 15; second <= 37; second++) {
            CarSimulator c = new CarSimulator(2);
            c.userTurnsUp = false;
            c.fault = CarSimulator.Fault.VOLUME_JUMP;
            c.jumpAt = second;
            try { measure(c); fail("Sekunde " + second); } catch (MeasurementException e) {
                assertTrue(second + " " + e.reason, e.reason == MeasurementException.Reason.UNSTABLE
                        || e.reason == MeasurementException.Reason.MIC_PROCESSED);
            }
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
