package app.wattbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The Infinity 1000 itself, with energy running in from its two inputs and out to the two outlets placed below this view.
 * Pulses only move on lines that carry power. All sizes are in dp.
 */
final class StationView extends View {
    private static final float TILE = 86, BODY_TOP = 142, BODY_W = 216, BODY_H = 206, HEIGHT = 404;
    private static final int GLASS = 0xFF0D161B, GLASS_TEXT = 0xFFEAF3F8, LIQUID_TEXT = 0xFF10230A;
    private static final int LIQUID_TOP = 0xFFA6E85C, LIQUID_BOTTOM = 0xFF5DB02A, LOW_TOP = 0xFFFFA08F, LOW_BOTTOM = 0xFFE3604B;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path screen = new Path(), liquid = new Path(), segment = new Path();
    private final Path[] wires = {new Path(), new Path(), new Path(), new Path()}; // AC in, solar in, AC out, USB out
    private final PathMeasure measure = new PathMeasure();
    private final float d = getResources().getDisplayMetrics().density;
    private final Typeface bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private float level, phase;
    private int soc = -1;
    private String detail = "";
    private final int[] watts = new int[4];
    private boolean acOn, usbOn, known;
    private int in, out;
    private ValueAnimator fill, motion;

    StationView(Context c) { super(c); }

    void set(Station s, boolean acOn, boolean usbOn) {
        int now = s.hasBattery ? s.soc : -1;
        if (now != soc) {
            if (fill != null) fill.cancel();
            fill = ValueAnimator.ofFloat(level, Math.max(0, now) / 100f);
            fill.setDuration(900);
            fill.addUpdateListener(a -> { level = (float) a.getAnimatedValue(); invalidate(); });
            fill.start();
        }
        soc = now;
        known = s.hasSystem;
        detail = Status.battery(s);
        in = s.inWatts; out = s.outWatts;
        watts[0] = s.acInWatts; watts[1] = s.dcInWatts; watts[2] = s.load(Protocol.AC); watts[3] = s.load(Protocol.USB);
        this.acOn = acOn; this.usbOn = usbOn;
        setContentDescription((soc < 0 ? "" : "Battery " + soc + " percent. ") + detail + ". Charging with " + in + " watts: AC "
                + watts[0] + ", solar " + watts[1] + ". Using " + out + " watts.");
        move();
        invalidate();
    }

    /** The station on its own, for the home screen widget. soc -1 leaves it empty. */
    static Bitmap picture(Context c, int soc) {
        StationView v = new StationView(c);
        v.soc = soc;
        v.level = Math.max(0, soc) / 100f;
        float scale = Math.min(v.d, 2.5f), height = BODY_H + 9;
        Bitmap b = Bitmap.createBitmap(Math.round(BODY_W * scale), Math.round(height * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.scale(scale, scale);
        canvas.translate(0, 9 - BODY_TOP);
        v.body(canvas, BODY_W / 2);
        return b;
    }

    private void move() {
        boolean run = (in > 0 || out > 0) && isShown() && ValueAnimator.areAnimatorsEnabled();
        if (run == (motion != null)) return;
        if (!run) { motion.cancel(); motion = null; return; }
        motion = ValueAnimator.ofFloat(0, 1);
        motion.setDuration(2200);
        motion.setRepeatCount(ValueAnimator.INFINITE);
        motion.setInterpolator(new LinearInterpolator());
        motion.addUpdateListener(a -> { phase = (float) a.getAnimatedValue(); invalidate(); });
        motion.start();
    }

    @Override public void onVisibilityAggregated(boolean v) { super.onVisibilityAggregated(v); move(); }
    @Override protected void onDetachedFromWindow() { in = out = 0; move(); super.onDetachedFromWindow(); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Math.round(HEIGHT * d)); }

    @Override protected void onSizeChanged(int wpx, int h, int ow, int oh) {
        float w = wpx / d, mid = w / 2, bottom = BODY_TOP + BODY_H;
        for (int i = 0; i < 4; i++) {
            float side = i % 2 == 0 ? w / 4 - 3 : w * 3 / 4 + 3, port = mid + (i % 2 == 0 ? -22 : 22);
            wires[i].rewind();
            if (i < 2) { wires[i].moveTo(side, TILE); wires[i].cubicTo(side, TILE + 38, port, TILE + 14, port, BODY_TOP); }
            else { wires[i].moveTo(port, bottom); wires[i].cubicTo(port, bottom + 42, side, bottom + 16, side, HEIGHT); }
        }
    }

    private int color(int id) { return getContext().getColor(id); }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(d, d);
        float w = getWidth() / d;
        wire(c, 0, watts[0] > 0, R.color.charge);
        wire(c, 1, watts[1] > 0, R.color.charge);
        wire(c, 2, acOn, R.color.load);
        wire(c, 3, usbOn, R.color.load);
        tile(c, 0, (w - 12) / 2, "AC", Icons.Kind.PLUG, watts[0]);
        tile(c, (w + 12) / 2, w, "Solar", Icons.Kind.SUN, watts[1]);
        body(c, w / 2);
        total(c, 0, "Charging", in, R.color.charge, Paint.Align.LEFT);
        total(c, w, "Using", out, R.color.load, Paint.Align.RIGHT);
        c.restore();
    }

