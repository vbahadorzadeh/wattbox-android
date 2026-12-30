package app.wattbox;

import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** A tall rocker switch for one group of sockets, like the buttons on the station's front panel. */
final class OutletSwitch extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final String name;
    private final int limit;
    private final Icons.Kind icon;
    private int load;
    private boolean on, pending;
    private String watts = "";

    /** limit is the most this output can supply, drawn as a bar; 0 leaves the bar out. */
    OutletSwitch(Context c, String name, Icons.Kind icon, int limit) {
        super(c);
        this.name = name; this.icon = icon; this.limit = limit;
        setClickable(true); setFocusable(true);
        setForeground(Ui.ripple(c, 26));
    }

    void set(boolean on, boolean pending, int w) {
        this.on = on; this.pending = pending; load = on ? w : 0; watts = on ? w + " W" : "Off";
        setContentDescription(name + " output, " + (on ? "on, " + w + " watts" : "off"));
        invalidate();
    }

    boolean isOn() { return on; }

    @Override public boolean performClick() {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        return super.performClick();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName("android.widget.Switch");
        i.setCheckable(true); i.setChecked(on);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 138));
    }

    @Override protected void onDraw(Canvas c) {
        Context x = getContext();
        float w = getWidth(), h = getHeight(), rad = Ui.dp(x, 26), pad = Ui.dp(x, 16);
        p.setStyle(Paint.Style.FILL);
        p.setColor(x.getColor(on ? R.color.load : R.color.surface));
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, p);
        int fg = x.getColor(on ? R.color.onAccent : R.color.ink);
        p.setColor(fg);
        p.setAlpha(isEnabled() ? 255 : 110);
        float ring = Ui.dp(x, 21), cx = w - pad - ring, cy = pad + ring;
        p.setColor(x.getColor(on ? R.color.onAccent : R.color.well));
        c.drawCircle(cx, cy, ring, p);
        int mark = x.getColor(on ? R.color.load : R.color.ink);
        if (pending) {
            p.setColor(mark); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(x, 2.5f)); p.setStrokeCap(Paint.Cap.ROUND);
            r.set(cx - ring / 2, cy - ring / 2, cx + ring / 2, cy + ring / 2);
            c.drawArc(r, -90, 110, false, p);
            p.setStyle(Paint.Style.FILL);
        } else Icons.draw(c, Icons.Kind.POWER, cx - Ui.dp(x, 11), cy - Ui.dp(x, 12), Ui.dp(x, 22), mark);
        Icons.draw(c, icon, pad, pad + Ui.dp(x, 6), Ui.dp(x, 28), fg);
        p.setColor(fg);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(Ui.dp(x, 16));
        c.drawText(name, pad, h - Ui.dp(x, 60), p);
        p.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        p.setTextSize(Ui.dp(x, 28));
        boolean bar = on && limit > 0;
        c.drawText(watts, pad, h - pad - (bar ? Ui.dp(x, 12) : 0), p);
        if (!bar) return;
        float t = Ui.dp(x, 5), y = h - pad;
        p.setAlpha(60);
        r.set(pad, y - t, w - pad, y);
        c.drawRoundRect(r, t / 2, t / 2, p);
        p.setAlpha(255);
        r.right = pad + (w - 2 * pad) * Math.min(1f, load / (float) limit);
        c.drawRoundRect(r, t / 2, t / 2, p);
    }
}
