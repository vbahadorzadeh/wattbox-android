package app.wattbox;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Line icons drawn on a 24 unit grid, so they match in weight everywhere. */
final class Icons {
    private Icons() {}
    enum Kind { PLUG, SUN, USB, BOLT, SLIDERS, POWER }

    static void draw(Canvas c, Kind k, float x, float y, float size, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        c.save();
        c.translate(x, y);
        c.scale(size / 24, size / 24);
        Path a = new Path();
        switch (k) {
            case PLUG:
                a.moveTo(9, 3); a.lineTo(9, 8); a.moveTo(15, 3); a.lineTo(15, 8);
                a.moveTo(6, 8); a.lineTo(18, 8); a.lineTo(18, 11); a.cubicTo(18, 19, 6, 19, 6, 11); a.close();
                a.moveTo(12, 17); a.lineTo(12, 21);
                break;
            case SUN:
                a.addCircle(12, 12, 4, Path.Direction.CW);
                for (int i = 0; i < 8; i++) {
                    double t = i * Math.PI / 4;
                    a.moveTo(12 + 7.2f * (float) Math.cos(t), 12 + 7.2f * (float) Math.sin(t));
                    a.lineTo(12 + 9.6f * (float) Math.cos(t), 12 + 9.6f * (float) Math.sin(t));
                }
                break;
            case USB:
                a.addRoundRect(new RectF(6, 9, 18, 21), 2.5f, 2.5f, Path.Direction.CW);
                a.addRect(8.5f, 3, 15.5f, 9, Path.Direction.CW);
                a.moveTo(11, 6); a.lineTo(11, 6.1f); a.moveTo(13.2f, 6); a.lineTo(13.2f, 6.1f);
                break;
            case BOLT:
                a.moveTo(13, 3); a.lineTo(6, 13.5f); a.lineTo(11.5f, 13.5f); a.lineTo(10.5f, 21); a.lineTo(18, 10); a.lineTo(12.3f, 10); a.close();
                break;
            case SLIDERS:
                a.moveTo(4, 8); a.lineTo(12, 8); a.moveTo(18, 8); a.lineTo(20, 8); a.addCircle(15, 8, 2.6f, Path.Direction.CW);
                a.moveTo(4, 16); a.lineTo(6, 16); a.moveTo(12, 16); a.lineTo(20, 16); a.addCircle(9, 16, 2.6f, Path.Direction.CW);
                break;
            case POWER:
                a.addArc(new RectF(4, 5, 20, 21), -55, 290);
                a.moveTo(12, 2.5f); a.lineTo(12, 11);
                break;
        }
        c.drawPath(a, p);
        c.restore();
    }

    static Drawable drawable(Context x, Kind k, int color) {
        int size = Ui.dp(x, 24);
        Drawable d = new Drawable() {
            @Override public void draw(Canvas c) { Icons.draw(c, k, getBounds().left, getBounds().top, getBounds().width(), color); }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(ColorFilter f) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
        d.setBounds(0, 0, size, size);
        return d;
    }
}
