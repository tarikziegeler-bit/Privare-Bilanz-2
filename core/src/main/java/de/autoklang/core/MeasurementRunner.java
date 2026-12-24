package de.autoklang.core;

/** Kompletter Messablauf. Kennt nur die Schnittstelle {@link AudioIo} und ist deshalb ohne Handy testbar. */
public final class MeasurementRunner {
    public enum Output { SILENCE, BOTH, LEFT, RIGHT }
    public enum Phase { AMBIENT, LEVEL, BOTH, LEFT, RIGHT, ANALYSE }
    public enum Hint { LOUDER, QUIETER, HOLD }

    public interface AudioIo {
        void play(Output output);
        /** Liefert die naechsten n Samples, lueckenlos. Wirft bei Abbruch. */
        float[] record(int n) throws Exception;
    }

    public interface Listener {
        void onPhase(Phase phase, double progress);
        /** level 0..1: Anteil der Frequenzbaender, die deutlich ueber dem Umgebungsgeraeusch liegen. */
        void onLevel(double level, Hint hint);
    }

    private static final int RATE = TestSignal.RATE;
    private static final int LIVE = 1 << 15;
    /** Muss laenger sein als jede Bluetooth-/Android-Auto-Verzoegerung. */
    private static final int SETTLE = 2 * RATE;
    private static final double CLIP = 0.985;

    private final AudioIo io;
    private final Listener listener;
    private final Spectrum live = new Spectrum(LIVE), fine = new Spectrum(2 * TestSignal.PERIOD);

    public MeasurementRunner(AudioIo io, Listener listener) {
        this.io = io;
        this.listener = listener;
    }

    public Measurement run() throws Exception {
        listener.onPhase(Phase.AMBIENT, 0);
        io.play(Output.SILENCE);
        io.record(RATE);
        double[] ambient = Spectrum.median(fine.segments(io.record(5 * RATE)));

        listener.onPhase(Phase.LEVEL, 0.15);
        io.play(Output.BOTH);
        adjustLevel(ambient);

        listener.onPhase(Phase.BOTH, 0.35);
        io.play(Output.SILENCE);
        io.record(SETTLE);
        io.play(Output.BOTH);
        float[] onset = io.record(2 * SETTLE);
        double[] both = section(io.record(7 * RATE));
        checkMicProcessing(onset, both);

        listener.onPhase(Phase.LEFT, 0.5);
        io.play(Output.LEFT);
        io.record(SETTLE);
        double[] left = section(io.record(6 * RATE));

        listener.onPhase(Phase.RIGHT, 0.7);
        io.play(Output.RIGHT);
        io.record(SETTLE);
        double[] right = section(io.record(6 * RATE));

        // Kontrolle: Klingt der Anfang noch gleich laut? Sonst wurde zwischendurch an der Lautstaerke gedreht.
        listener.onPhase(Phase.ANALYSE, 0.9);
        io.play(Output.BOTH);
        io.record(SETTLE);
        double[] again = section(io.record(4 * RATE));
        if (Math.abs(Spectrum.level(again, 200, 6000) - Spectrum.level(both, 200, 6000)) > 1.5)
            throw new MeasurementException(MeasurementException.Reason.UNSTABLE);

        io.play(Output.SILENCE);
        io.record(SETTLE);
        double[] ambientAfter = Spectrum.median(fine.segments(io.record(3 * RATE)));
        return analyse(ambient, ambientAfter, both, left, right);
    }

    private void adjustLevel(double[] ambient) throws Exception {
        double[] history = {-200, -200, -200};
        double ceiling = 1e9; // Pegel, bei dem das Mikrofon uebersteuert hat
        io.record(SETTLE);
        for (int i = 0; i < 130; i++) { // hoechstens ca. 90 Sekunden
            float[] x = io.record(LIVE);
            double[] p = live.bands(x, 0);
            double level = Spectrum.level(p, 200, 6000);
            boolean clipped = clipped(x);
            double coverage = coverage(p, ambient);
            boolean stable = true;
            for (double h : history) stable &= Math.abs(h - level) < 1.5;
            history[i % 3] = level;
            if (clipped) ceiling = Math.min(ceiling, level);
            // Mehr als "knapp unter der Uebersteuerung" geht nicht, dann nicht weiter "lauter" verlangen.
            boolean enough = coverage >= 0.85 || coverage >= 0.6 && level > ceiling - 6;
            listener.onLevel(coverage, clipped ? Hint.QUIETER : enough ? Hint.HOLD : Hint.LOUDER);
            // Laute Umgebung: nach 25 s auch mit weniger Baendern messen, das Ergebnis traegt dann einen Hinweis.
            if (stable && !clipped && (enough || i > 36 && coverage >= 0.6)) return;
        }
        throw new MeasurementException(MeasurementException.Reason.TOO_QUIET);
    }

