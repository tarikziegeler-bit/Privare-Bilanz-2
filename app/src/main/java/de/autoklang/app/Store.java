package de.autoklang.app;

import android.content.Context;
import android.content.SharedPreferences;
import de.autoklang.core.EqProfile;
import de.autoklang.core.Measurement;
import de.autoklang.core.Target;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Einstellungen und letztes Ergebnis. Tonaufnahmen werden nie gespeichert. */
final class Store {
    static final int TESLA = -1;

    /** TESLA, 2, 3, 5, 7, 10, 13 oder 0 fuer eigene Frequenzen. */
    int bands = TESLA;
    int maxStep = 6;
    double[] custom = {60, 250, 1000, 4000, 12000};
    Target target = Target.BALANCED;
    double dbPerStep; // 0 = noch nicht bestimmt
    Measurement measurement;
    int[] applied;

    private final SharedPreferences prefs;

    Store(Context c) {
        prefs = c.getSharedPreferences("autoklang", Context.MODE_PRIVATE);
        String s = prefs.getString("state", null);
        if (s == null) return;
        try {
            JSONObject o = new JSONObject(s);
            // Bis 1.1 gab es kein Tesla-Profil
            if (o.optInt("version") < 2) return;
            bands = o.getInt("bands");
            maxStep = o.getInt("maxStep");
            custom = doubles(o.getJSONArray("custom"));
            target = Target.valueOf(o.getString("target"));
            dbPerStep = o.getDouble("dbPerStep");
            int n = profile().freqs.length;
            if (o.has("response")) {
                Measurement m = new Measurement(doubles(o.getJSONArray("response")),
                        doubles(o.getJSONArray("confidence")), o.getDouble("balance"));
                double[] a = doubles(o.getJSONArray("applied"));
                if (a.length == n) {
                    applied = new int[n];
                    for (int i = 0; i < n; i++) applied[i] = (int) a[i];
                    measurement = m;
                }
            }
        } catch (JSONException | IllegalArgumentException e) {
            prefs.edit().clear().apply();
            bands = TESLA; maxStep = 6; dbPerStep = 0; measurement = null; applied = null; target = Target.BALANCED;
            custom = new double[] {60, 250, 1000, 4000, 12000};
        }
    }

    EqProfile profile() {
        EqProfile p = bands == TESLA ? EqProfile.tesla() : bands == 0
                ? new EqProfile(custom, maxStep, EqProfile.defaultDbPerStep(maxStep), false)
                : EqProfile.preset(bands, maxStep);
        return dbPerStep > 0 ? p.withDbPerStep(dbPerStep) : p;
    }

    boolean tesla() { return bands == TESLA; }

    /** Anderes Radio: altes Ergebnis passt nicht mehr. */
    void equalizerChanged() {
        dbPerStep = 0;
        measurement = null;
        applied = null;
        save();
    }

    void save() {
        try {
            JSONObject o = new JSONObject().put("version", 2).put("bands", bands).put("maxStep", maxStep).put("custom", array(custom))
                    .put("target", target.name()).put("dbPerStep", dbPerStep);
            if (measurement != null) {
                double[] a = new double[applied.length];
                for (int i = 0; i < a.length; i++) a[i] = applied[i];
                o.put("response", array(measurement.response)).put("confidence", array(measurement.confidence))
                        .put("balance", measurement.balanceDb).put("applied", array(a));
            }
            prefs.edit().putString("state", o.toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONArray array(double[] v) throws JSONException {
        JSONArray a = new JSONArray();
        for (double x : v) a.put(x);
        return a;
    }

    private static double[] doubles(JSONArray a) throws JSONException {
        double[] v = new double[a.length()];
        for (int i = 0; i < v.length; i++) v[i] = a.getDouble(i);
        return v;
    }
}
