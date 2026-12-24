package de.autoklang.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import de.autoklang.core.Bands;
import de.autoklang.core.Measurement;
import de.autoklang.core.Target;

/** Frequenzgang: gemessen, erwartet und Ziel. */
final class CurveView extends View {
    private static final double LOW = 40, HIGH = 12500, RANGE = 18;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private final double[] measured, predicted, target = new double[Bands.COUNT];

    CurveView(Context c, Measurement m, double[] predicted, Target t) {
        super(c);
        for (int b = 0; b < target.length; b++) target[b] = t.at(Bands.CENTERS[b]);
        measured = aligned(m.response);
        this.predicted = aligned(predicted);
        setContentDescription("Diagramm: gemessener Klang, erwarteter Klang und Ziel von Bass bis Höhen");
    }

    /** Auf das Ziel schieben: die Gesamtlautstaerke ist fuer den Klang egal. */
    private double[] aligned(double[] r) {
        double d = 0;
        int n = 0;
        for (int b = 0; b < r.length; b++)
            if (Bands.CENTERS[b] > 100 && Bands.CENTERS[b] < 8000) { d += target[b] - r[b]; n++; }
        double[] out = r.clone();
        for (int b = 0; b < r.length; b++) out[b] += d / n;
        return out;
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (190 * dp));
    }

    private float x(double f) { return (float) (getWidth() * Math.log(f / LOW) / Math.log(HIGH / LOW)); }

    private float y(double db) {
        float h = getHeight() - 20 * dp;
        return (float) (h / 2 - Math.max(-RANGE, Math.min(RANGE, db - 1)) / RANGE * (h / 2 - 4 * dp));
    }

    @Override protected void onDraw(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(11 * dp);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeWidth(dp);
        paint.setPathEffect(null);
        String[] names = {"100 Hz", "1 kHz", "5 kHz"};
        double[] at = {100, 1000, 5000};
        for (int i = 0; i < at.length; i++) {
            paint.setColor(Ui.LINE);
            c.drawLine(x(at[i]), 0, x(at[i]), getHeight() - 18 * dp, paint);
            paint.setColor(Ui.MUTED);
            c.drawText(names[i], x(at[i]), getHeight() - 4 * dp, paint);
        }
        line(c, target, Ui.MUTED, 2, true);
        line(c, measured, Ui.WARN, 2, false);
        line(c, predicted, Ui.ACCENT, 3, false);
    }

    private void line(Canvas c, double[] v, int color, float width, boolean dashed) {
        Path p = new Path();
        boolean first = true;
        for (int b = 0; b < v.length; b++) {
            if (Bands.CENTERS[b] < LOW * 0.95 || Bands.CENTERS[b] > HIGH * 1.05) continue;
            if (first) p.moveTo(x(Bands.CENTERS[b]), y(v[b])); else p.lineTo(x(Bands.CENTERS[b]), y(v[b]));
            first = false;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width * dp);
        paint.setColor(color);
        paint.setPathEffect(dashed ? new DashPathEffect(new float[] {6 * dp, 5 * dp}, 0) : null);
        c.drawPath(p, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