    private static double coverage(double[] p, double[] ambient) {
        int ok = 0, all = 0;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!Bands.in(b, 50, 10000)) continue;
            all++;
            if (Bands.db(p[b]) - Bands.db(ambient[b]) >= 12) ok++;
        }
        return (double) ok / all;
    }

    private static boolean clipped(float[] x) {
        int n = 0;
        for (float v : x) if (Math.abs(v) >= CLIP) n++;
        return n > 3;
    }

    private double[] section(float[] x) throws MeasurementException {
        if (clipped(x)) throw new MeasurementException(MeasurementException.Reason.CLIPPED);
        double[][] seg = fine.segments(x);
        double mid = Spectrum.level(Spectrum.median(seg), 200, 6000);
        int far = 0;
        for (double[] p : seg) if (Math.abs(Spectrum.level(p, 200, 6000) - mid) > 1.5) far++;
        // Ein kurzes Geraeusch (Hupe, Tuer) faengt der Median ab, solange es weniger als die Haelfte betrifft.
        if (far * 2 >= seg.length) throw new MeasurementException(MeasurementException.Reason.UNSTABLE);
        return Spectrum.median(seg);
    }

    /** Rauschunterdrueckung oder Regelautomatik im Handy laesst den Pegel nach dem Einsetzen abfallen. */
    private void checkMicProcessing(float[] onset, double[] settled) throws MeasurementException {
        double end = Spectrum.level(settled, 200, 6000);
        int high = 0;
        for (double[] s : live.segments(onset)) if (Spectrum.level(s, 200, 6000) > end + 3) high++;
        if (high >= 2) throw new MeasurementException(MeasurementException.Reason.MIC_PROCESSED);
    }

    private Measurement analyse(double[] before, double[] after, double[] both, double[] left, double[] right)
            throws MeasurementException {
        float[] period = TestSignal.pinkPeriod(), two = java.util.Arrays.copyOf(period, 2 * period.length);
        System.arraycopy(period, 0, two, period.length, period.length);
        double[] ref = fine.bands(two, 0);
        double[] resp = new double[Bands.COUNT], conf = new double[Bands.COUNT];
        int usable = 0, needed = 0;
        for (int b = 0; b < Bands.COUNT; b++) {
            double noise = Math.max(before[b], after[b]);
            // Tiefbass kommt in Musik aus beiden Kanaelen gleich, darueber zaehlt die Leistungssumme:
            // sonst wuerde die Ausloeschung zwischen links und rechts als Klangfehler gewertet.
            double sum = left[b] + right[b], f = Bands.CENTERS[b];
            double mix = f < 180 ? 1 : f > 220 ? 0 : 0.5;
            double n = noise * (mix + 2 * (1 - mix)), total = mix * both[b] + (1 - mix) * sum;
            double snr = Bands.db(total) - Bands.db(n);
            conf[b] = Math.max(0, Math.min(1, (snr - 5) / 7));
            resp[b] = Bands.db(Math.max(total - n, total * 0.1)) - Bands.db(ref[b]);
            if (Bands.in(b, 50, 10000)) {
                needed++;
                if (conf[b] >= 0.5) usable++;
            }
        }
        if (usable < needed * 0.55) throw new MeasurementException(MeasurementException.Reason.NOISE_CHANGED);
        double mean = 0, weight = 0;
        for (int b = 0; b < Bands.COUNT; b++) if (Bands.in(b, 200, 4000)) {
            mean += resp[b] * conf[b];
            weight += conf[b];
        }
        if (weight < 3) throw new MeasurementException(MeasurementException.Reason.NOISE_CHANGED);
        for (int b = 0; b < Bands.COUNT; b++) resp[b] -= mean / weight;
        return new Measurement(resp, conf, Spectrum.level(left, 500, 4000) - Spectrum.level(right, 500, 4000));
    }
}
