package app.wattbox;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.os.*;
import android.util.Log;
import android.widget.RemoteViews;

/** Keeps the Bluetooth connection alive while the app is closed and shows the station's status as a notification. */
public class StationService extends Service implements BleClient.Listener {
    private static final String CHANNEL = "status", SWITCH = "switch", STOP = "stop";
    private static final int ID = 1;
    private static final long MIN_GAP = 2000; // the station reports every second; Android limits notification updates

    private BleClient ble;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String shown = "";
    private long shownAt;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("station", MODE_PRIVATE); }
    static boolean wanted(Context c) { return prefs(c).getBoolean("stay", true); }

    static boolean allowed(Context c) {
        for (String p : required()) if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    static String[] required() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    /** Remembers that the user disconnected, so a widget refresh doesn't connect again. */
    static void setPaused(Context c, boolean paused) { prefs(c).edit().putBoolean("paused", paused).apply(); }
    static boolean paused(Context c) { return prefs(c).getBoolean("paused", false); }

    static void startIfWanted(Context c) {
        if (!wanted(c) || !allowed(c)) return;
        try { c.startForegroundService(new Intent(c, StationService.class)); }
        catch (IllegalStateException e) { Log.w("Wattbox", "background start refused", e); }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Power station status", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        ble = BleClient.get(this);
        ble.addListener(this);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (!allowed(this)) { stopSelf(); return START_NOT_STICKY; } // Android restarts the service after access is taken away
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(ID, n);
        String a = i == null ? null : i.getAction();
        setPaused(this, STOP.equals(a));
        if (STOP.equals(a)) {
            ble.stop();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        ble.start();
        if (SWITCH.equals(a)) ble.setSwitch(i.getIntExtra("id", 0), i.getBooleanExtra("on", false));
        return START_STICKY;
    }

    @Override public void onDestroy() {
        ble.removeListener(this);
        main.removeCallbacksAndMessages(null);
        getSystemService(NotificationManager.class).cancel(ID); // an update may have slipped in while stopping
        super.onDestroy();
    }

    @Override public void onChanged() {
        if (key(ble).equals(shown)) return;
        long wait = shownAt + MIN_GAP - SystemClock.elapsedRealtime();
        main.removeCallbacks(update);
        main.postDelayed(update, Math.max(0, wait));
    }

    private final Runnable update = () -> {
        if (!key(ble).equals(shown)) getSystemService(NotificationManager.class).notify(ID, build());
    };

    /** Everything visible in the notification, so it is only redrawn when something changed. */
    static String key(BleClient ble) {
        Station s = ble.station;
        return ble.state + "|" + s.hasSwitches + s.hasBattery + s.hasSystem + s.soc + "|" + s.inWatts + "|" + s.outWatts + "|" + s.minutesLeft
                + "|" + on(ble, Protocol.AC) + on(ble, Protocol.USB) + ble.station.load(Protocol.AC) + "|" + ble.station.load(Protocol.USB);
    }

    private static boolean on(BleClient ble, int id) { return ble.shown(Protocol.SET_SWITCH, id) == 1; }

    private Notification build() {
        shown = key(ble);
        shownAt = SystemClock.elapsedRealtime();
        Station s = ble.station;
        boolean live = ble.state == BleClient.State.READY && s.hasBattery;
        RemoteViews small = new RemoteViews(getPackageName(), R.layout.notification_small);
        RemoteViews big = new RemoteViews(getPackageName(), R.layout.notification_big);
        for (RemoteViews v : new RemoteViews[]{small, big}) {
            v.setTextViewText(R.id.soc, live ? s.soc + "%" : "–");
            v.setTextViewText(R.id.detail, live ? Status.battery(s) : Status.connection(ble));
            v.setTextViewText(R.id.in, live ? "In " + s.inWatts + " W" : "");
            v.setTextViewText(R.id.out, live ? "Out " + s.outWatts + " W" : "");
        }
        big.setProgressBar(R.id.level, 100, live ? s.soc : 0, false);
        big.setViewVisibility(R.id.outlets, live && s.hasSwitches ? android.view.View.VISIBLE : android.view.View.GONE);
        outlet(this, big, R.id.ac, "AC", Protocol.AC);
        outlet(this, big, R.id.usb, "USB", Protocol.USB);

        PendingIntent stop = PendingIntent.getForegroundService(this, 100,
                new Intent(this, StationService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(live ? number(s.soc) : Icon.createWithResource(this, R.drawable.ic_status))
                .setColor(getColor(R.color.charge))
                .setContentTitle(live ? "Power station " + s.soc + "%" : "Wattbox")
                .setContentText(live ? Status.battery(s) : Status.connection(ble))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small).setCustomBigContentView(big)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS).setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(null, "Disconnect", stop).build())
                .build();
    }

    /** Fills in one outlet button, for the notification and the widget. */
    static void outlet(Context c, RemoteViews v, int view, String name, int id) {
        BleClient ble = BleClient.get(c);
        boolean on = on(ble, id);
        int load = ble.station.load(id);
        v.setTextViewText(view, on ? name + "  " + load + " W" : name + " off");
        v.setInt(view, "setBackgroundResource", on ? R.drawable.outlet_on : R.drawable.outlet_off);
        int text = on ? R.color.onAccent : R.color.ink;
        if (Build.VERSION.SDK_INT >= 31) v.setColor(view, "setTextColor", text); // follows the theme by itself
        else v.setTextColor(view, c.getColor(text));
        v.setContentDescription(view, "Turn " + name + (on ? " off" : " on"));
        PendingIntent p;
        if (on && ble.station.inUse(id)) // cutting power to something in use is confirmed in the app
            p = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class).putExtra(MainActivity.CONFIRM_OFF, id),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        else p = PendingIntent.getForegroundService(c, id, new Intent(c, StationService.class).setAction(SWITCH)
                    .putExtra("id", id).putExtra("on", !on), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(view, p);
    }

    /** The charge drawn as a status bar icon. */
    private static Icon number(int soc) {
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        p.setTextSize(soc >= 100 ? 62 : 84);
        Paint.FontMetrics m = p.getFontMetrics();
        new Canvas(b).drawText(String.valueOf(soc), 48, 48 - (m.ascent + m.descent) / 2, p);
        return Icon.createWithBitmap(b);
    }
}
