package de.autoklang.app;

import android.content.Context;
import android.content.SharedPreferences;
import de.autoklang.core.TeslaEq;
import java.util.Arrays;

/** Merkt sich die bisherige Reglerstellung und das letzte Ergebnis. */
final class Store {
    private static final double[] DEFAULT = {-1, 1, 3, 3, -2.5};

    double[] current;
    /** null, solange kein Hoertest beendet wurde */
    double[] result;

    private final SharedPreferences prefs;

    Store(Context c) {
        prefs = c.getSharedPreferences("hoertest", Context.MODE_PRIVATE);
        current = read("current");
        if (current == null) current = DEFAULT.clone();
        result = read("result");
    }

    private double[] read(String key) {
        try {
            String[] p = prefs.getString(key, "").split(" ");
            if (p.length != TeslaEq.BANDS) return null;
            double[] d = new double[p.length];
            for (int i = 0; i < d.length; i++) {
                d[i] = Double.parseDouble(p[i]);
                if (!(Math.abs(d[i]) <= TeslaEq.MAX)) return null;
            }
            return d;
        } catch (NumberFormatException | ClassCastException e) {
            return null;
        }
    }

    void save() {
        prefs.edit().putString("current", text(current)).putString("result", result == null ? "" : text(result)).apply();
    }

    private static String text(double[] d) { return Arrays.toString(d).replaceAll("[\\[\\],]", ""); }
}
