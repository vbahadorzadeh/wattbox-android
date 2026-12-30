package app.wattbox;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Small helpers for building the screen in code. */
final class Ui {
    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable box(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(c.getColor(color)); d.setCornerRadius(dp(c, radius));
        return d;
    }

    static Drawable ripple(Context c, float radius) {
        GradientDrawable mask = box(c, R.color.ink, radius);
        return new RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.ink) & 0x33FFFFFF), null, mask);
    }

    static TextView text(Context c, String s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(size); t.setTextColor(c.getColor(color));
        return t;
    }

    static TextView medium(TextView t) { t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return t; }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams wide(Context c, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(c, top);
        return p;
    }

    static LinearLayout.LayoutParams share(Context c, float start) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMarginStart(dp(c, start));
        return p;
    }

    static Button button(Context c, String s, Runnable click) {
        Button b = new Button(c, null, 0);
        b.setText(s); b.setTextSize(16); b.setAllCaps(false); b.setGravity(Gravity.CENTER);
        medium(b).setTextColor(c.getColor(R.color.onAccent));
        b.setBackground(box(c, R.color.charge, 14)); b.setForeground(ripple(c, 14));
        b.setMinHeight(dp(c, 52)); b.setPadding(dp(c, 20), 0, dp(c, 20), 0);
        b.setClickable(true); b.setFocusable(true);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    /** A label with its current value on the right; tapping it opens the choice. */
    static final class ValueRow extends LinearLayout {
        final TextView value;
        ValueRow(Context c, String label, Runnable click) {
            super(c);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(c, 54));
            addView(text(c, label, 16, R.color.ink), share(c, 0));
            value = text(c, "", 16, R.color.muted);
            value.setGravity(Gravity.END);
            value.setMaxWidth(dp(c, 240));
            addView(value);
            if (click != null) { setForeground(ripple(c, 8)); setOnClickListener(v -> click.run()); }
        }
    }
}
