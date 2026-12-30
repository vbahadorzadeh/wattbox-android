package app.wattbox;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import java.util.HashMap;
import java.util.Map;

/** Home screen widget: the station with its watts, plus outlet switches when there is room for them. */
public class StationWidget extends AppWidgetProvider {
    private static final int WIDE_FROM_DP = 220;

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        if (!StationService.paused(c)) StationService.startIfWanted(c);
        for (int id : ids) m.updateAppWidget(id, views(c, m.getAppWidgetOptions(id)));
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        m.updateAppWidget(id, views(c, options));
    }

    private static RemoteViews views(Context c, Bundle options) {
        if (Build.VERSION.SDK_INT < 31)
            return views(c, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDE_FROM_DP) >= WIDE_FROM_DP);
        Map<SizeF, RemoteViews> sizes = new HashMap<>();
        sizes.put(new SizeF(100, 100), views(c, false));
        sizes.put(new SizeF(WIDE_FROM_DP, 100), views(c, true));
        return new RemoteViews(sizes);
    }

    private static RemoteViews views(Context c, boolean wide) {
        BleClient ble = BleClient.get(c);
        Station s = ble.station;
        boolean live = isLive(ble);
        RemoteViews v = new RemoteViews(c.getPackageName(), wide ? R.layout.widget_wide : R.layout.widget_small);
        v.setImageViewBitmap(R.id.picture, StationView.picture(c, live ? s.soc : -1));
        v.setContentDescription(R.id.picture, live ? "Battery " + s.soc + " percent" : "Power station");
        v.setTextViewText(R.id.detail, live ? Status.battery(s) : Status.connection(ble));
        v.setTextViewText(R.id.in, "In " + s.inWatts + " W");
        v.setTextViewText(R.id.out, "Out " + s.outWatts + " W");
        v.setViewVisibility(R.id.in, live ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.out, live ? View.VISIBLE : View.GONE);
        v.setOnClickPendingIntent(android.R.id.background,
                PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (wide) {
            v.setViewVisibility(R.id.outlets, live && s.hasSwitches ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.connect, ble.state == BleClient.State.IDLE ? View.VISIBLE : View.GONE);
            v.setOnClickPendingIntent(R.id.connect, StationService.allowed(c)
                    ? PendingIntent.getForegroundService(c, 101, new Intent(c, StationService.class), PendingIntent.FLAG_IMMUTABLE)
                    : PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
            StationService.outlet(c, v, R.id.ac, "AC", Protocol.AC);
            StationService.outlet(c, v, R.id.usb, "USB", Protocol.USB);
        }
        return v;
    }

    private static boolean isLive(BleClient b) { return b.state == BleClient.State.READY && b.station.hasBattery; }

    /** Redraws placed widgets as the station reports, at most every two seconds and only when something visible changed. */
    static final class Updater implements BleClient.Listener {
        private static final long MIN_GAP = 2000;
        private final Context c;
        private final Handler main = new Handler(Looper.getMainLooper());
        private String shown = "";
        private long shownAt;

        Updater(Context c) { this.c = c; }

        @Override public void onChanged() {
            BleClient ble = BleClient.get(c);
            if (StationService.key(ble).equals(shown)) return;
            // Nobody sees the widget with the screen off, and the next report follows within a second of turning it on
            if (ble.state == BleClient.State.READY && !c.getSystemService(PowerManager.class).isInteractive()) return;
            main.removeCallbacks(update);
            main.postDelayed(update, Math.max(0, shownAt + MIN_GAP - SystemClock.elapsedRealtime()));
        }

        private final Runnable update = this::update;

        private void update() {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            if (m == null) return; // some devices have no widgets
            shown = StationService.key(BleClient.get(c));
            shownAt = SystemClock.elapsedRealtime();
            for (int id : m.getAppWidgetIds(new ComponentName(c, StationWidget.class)))
                m.updateAppWidget(id, views(c, m.getAppWidgetOptions(id)));
        }
    }
}
