package de.autoklang.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Kleine Bausteine fuer die Oberflaeche. */
final class Ui {
    static final int BG = 0xFF0F1318, CARD = 0xFF1A2027, LINE = 0xFF36404B, TEXT = 0xFFF2F5F7, MUTED = 0xFFA3AFBB,
            ACCENT = 0xFF4FD1B5, WARN = 0xFFFFB454;

    private final Context c;
    final float dp;

    Ui(Context c) {
        this.c = c;
        dp = c.getResources().getDisplayMetrics().density;
    }

    static String signed(int v) { return v > 0 ? "+" + v : v < 0 ? "−" + -v : "0"; }

    int px(float v) { return Math.round(v * dp); }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card(ViewGroup parent) {
        LinearLayout l = column();
        l.setPadding(px(16), px(12), px(16), px(12));
        l.setBackground(round(CARD, 16));
        add(parent, l, 12);
        return l;
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius * dp);
        return d;
    }

    TextView text(ViewGroup parent, CharSequence s, float size, int color, float top) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        add(parent, t, top);
        return t;
    }

    TextView title(ViewGroup parent, CharSequence s, float size, float top) {
        TextView t = text(parent, s, size, TEXT, top);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    Button button(ViewGroup parent, String s, boolean primary, Runnable action) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(primary ? 18 : 16);
        b.setTextColor(primary ? 0xFF06231D : TEXT);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(primary ? ACCENT : CARD, 28), null));
        b.setStateListAnimator(null);
        b.setMinHeight(px(56));
        b.setPadding(px(16), px(8), px(16), px(8));
        b.setOnClickListener(v -> action.run());
        add(parent, b, 12);
        return b;
    }

    /** Zeile "Bezeichnung ... Wert", optional antippbar. */
    TextView row(ViewGroup parent, String name, String value, Runnable action) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(px(action == null ? 36 : 52));
        TextView a = new TextView(c), b = new TextView(c);
        a.setText(name);
        a.setTextSize(16);
        a.setTextColor(action == null ? TEXT : MUTED);
        b.setText(value);
        b.setTextSize(action == null ? 20 : 16);
        b.setTextColor(action == null ? TEXT : ACCENT);
        b.setGravity(Gravity.END);
        r.addView(a, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = px(12);
        r.addView(b, p);
        if (action != null) {
            r.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, round(BG, 8)));
            r.setOnClickListener(v -> action.run());
        }
        add(parent, r, 0);
        return b;
    }

    void add(ViewGroup parent, View v, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = px(top);
        parent.addView(v, p);
    }
}
