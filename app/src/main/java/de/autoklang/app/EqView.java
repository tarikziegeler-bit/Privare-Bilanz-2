package de.autoklang.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Zeigt die empfohlene Stellung so, wie die Regler im Radio aussehen. */
final class EqView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private final int[] steps;
    private final String[] labels;
    private final int max;

    EqView(Context c, int[] steps, String[] labels, int max) {
        super(c);
        this.steps = steps;
        this.labels = labels;
        this.max = max;
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < steps.length; i++) s.append(labels[i]).append(' ').append(Ui.signed(steps[i])).append(". ");
        setContentDescription(s);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (230 * dp));
    }

    @Override protected void onDraw(Canvas c) {
        float col = (float) getWidth() / steps.length, top = 36 * dp, bottom = getHeight() - 32 * dp, mid = (top + bottom) / 2;
        float value = Math.min(22 * dp, col * 0.55f), label = Math.min(13 * dp, col * 0.32f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp);
        paint.setColor(Ui.LINE);
        c.drawLine(0, mid, getWidth(), mid, paint);
        for (int i = 0; i < steps.length; i++) {
            float x = col * (i + 0.5f), y = mid - (bottom - top) / 2 * steps[i] / max;
            paint.setStrokeWidth(Math.min(6 * dp, col / 5));
            paint.setColor(Ui.LINE);
            c.drawLine(x, top, x, bottom, paint);
            paint.setColor(Ui.ACCENT);
            c.drawLine(x, mid, x, y, paint);
            c.drawCircle(x, y, Math.min(10 * dp, col / 3), paint);
            paint.setTextSize(value);
            paint.setFakeBoldText(true);
            paint.setColor(steps[i] == 0 ? Ui.MUTED : Ui.TEXT);
            c.drawText(Ui.signed(steps[i]), x, 22 * dp, paint);
            paint.setTextSize(label);
            paint.setFakeBoldText(false);
            paint.setColor(Ui.MUTED);
            c.drawText(labels[i], x, getHeight() - 6 * dp, paint);
        }
    }
}
