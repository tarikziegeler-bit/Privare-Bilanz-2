package de.autoklang.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import de.autoklang.core.EqProfile;
import java.util.Locale;

/** Die empfohlene Stellung im Aussehen des Tesla-Bildschirms, damit man sie nur noch abgleichen muss. */
final class TeslaEqView extends View {
    static final int CARD = 0xFFE6E4E7;
    private static final int INK = 0xFF17181A, SOFT = 0xFF5C5E62, TRACK = 0xFF9A9A9F;
    private static final String[] NAMES = {"BASS", "", "MITTEL", "", "HOCH"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private final int[] steps;
    private final int max;

    TeslaEqView(Context c, int[] steps, int max) {
        super(c);
        this.steps = steps;
        this.max = max;
        StringBuilder s = new StringBuilder("Regler von links nach rechts: ");
        for (int i = 0; i < steps.length; i++) s.append(i == 0 ? "" : ", ").append(label(steps[i]));
        setContentDescription(s.append(" dB"));
    }

    /** Schreibweise wie im Auto: -1.0, 3.0 */
    static String label(int step) {
        return String.format(Locale.US, "%.1f", step * EqProfile.TESLA_DB_PER_STEP);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (270 * dp));
    }

    @Override protected void onDraw(Canvas c) {
        float right = 26 * dp, col = (getWidth() - right) / steps.length;
        float top = 52 * dp, bottom = getHeight() - 44 * dp, mid = (top + bottom) / 2;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.5f * dp);
        paint.setColor(TRACK);
        for (int i = 0; i < steps.length; i++) c.drawLine(col * (i + 0.5f), top, col * (i + 0.5f), bottom, paint);
        paint.setColor(SOFT);
        c.drawLine(col / 2, mid, col * (steps.length - 0.5f), mid, paint);
        for (int i = 0; i < steps.length; i++) {
            float x = col * (i + 0.5f);
            paint.setColor(INK);
            c.drawCircle(x, mid - (bottom - top) / 2 * steps[i] / max, 7.5f * dp, paint);
            paint.setTextSize(20 * dp);
            paint.setFakeBoldText(true);
            c.drawText(label(steps[i]), x, 28 * dp, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(13 * dp);
            c.drawText(NAMES[i], x, getHeight() - 14 * dp, paint);
        }
        paint.setColor(SOFT);
        paint.setTextSize(12 * dp);
        paint.setTextAlign(Paint.Align.RIGHT);
        c.drawText("dB", getWidth(), 28 * dp, paint);
    }
}
