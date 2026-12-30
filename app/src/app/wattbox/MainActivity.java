package app.wattbox;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity implements BleClient.Listener {
    static final String CONFIRM_OFF = "confirm_off";
    private static final int DEFAULT_MAX_CHARGE = 350, MIN_CHARGE = 50; // 350 W is the original app's limit for this model

    private static final int[] OFF_MINUTES = {5, 10, 20, 30, 60, 120, 300, 600, 1200, 1440, 2880, 7200, 14400, 0};

    private BleClient ble;
    private final Handler clock = new Handler(Looper.getMainLooper());

    private TextView title, status, emptyTitle, emptyText, chargeValue;
    private Button emptyAction;
    private View live, empty, connected, powerPage, settingsPage, dot;
    private TextView powerTab, settingsTab;
    private Switch stay;
    private Button link;
    private Ui.ValueRow background, notices;
    private boolean settings;
    private StationView battery;
    private OutletSwitch ac, usb;
    private SeekBar charge;
    private boolean dragging;
    private final Map<Integer, Ui.ValueRow> timers = new LinkedHashMap<>();
    private final Map<Integer, Switch> toggles = new LinkedHashMap<>();
    private Ui.ValueRow wifiRow, temperature, model, serial, firmware;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ble = BleClient.get(this);
        settings = b != null && b.getBoolean("settings");
        setContentView(build());
        confirmFromNotification(getIntent());
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putBoolean("settings", settings); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); confirmFromNotification(i); }

    private void confirmFromNotification(Intent i) {
        int id = i.getIntExtra(CONFIRM_OFF, 0);
        i.removeExtra(CONFIRM_OFF);
        if (id != 0 && ble.shown(Protocol.SET_SWITCH, id) == 1) turnOff(id);
    }

    @Override protected void onStart() {
        super.onStart();
        ble.addListener(this);
        connect();
        clock.post(tick);
    }

    @Override protected void onStop() {
        super.onStop();
        ble.removeListener(this);
        clock.removeCallbacksAndMessages(null);
        if (!StationService.wanted(this)) ble.stop();
    }

    private void connect() {
        if (!hasPermission()) { render(); return; }
        ble.start();
        StationService.startIfWanted(this);
        if (StationService.wanted(this) && !canNotify() && !StationService.prefs(this).getBoolean("asked", false)) {
            StationService.prefs(this).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    private boolean canNotify() { return getSystemService(android.app.NotificationManager.class).areNotificationsEnabled(); }

    private void allowNotifications() {
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void disconnect() {
        stopService(new Intent(this, StationService.class));
        ble.stop();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() { render(); clock.postDelayed(this, 5000); }
    };

    // ---- Permission

    /** Bluetooth is required; notifications are asked for at the same time but the app works without them. */
    private static String[] required() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private void askPermissions() {
        List<String> all = new ArrayList<>(Arrays.asList(required()));
        if (Build.VERSION.SDK_INT >= 33) all.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(all.toArray(new String[0]), 1);
    }

    private boolean hasPermission() {
        for (String p : required()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == 2) { StationService.startIfWanted(this); render(); return; }
        if (hasPermission()) { connect(); return; }
        for (String x : required()) if (!shouldShowRequestPermissionRationale(x)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            return;
        }
    }

    // ---- Layout

    private View build() {
        FrameLayout pages = new FrameLayout(this);
        pages.addView(powerPage = page(buildPower()));
        pages.addView(settingsPage = page(buildSettings()));

        LinearLayout tabs = Ui.row(this);
        tabs.setBackgroundColor(getColor(R.color.surface));
        tabs.addView(powerTab = tab("Power", false), Ui.share(this, 0));
        tabs.addView(settingsTab = tab("Settings", true), Ui.share(this, 0));

        LinearLayout root = Ui.column(this);
        root.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{getColor(R.color.sky), getColor(R.color.ground), getColor(R.color.ground)}));
        root.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        return root;
    }

    private View page(View content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        int side = Ui.dp(this, 20);
        content.setPadding(side, Ui.dp(this, 14), side, Ui.dp(this, 24));
        scroll.addView(content);
        return scroll;
    }

    private TextView tab(String name, boolean opensSettings) {
        TextView t = Ui.medium(Ui.text(this, name, 16, R.color.muted));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(Ui.dp(this, 64));
        t.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 7));
        t.setTextSize(14);
        t.setForeground(Ui.ripple(this, 0));
        t.setOnClickListener(v -> { settings = opensSettings; render(); });
        return t;
    }

    private void paintTab(TextView t, Icons.Kind icon, boolean selected) {
        int color = getColor(selected ? R.color.charge : R.color.muted);
        t.setTextColor(color);
        t.setSelected(selected);
        t.setCompoundDrawables(null, Icons.drawable(this, icon, color), null, null);
    }

    private View buildPower() {
        LinearLayout page = Ui.column(this);
        title = Ui.medium(Ui.text(this, "Infinity 1000", 22, R.color.ink));
        status = Ui.text(this, "", 15, R.color.ink);
        dot = new View(this);
        LinearLayout line = Ui.row(this);
        LinearLayout.LayoutParams d = new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9));
        d.setMarginEnd(Ui.dp(this, 8));
        line.addView(dot, d);
        line.addView(status);
        page.addView(title);
        page.addView(line, Ui.wide(this, 2));
        page.addView(empty = buildEmpty(), Ui.wide(this, 72));
        page.addView(live = buildLive(), Ui.wide(this, 16));
        return page;
    }

    private View buildEmpty() {
        LinearLayout l = Ui.column(this);
        emptyTitle = Ui.medium(Ui.text(this, "", 24, R.color.ink));
        emptyText = Ui.text(this, "", 16, R.color.muted);
        emptyText.setLineSpacing(0, 1.25f);
        emptyAction = Ui.button(this, "", () -> {});
        l.addView(emptyTitle);
        l.addView(emptyText, Ui.wide(this, 8));
        l.addView(emptyAction, Ui.wide(this, 24));
        return l;
    }

    private View buildLive() {
        LinearLayout l = Ui.column(this);
        l.addView(battery = new StationView(this));
        LinearLayout outlets = Ui.row(this);
        outlets.addView(ac = outlet("AC", Icons.Kind.PLUG, Protocol.AC, Station.AC_LIMIT_WATTS), Ui.share(this, 0));
        outlets.addView(usb = outlet("USB-A and USB-C", Icons.Kind.USB, Protocol.USB, 0), Ui.share(this, 12));
        l.addView(outlets, Ui.wide(this, 0));
        return l;
    }

    private View buildSettings() {
        LinearLayout l = Ui.column(this);
        l.addView(Ui.medium(Ui.text(this, "Settings", 22, R.color.ink)));

        LinearLayout g = group(l, "Connection");
        stay = new Switch(this);
        style(stay, "Stay connected");
        stay.setChecked(StationService.wanted(this));
        stay.setOnClickListener(v -> {
            StationService.prefs(this).edit().putBoolean("stay", stay.isChecked()).apply();
            if (stay.isChecked()) connect(); else stopService(new Intent(this, StationService.class));
        });
        g.addView(stay);
        TextView about = Ui.text(this, "Reconnects by itself and shows live status in your notifications, even when the app is closed.", 14, R.color.muted);
        about.setPadding(0, 0, 0, Ui.dp(this, 10));
        g.addView(about);
        g.addView(notices = new Ui.ValueRow(this, "Status notification", this::allowNotifications));
        g.addView(background = new Ui.ValueRow(this, "Battery saver", this::allowBackground));
        link = Ui.button(this, "", () -> { if (ble.state == BleClient.State.IDLE) connect(); else disconnect(); });
        link.setBackground(Ui.box(this, R.color.well, 14));
        link.setTextColor(getColor(R.color.ink));
        LinearLayout.LayoutParams lp = Ui.wide(this, 6);
        lp.bottomMargin = Ui.dp(this, 14);
        g.addView(link, lp);

        LinearLayout c = Ui.column(this);
        connected = c;
        l.addView(c);

        g = group(c, "Charging");
        chargeValue = Ui.text(this, "", 16, R.color.muted);
        g.addView(labelled("Maximum charging power", chargeValue), Ui.wide(this, 14));
        g.addView(charge = slider(MIN_CHARGE, DEFAULT_MAX_CHARGE, 10, chargeValue, " W", v -> ble.setChargeWatts(v)));

        g = group(c, "Extra settings");
        TextView note = Ui.text(this, "The original app hides these for this model. The station accepts them, but some may do nothing.", 14, R.color.muted);
        note.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        g.addView(note);
        g.addView(timer("AC off after", Protocol.TIMER_AC, OFF_MINUTES));
        g.addView(timer("USB off after", Protocol.TIMER_USB, OFF_MINUTES));
        g.addView(timer("Station off after", Protocol.TIMER_STANDBY, OFF_MINUTES));
        g.addView(toggle("Silent mode", Protocol.SILENT));
        g.addView(toggle("Button sounds", Protocol.KEY_SOUND));
        g.addView(toggle("AC constant power", Protocol.CONSTANT_POWER));
        g.addView(toggle("WiFi", Protocol.WIFI));
        g.addView(wifiRow = new Ui.ValueRow(this, "WiFi network", this::editWifi));

        g = group(c, "About");
        g.addView(temperature = new Ui.ValueRow(this, "Battery temperature", null));
        g.addView(model = new Ui.ValueRow(this, "Model", null));
        g.addView(serial = new Ui.ValueRow(this, "Serial", null));
        serial.value.setTextSize(14);
        g.addView(firmware = new Ui.ValueRow(this, "Firmware", this::showFirmware));
        g = group(l, "Troubleshooting");
        g.addView(new Ui.ValueRow(this, "Connection log", this::showLog));
        return l;
    }

    private LinearLayout group(LinearLayout into, String name) {
        into.addView(heading(name), Ui.wide(this, 24));
        LinearLayout g = Ui.column(this);
        g.setBackground(Ui.box(this, R.color.surface, 20));
        g.setPadding(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), Ui.dp(this, 4));
        into.addView(g, Ui.wide(this, 10));
        return g;
    }

    /** Asks Android not to suspend the connection to save power. */
    private void allowBackground() {
        if (getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
            onNotice("Android already lets this app run in the background");
            return;
        }
        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
    }

    private TextView heading(String s) {
        TextView t = Ui.medium(Ui.text(this, s, 18, R.color.ink));
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        return t;
    }

    private View labelled(String s, TextView value) {
        LinearLayout r = Ui.row(this);
        r.addView(Ui.text(this, s, 16, R.color.ink), Ui.share(this, 0));
        r.addView(value);
        return r;
    }

    private OutletSwitch outlet(String name, Icons.Kind icon, int id, int limit) {
        OutletSwitch o = new OutletSwitch(this, name, icon, limit);
        o.setOnClickListener(v -> { if (o.isOn()) turnOff(id); else ble.setSwitch(id, true); });
        return o;
    }

    private void turnOff(int id) {
        int load = ble.station.load(id);
        String name = id == Protocol.AC ? "AC" : "USB";
        if (load == 0) { ble.setSwitch(id, false); return; }
        new AlertDialog.Builder(this).setTitle("Turn off " + name + "?")
                .setMessage("Something is using " + load + " W from this output and will lose power.")
                .setPositiveButton("Turn off", (d, w) -> ble.setSwitch(id, false))
                .setNegativeButton("Keep on", null).show();
    }

    private interface Pick { void set(int v); }

    private SeekBar slider(int min, int max, int step, TextView label, String unit, Pick done) {
        SeekBar s = new SeekBar(this);
        s.setMin(min); s.setMax(max);
        s.setPadding(Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(getColor(R.color.muted)));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private int value(SeekBar b) { return Math.max(min, Math.min(b.getMax(), Math.round(b.getProgress() / (float) step) * step)); }
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                label.setText(value(b) + unit);
                if (!dragging) done.set(value(b)); // keyboard and screen-reader steps
            }
            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { dragging = false; done.set(value(b)); }
        });
        return s;
    }

    private View toggle(String name, int id) {
        Switch s = new Switch(this);
        style(s, name);
        s.setOnClickListener(v -> ble.setSwitch(id, s.isChecked()));
        toggles.put(id, s);
        return s;
    }

    private void style(Switch s, String name) {
        s.setText(name); s.setTextSize(16); s.setTextColor(getColor(R.color.ink));
        s.setMinHeight(Ui.dp(this, 54));
    }

    private View timer(String name, int id, int[] choices) {
        Ui.ValueRow r = new Ui.ValueRow(this, name, () -> {
            String[] labels = new String[choices.length];
            int now = ble.shown(Protocol.SET_TIMER, id), at = -1;
            for (int i = 0; i < choices.length; i++) {
                labels[i] = duration(choices[i]);
                if (choices[i] == now) at = i;
            }
            new AlertDialog.Builder(this).setTitle(name)
                    .setSingleChoiceItems(labels, at, (d, i) -> { ble.setTimer(id, choices[i]); d.dismiss(); })
                    .setNegativeButton("Cancel", null).show();
        });
        timers.put(id, r);
        return r;
    }

    private static String duration(int v) {
        if (v == 0) return "Never";
        if (v % 1440 == 0) return v / 1440 + (v == 1440 ? " day" : " days");
        return Status.hoursMinutes(v);
    }

    // ---- Dialogs

    private void editWifi() {
        LinearLayout l = Ui.column(this);
        int p = Ui.dp(this, 22);
        l.setPadding(p, Ui.dp(this, 8), p, 0);
        TextView about = Ui.text(this, "WiFi links the station to Growatt's cloud. This app doesn't need it. Use a 2.4 GHz network.", 15, R.color.muted);
        EditText name = new EditText(this), pass = new EditText(this);
        name.setHint("Network name"); name.setSingleLine();
        if (ble.station.wifiName != null) name.setText(ble.station.wifiName);
        pass.setHint("Password"); pass.setSingleLine();
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(about); l.addView(name, Ui.wide(this, 8)); l.addView(pass, Ui.wide(this, 4));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("WiFi network").setView(l)
                .setPositiveButton("Save network", null).setNegativeButton("Cancel", null);
        if (ble.station.wifiName != null && !ble.station.wifiName.isEmpty())
            b.setNeutralButton("Forget network", (d, w) -> ble.forgetWifi());
        AlertDialog d = b.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = name.getText().toString(), s = pass.getText().toString();
            if (n.isEmpty()) { name.setError("Enter the network name"); return; }
            if (n.contains("|")) { name.setError("The station can't use names containing |"); return; }
            if (s.contains("|")) { pass.setError("The station can't use passwords containing |"); return; }
            ble.joinWifi(n, s);
            onNotice("Network sent. The station is restarting its WiFi.");
            d.dismiss();
        });
    }

    private void showFirmware() {
        Station s = ble.station;
        new AlertDialog.Builder(this).setTitle("Firmware").setMessage(
                "Main control: " + orDash(s.mainVersion) + "\nInverter AC: " + orDash(s.inverterAcVersion)
                + "\nInverter DC: " + orDash(s.inverterDcVersion) + "\nBattery: " + orDash(s.bmsVersion)
                + "\nBluetooth and WiFi: " + orDash(s.gatewayVersion)
                + "\n\nThis app can't update firmware. Use the MyEnergy app for that.").setPositiveButton("Close", null).show();
    }

    private void showLog() {
        TextView t = Ui.text(this, ble.logText(), 12, R.color.ink);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        int p = Ui.dp(this, 20);
        t.setPadding(p, p, p, p);
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setTitle("Connection log").setView(s)
                .setPositiveButton("Close", null)
                .setNeutralButton("Copy log", (d, w) -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("Wattbox log", ble.logText()))).show();
    }

    private static String orDash(String s) { return s == null || s.isEmpty() ? "–" : s; }

    // ---- Showing state

    @Override public void onNotice(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
    @Override public void onChanged() { render(); }

    private void showEmpty(String t, String body, String action, Runnable run) {
        emptyTitle.setText(t); emptyText.setText(body);
        emptyAction.setVisibility(action == null ? View.GONE : View.VISIBLE);
        if (action != null) { emptyAction.setText(action); emptyAction.setOnClickListener(v -> run.run()); }
    }

    private void render() {
        if (live == null) return;
        Station s = ble.station;
        boolean ready = ble.state == BleClient.State.READY;
        powerPage.setVisibility(settings ? View.GONE : View.VISIBLE);
        settingsPage.setVisibility(settings ? View.VISIBLE : View.GONE);
        paintTab(powerTab, Icons.Kind.BOLT, !settings);
        paintTab(settingsTab, Icons.Kind.SLIDERS, settings);
        live.setVisibility(ready ? View.VISIBLE : View.GONE);
        connected.setVisibility(ready ? View.VISIBLE : View.GONE);
        empty.setVisibility(ready ? View.GONE : View.VISIBLE);
        title.setText(ready ? ble.deviceName : "Infinity 1000");
        status.setText(Status.connection(ble));
        dot.setBackground(Ui.box(this, ready ? R.color.charge : R.color.muted, 5));
        link.setText(ble.state == BleClient.State.IDLE ? "Connect" : "Disconnect");
        notices.value.setText(canNotify() ? "On" : "Off, tap to allow");
        background.value.setText(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                ? "Not restricted" : "May interrupt, tap to fix");
        if (!ready) {
            if (!hasPermission())
                showEmpty("Allow Bluetooth access", "The app talks to your power station over Bluetooth. It has no internet access.",
                        "Allow Bluetooth", this::askPermissions);
            else if (ble.state == BleClient.State.IDLE)
                showEmpty("Disconnected", "Connect to see and control your power station.", "Connect", this::connect);
            else if (ble.state == BleClient.State.WAITING)
                showEmpty("Power station out of reach", "It may be switched off or too far away. The app reconnects as soon as it's back.",
                        "Search for another station", ble::searchAgain);
            else if (ble.state == BleClient.State.BLUETOOTH_OFF)
                showEmpty("Bluetooth is off", "Turn it on to reach your power station.", "Turn on Bluetooth",
                        () -> startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)));
            else if (ble.state == BleClient.State.NOT_FOUND)
                showEmpty("Power station not found", "Check that it's switched on and within a few metres. If another phone is connected to it, disconnect that phone first.",
                        "Search again", ble::start);
            else if (ble.state == BleClient.State.CONNECTING)
                showEmpty("Connecting", "This takes a few seconds.", null, null);
            else showEmpty("Looking for your power station", "Keep the phone within a few metres of it.", null, null);
            return;
        }

        battery.set(s, ble.shown(Protocol.SET_SWITCH, Protocol.AC) == 1, ble.shown(Protocol.SET_SWITCH, Protocol.USB) == 1);
        outlet(ac, Protocol.AC, s.load(Protocol.AC));
        outlet(usb, Protocol.USB, s.load(Protocol.USB));

        charge.setEnabled(s.hasLevels);
        if (s.hasLevels && !dragging) {
            int w = ble.shown(Protocol.SET_POWER, Protocol.CHARGE_WATTS);
            charge.setMax(Math.max(DEFAULT_MAX_CHARGE, s.chargeWatts));
            charge.setProgress(w); chargeValue.setText(w + " W");
        }
        for (Map.Entry<Integer, Ui.ValueRow> e : timers.entrySet()) {
            e.getValue().value.setText(s.hasSystem ? duration(ble.shown(Protocol.SET_TIMER, e.getKey())) : "–");
            e.getValue().setEnabled(s.hasSystem);
        }
        for (Map.Entry<Integer, Switch> e : toggles.entrySet()) {
            e.getValue().setEnabled(s.hasSwitches && !ble.isPending(Protocol.SET_SWITCH, e.getKey()));
            e.getValue().setChecked(ble.shown(Protocol.SET_SWITCH, e.getKey()) == 1);
        }
        wifiRow.value.setText(s.wifiName == null ? "–" : s.wifiName.isEmpty() ? "Not set" : s.wifiName);
        temperature.value.setText(Double.isNaN(s.temperature) ? "–" : String.format(Locale.getDefault(), "%.1f °C", s.temperature));
        model.value.setText(orDash(s.model));
        serial.value.setText(orDash(s.serial));
        firmware.value.setText(orDash(s.inverterAcVersion));
    }

    private void outlet(OutletSwitch o, int id, int watts) {
        o.setEnabled(ble.station.hasSwitches);
        o.set(ble.shown(Protocol.SET_SWITCH, id) == 1, ble.isPending(Protocol.SET_SWITCH, id), watts);
    }
}