    private void wire(Canvas c, int i, boolean live, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(5);
        p.setColor(color(live ? color : R.color.well));
        p.setAlpha(live ? 90 : 255);
        c.drawPath(wires[i], p);
        p.setAlpha(255);
        if (!live || watts[i] <= 0) return;
        measure.setPath(wires[i], false);
        float len = measure.getLength(), pulse = 20;
        for (int k = 0; k < 2; k++) {
            float at = (phase + k / 2f) % 1 * (len + pulse) - pulse;
            segment.rewind();
            measure.getSegment(Math.max(0, at), Math.min(len, at + pulse), segment, true);
            c.drawPath(segment, p);
        }
    }

    private void tile(Canvas c, float left, float right, String name, Icons.Kind icon, int value) {
        boolean live = value > 0;
        p.setStyle(Paint.Style.FILL);
        p.setColor(color(R.color.surface));
        r.set(left, 0, right, TILE);
        c.drawRoundRect(r, 22, 22, p);
        p.setColor(color(live ? R.color.charge : R.color.well));
        c.drawCircle(left + 34, TILE / 2, 20, p);
        Icons.draw(c, icon, left + 23, TILE / 2 - 11, 22, color(live ? R.color.onAccent : R.color.muted));
        text(c, name, left + 64, 36, 15, medium, color(R.color.muted), Paint.Align.LEFT);
        text(c, known ? value + " W" : "–", left + 64, 65, 27, bold, color(R.color.ink), Paint.Align.LEFT);
    }

    private void total(Canvas c, float x, String name, int value, int color, Paint.Align align) {
        float y = BODY_TOP + BODY_H / 2;
        text(c, name, x, y - 6, 14, medium, color(R.color.ink), align);
        text(c, known ? String.valueOf(value) : "–", x, y + 25, 32, bold, color(color), align);
        text(c, "watts", x, y + 43, 14, medium, color(R.color.ink), align);
    }

    private void body(Canvas c, float mid) {
        float left = mid - BODY_W / 2, right = mid + BODY_W / 2, bottom = BODY_TOP + BODY_H;
        p.setStyle(Paint.Style.FILL);
        // Handle, then the shell
        p.setColor(0xFF8C9296);
        r.set(mid - 50, BODY_TOP - 9, mid + 50, BODY_TOP + 20);
        c.drawRoundRect(r, 12, 12, p);
        p.setShader(new LinearGradient(0, BODY_TOP, 0, bottom, 0xFF757C81, 0xFF353A3D, Shader.TileMode.CLAMP));
        r.set(left, BODY_TOP, right, bottom);
        c.drawRoundRect(r, 46, 46, p);
        p.setShader(null);

        r.set(left + 14, BODY_TOP + 14, right - 14, bottom - 32);
        screen.rewind();
        screen.addRoundRect(r, 32, 32, Path.Direction.CW);
        p.setColor(GLASS);
        c.drawPath(screen, p);
        label(c, mid, GLASS_TEXT);

        // Text over the liquid is redrawn dark, so it reads at any charge
        float surface = r.bottom - (r.height() + 5) * level, wave = level > 0 && level < 1 ? 4 : 0;
        liquid.rewind();
        liquid.moveTo(r.left, r.bottom);
        for (float x = r.left; x <= r.right; x += 4)
            liquid.lineTo(x, surface + wave * (float) Math.sin((x - r.left) / r.width() * 3 * Math.PI + phase * 2 * Math.PI));
        liquid.lineTo(r.right, r.bottom);
        liquid.close();
        boolean low = soc >= 0 && soc <= 15;
        c.save();
        c.clipPath(screen);
        c.clipPath(liquid);
        p.setShader(new LinearGradient(0, surface, 0, r.bottom, low ? LOW_TOP : LIQUID_TOP, low ? LOW_BOTTOM : LIQUID_BOTTOM, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        p.setShader(null);
        label(c, mid, LIQUID_TEXT);
        c.restore();

        // The four charge LEDs on the real unit
        int lit = soc <= 0 ? 0 : (soc + 24) / 25;
        for (int i = 0; i < 4; i++) {
            p.setColor(i < lit ? (low ? LOW_TOP : LIQUID_TOP) : 0xFF1E2326);
            float x = mid - 39 + i * 21;
            r.set(x, bottom - 20, x + 15, bottom - 14);
            c.drawRoundRect(r, 3, 3, p);
        }
    }

    private void label(Canvas c, float mid, int color) {
        String n = soc < 0 ? "–" : String.valueOf(soc);
        p.setTypeface(bold);
        p.setTextSize(78);
        float wide = p.measureText(n);
        p.setTextSize(30);
        float sign = soc < 0 ? 0 : p.measureText("%") + 3, start = mid - (wide + sign) / 2;
        text(c, n, start, BODY_TOP + 114, 78, bold, color, Paint.Align.LEFT);
        if (soc >= 0) text(c, "%", start + wide + 3, BODY_TOP + 114, 30, bold, color, Paint.Align.LEFT);
        text(c, detail, mid, BODY_TOP + 143, 15, medium, color, Paint.Align.CENTER);
    }

    private void text(Canvas c, String s, float x, float y, float size, Typeface face, int color, Paint.Align align) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(face); p.setTextSize(size); p.setColor(color); p.setTextAlign(align);
        c.drawText(s, x, y, p);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
