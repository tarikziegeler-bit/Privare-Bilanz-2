package de.autoklang.core;

/** Zielklang. Im Auto klingt ein voellig linearer Frequenzgang duenn, daher Bassanhebung und sanfter Hoehenabfall. */
public enum Target {
    BALANCED("Ausgewogen", 7, -3),
    BASS("Mehr Bass", 11, -3),
    NEUTRAL("Neutral", 3, -1.5),
    SPEECH("Sprache", 0, 0);

    public final String label;
    private final double bassDb, trebleDb;

    Target(String label, double bassDb, double trebleDb) {
        this.label = label;
        this.bassDb = bassDb;
        this.trebleDb = trebleDb;
    }

    public double at(double hz) {
        double bass = bassDb / (1 + Math.pow(hz / 110, 2));
        double oct = Math.max(0, Math.log(hz / 2000) / Math.log(2));
        double speech = this == SPEECH ? 3 * Math.exp(-Math.pow(Math.log(hz / 2500) / Math.log(2), 2) / 2) : 0;
        return bass + trebleDb * oct / 3 + speech;
    }
}
