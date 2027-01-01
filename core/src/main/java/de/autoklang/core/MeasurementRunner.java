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
    private static final int SETTLE = RATE * 5 / 2;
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

        // Ab hier laeuft der Ton ohne Pause durch: viele Radios schalten bei Stille stumm und blenden wieder ein.
        listener.onPhase(Phase.BOTH, 0.3);
        Section both = section(7, ambient);

        listener.onPhase(Phase.LEFT, 0.5);
        io.play(Output.LEFT);
        io.record(SETTLE);
        Section left = section(6, ambient);

        listener.onPhase(Phase.RIGHT, 0.7);
        io.play(Output.RIGHT);
        io.record(SETTLE);
        Section right = section(6, ambient);

        listener.onPhase(Phase.ANALYSE, 0.9);
        io.play(Output.BOTH);
        io.record(SETTLE);
        Section again = section(4, ambient);

        io.play(Output.SILENCE);
        io.record(SETTLE);
        double[] ambientAfter = Spectrum.median(fine.segments(io.record(3 * RATE)));
        return analyse(ambient, ambientAfter, both, left, right, again);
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
            for (double h : history) stable &= Math.abs(h - level) < 2.5;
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

    /** Ein Messabschnitt: Terzleistungen beim mittleren Pegel. */
    private static final class Section {
        final double[] power;
        final double level;

        Section(double[] power, double level) {
            this.power = power;
            this.level = level;
        }
    }

    /**
     * Misst die Klangform. Der Pegel darf dabei schwanken (Radio blendet ein, Lautstaerkeregelung, Mikrofonautomatik):
     * jeder Teilabschnitt wird auf gleichen Pegel gebracht. Gestoerte Aufnahmen werden automatisch wiederholt.
     */
    private Section section(int seconds, double[] ambient) throws Exception {
        MeasurementException.Reason reason = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            float[] x = io.record(seconds * RATE);
            if (clipped(x)) { reason = MeasurementException.Reason.CLIPPED; continue; }
            double quiet = Spectrum.level(ambient, 200, 6000);
            double[][] seg = fine.segments(x);
            java.util.List<double[]> shapes = new java.util.ArrayList<>();
            java.util.List<Double> levels = new java.util.ArrayList<>();
            for (double[] p : seg) {
                double level = Spectrum.level(p, 200, 6000);
                if (level < quiet + 6) continue; // Tonaussetzer
                double[] shape = p.clone();
                for (int b = 0; b < shape.length; b++) shape[b] /= Math.pow(10, level / 10);
                shapes.add(shape);
                levels.add(level);
            }
            if (shapes.size() * 2 <= seg.length) { reason = MeasurementException.Reason.SIGNAL_LOST; continue; }
            double[] typical = Spectrum.median(shapes.toArray(new double[0][]));
            for (int i = shapes.size() - 1; i >= 0; i--)
                if (difference(shapes.get(i), typical) > 2.5) { shapes.remove(i); levels.remove(i); }
            if (shapes.size() * 2 <= seg.length) { reason = MeasurementException.Reason.UNSTABLE; continue; }
            double[] power = Spectrum.median(shapes.toArray(new double[0][]));
            java.util.Collections.sort(levels);
            double level = levels.get(levels.size() / 2);
            for (int b = 0; b < power.length; b++) power[b] *= Math.pow(10, level / 10);
            return new Section(power, level);
        }
        throw new MeasurementException(reason);
    }

    /** Mittlerer Unterschied der Klangform in dB, unabhaengig vom Pegel. */
    private static double difference(double[] p, double[] q) {
        double mean = 0, sum = 0;
        int n = 0;
        for (int b = 0; b < p.length; b++) if (Bands.in(b, 200, 6000)) { mean += Bands.db(p[b]) - Bands.db(q[b]); n++; }
        mean /= n;
        for (int b = 0; b < p.length; b++) if (Bands.in(b, 200, 6000))
            sum += Math.pow(Bands.db(p[b]) - Bands.db(q[b]) - mean, 2);
        return Math.sqrt(sum / n);
    }

    private Measurement analyse(double[] before, double[] after, Section whole, Section l, Section r, Section again)
            throws MeasurementException {
        // Nur eine andere Klangform ist ein Problem (Equalizer verstellt, Handy bewegt), nicht ein anderer Pegel.
        if (difference(whole.power, again.power) > 2) throw new MeasurementException(MeasurementException.Reason.UNSTABLE);
        double[] both = whole.power, left = l.power, right = r.power;
        // Links und rechts einzeln auf den Pegel von "beide" bringen, falls er sich zwischendurch verschoben hat.
        double[] pair = new double[Bands.COUNT];
        for (int b = 0; b < Bands.COUNT; b++) pair[b] = left[b] + right[b];
        double scale = Math.pow(10, (Spectrum.level(both, 300, 6000) - Spectrum.level(pair, 300, 6000)) / 10);
        float[] period = TestSignal.pinkPeriod(), two = java.util.Arrays.copyOf(period, 2 * period.length);
        System.arraycopy(period, 0, two, period.length, period.length);
        double[] ref = fine.bands(two, 0);
        double[] resp = new double[Bands.COUNT], conf = new double[Bands.COUNT];
        int usable = 0, needed = 0;
        for (int b = 0; b < Bands.COUNT; b++) {
            double noise = Math.max(before[b], after[b]);
            // Tiefbass kommt in Musik aus beiden Kanaelen gleich, darueber zaehlt die Leistungssumme:
            // sonst wuerde die Ausloeschung zwischen links und rechts als Klangfehler gewertet.
            double sum = pair[b] * scale, f = Bands.CENTERS[b];
            double mix = f < 180 ? 1 : f > 220 ? 0 : 0.5;
            double n = noise * (mix + 2 * scale * (1 - mix)), total = mix * both[b] + (1 - mix) * sum;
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
        // Ohne stabilen Pegel waere ein Balance-Tipp geraten.
        double balance = Math.abs(whole.level - again.level) > 1.5 ? 0
                : Spectrum.level(left, 500, 4000) - Spectrum.level(right, 500, 4000);
        return new Measurement(resp, conf, balance);
    }
}
