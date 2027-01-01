package de.autoklang.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import de.autoklang.core.TeslaEq;
import java.util.Locale;

/** Die fuenf Regler im Aussehen des Tesla-Bildschirms, auf Wunsch verschiebbar. */
final class TeslaEqView extends View {
    static final int CARD = 0xFFE6E4E7;
    private static final int INK = 0xFF17181A, SOFT = 0xFF5C5E62, TRACK = 0xFF9A9A9F;
    private static final String[] NAMES = {"BASS", "", "MITTEL", "", "HOCH"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private final double[] db;
    private final Runnable changed;
    private int dragged = -1;

    /** @param changed wird nach jedem Verschieben aufgerufen; null = nur Anzeige */
    TeslaEqView(Context c, double[] db, Runnable changed) {
        super(c);
        this.db = db;
        this.changed = changed;
        describe();
    }

    private void describe() {
        StringBuilder s = new StringBuilder("Regler von links nach rechts: ");
        for (int i = 0; i < db.length; i++) s.append(i == 0 ? "" : ", ").append(label(db[i]));
        setContentDescription(s.append(" dB"));
    }

    /** Schreibweise wie im Auto: -1.0, 3.0 */
    static String label(double v) { return String.format(Locale.US, "%.1f", v + 0.0); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (270 * dp));
    }

    private float column() { return (getWidth() - 26 * dp) / db.length; }
    private float top() { return 52 * dp; }
    private float bottom() { return getHeight() - 44 * dp; }
    private float y(double v) { return (float) ((top() + bottom()) / 2 - (bottom() - top()) / 2 * v / TeslaEq.MAX); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (changed == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int i = (int) (e.getX() / column());
                // Nur am Punkt greifen, sonst verstellt man beim Scrollen versehentlich Werte
                if (i < 0 || i >= db.length || Math.abs(e.getY() - y(db[i])) > 30 * dp) return false;
                dragged = i;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragged < 0) return false;
                double v = ((top() + bottom()) / 2 - e.getY()) / ((bottom() - top()) / 2) * TeslaEq.MAX;
                db[dragged] = Math.max(-TeslaEq.MAX, Math.min(TeslaEq.MAX, Math.round(v / TeslaEq.STEP) * TeslaEq.STEP));
                invalidate();
                return true;
            default:
                if (dragged >= 0) { dragged = -1; describe(); changed.run(); }
                return true;
        }
    }

    @Override protected void onDraw(Canvas c) {
        float col = column();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.5f * dp);
        paint.setColor(TRACK);
        for (int i = 0; i < db.length; i++) c.drawLine(col * (i + 0.5f), top(), col * (i + 0.5f), bottom(), paint);
        paint.setColor(SOFT);
        c.drawLine(col / 2, y(0), col * (db.length - 0.5f), y(0), paint);
        for (int i = 0; i < db.length; i++) {
            float x = col * (i + 0.5f);
            paint.setColor(INK);
            c.drawCircle(x, y(db[i]), (changed == null ? 7.5f : 10) * dp, paint);
            paint.setTextSize(20 * dp);
            paint.setFakeBoldText(true);
            c.drawText(label(db[i]), x, 28 * dp, paint);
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
