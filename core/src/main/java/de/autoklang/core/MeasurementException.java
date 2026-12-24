package de.autoklang.core;

/** Messung unbrauchbar. Lieber abbrechen als falsche Werte empfehlen. */
public final class MeasurementException extends Exception {
    public enum Reason { TOO_QUIET, CLIPPED, UNSTABLE, MIC_PROCESSED, NOISE_CHANGED }

    public final Reason reason;

    public MeasurementException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }
}
