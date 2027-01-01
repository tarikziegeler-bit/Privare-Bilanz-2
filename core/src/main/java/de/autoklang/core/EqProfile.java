package de.autoklang.core;

/** Beschreibt den Equalizer des Autoradios: Regler, Stufen und Wirkung pro Stufe. */
public final class EqProfile {
    public final double[] freqs;
    public final int maxStep;
    public final double dbPerStep;
    /** Bass/Mitten/Hoehen: aeussere Regler wirken als Kuhschwanzfilter. */
    public final boolean tone;

    public EqProfile(double[] freqs, int maxStep, double dbPerStep, boolean tone) {
        if (freqs.length == 0 || maxStep < 1 || !(dbPerStep > 0)) throw new IllegalArgumentException("EQ ungueltig");
        for (int i = 0; i < freqs.length; i++)
            if (!(freqs[i] >= 20 && freqs[i] <= 20000) || i > 0 && freqs[i] <= freqs[i - 1])
                throw new IllegalArgumentException("Frequenzen ungueltig");
        this.freqs = freqs.clone();
        this.maxStep = maxStep;
        this.dbPerStep = dbPerStep;
        this.tone = tone;
    }

    public static EqProfile preset(int bands, int maxStep) {
        double[] f;
        switch (bands) {
            case 2: f = new double[] {100, 10000}; break;
            case 3: f = new double[] {100, 1000, 10000}; break;
            case 5: f = new double[] {80, 250, 800, 2500, 8000}; break;
            case 7: f = new double[] {60, 150, 400, 1000, 2500, 6300, 16000}; break;
            case 10: f = new double[] {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000}; break;
            case 13: f = new double[] {50, 80, 125, 200, 315, 500, 800, 1250, 2000, 3150, 5000, 8000, 12500}; break;
            default: throw new IllegalArgumentException("Unbekannte Bandzahl " + bands);
        }
        return new EqProfile(f, maxStep, defaultDbPerStep(maxStep), bands <= 3);
    }

    /** Tesla: fuenf Regler in echten dB, 0,5-dB-Schritte, -8 bis +8 dB. */
    public static final double TESLA_DB_PER_STEP = 0.5;

    /**
     * Mittenfrequenzen aus einer Messung am Model 3 (2025) mit kalibriertem Mikrofon: Die Regler wirken auf
     * 26-94, 94-354, 354-1330, 1330-5560 und 5560-16500 Hz; hier steht jeweils die geometrische Mitte.
     * teslamotorsclub.com/tmc/threads/2024-tesla-model3-long-range-sound-system-measurement.328826
     */
    public static EqProfile tesla() {
        return new EqProfile(new double[] {50, 180, 690, 2700, 9600}, 16, TESLA_DB_PER_STEP, false);
    }

    /** Vollausschlag liegt bei Autoradios fast immer um 12 dB; die Nachmessung bestimmt den echten Wert. */
    public static double defaultDbPerStep(int maxStep) {
        return Math.max(0.5, Math.min(2, 12.0 / maxStep));
    }

    public EqProfile withDbPerStep(double db) { return new EqProfile(freqs, maxStep, db, tone); }

    /** Wirkung von Regler i bei Frequenz f in dB pro dB Reglerstellung. */
    public double shape(int i, double f) {
        int last = freqs.length - 1;
        double g = 6;
        if (tone && i == 0) return Biquad.lowShelf(freqs[0] * 1.6, g).db(f) / g;
        if (tone && i == last) return Biquad.highShelf(freqs[last] * 0.5, g).db(f) / g;
        return Biquad.peak(freqs[i], q(i), g).db(f) / g;
    }

    private double q(int i) {
        if (tone) return 0.6;
        if (freqs.length == 1) return 1;
        int last = freqs.length - 1;
        double oct = i == 0 ? log2(freqs[1] / freqs[0]) : i == last ? log2(freqs[last] / freqs[last - 1])
                : log2(freqs[i + 1] / freqs[i - 1]) / 2;
        double r = Math.pow(2, Math.max(0.5, oct));
        return Math.sqrt(r) / (r - 1);
    }

    private static double log2(double x) { return Math.log(x) / Math.log(2); }
}
