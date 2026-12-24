package de.autoklang.core;

/** Ergebnis einer Messung: Frequenzgang am Mikrofon, 0 dB = Mittel von 200 Hz bis 4 kHz. */
public final class Measurement {
    public final double[] response;
    /** 0 = unbrauchbar (Umgebung zu laut), 1 = verlaesslich. */
    public final double[] confidence;
    /** Links minus rechts in dB. */
    public final double balanceDb;

    public Measurement(double[] response, double[] confidence, double balanceDb) {
        if (response.length != Bands.COUNT || confidence.length != Bands.COUNT)
            throw new IllegalArgumentException("Falsche Bandzahl");
        this.response = response;
        this.confidence = confidence;
        this.balanceDb = balanceDb;
    }

    public boolean noisy() {
        int bad = 0;
        for (int b = 0; b < Bands.COUNT; b++) if (Bands.in(b, 50, 10000) && confidence[b] < 0.5) bad++;
        return bad >= 3;
    }
}
