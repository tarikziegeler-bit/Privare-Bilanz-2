package de.autoklang.core;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class TeslaEqTest {
    private static short[] noise() {
        Random r = new Random(1);
        short[] s = new short[2 * 2 * TeslaEq.RATE];
        double low = 0;
        for (int i = 0; i < s.length; i++) {
            low += (r.nextGaussian() * 30000 - low) * 0.1;
            s[i] = (short) Math.max(-32768, Math.min(32767, low));
        }
        return s;
    }

    /** Die nachgemessenen Bandgrenzen: an jeder wirken beide Nachbarregler etwa gleich stark. */
    @Test public void slidersMatchMeasuredRanges() {
        double[] edge = {94, 354, 1330, 5560};
        for (int i = 0; i < 4; i++) {
            double[] x = new double[5], y = new double[5];
            x[i] = -8;
            y[i + 1] = -8;
            assertEquals(TeslaEq.response(x, edge[i]), TeslaEq.response(y, edge[i]), 0.8);
        }
        assertEquals(-8, TeslaEq.response(new double[] {0, 0, -8, 0, 0}, 690), 0.01);
    }

    @Test public void bothVariantsAreEquallyLoudAndNeverClip() {
        Random r = new Random(2);
        for (int k = 0; k < 20; k++) {
            double[][] g = new double[2][5];
            for (int i = 0; i < 5; i++) { g[0][i] = r.nextDouble() * 16 - 8; g[1][i] = r.nextDouble() * 16 - 8; }
            float[][] v = TeslaEq.render(noise(), g[0], g[1]);
            assertEquals(TeslaEq.loudness(v[0]), TeslaEq.loudness(v[1]), 0.01);
            for (float[] x : v) for (float y : x) assertTrue(Math.abs(y) < 0.98);
        }
    }

    @Test public void loopHasNoClick() {
        int n = 2 * TeslaEq.RATE;
        short[] s = new short[2 * n];
        for (int i = 0; i < n; i++) s[2 * i] = s[2 * i + 1] = (short) (8000 * Math.sin(2 * Math.PI * 50 * i / TeslaEq.RATE));
        float[] v = TeslaEq.render(s, new double[] {8, -8, 8, 0, 0}, new double[5])[0];
        double step = 0;
        for (int i = 2; i < v.length; i += 2) step = Math.max(step, Math.abs(v[i] - v[i - 2]));
        assertTrue(Math.abs(v[0] - v[v.length - 2]) <= step * 1.05);
    }

    @Test public void snapsToTeslaSteps() {
        assertArrayEquals(new double[] {-1, 1.5, 8, -8, 0}, TeslaEq.snap(new double[] {-1.1, 1.3, 9, -12, 0.2}), 0);
    }
}
