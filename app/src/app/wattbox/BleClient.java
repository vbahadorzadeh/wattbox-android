package app.wattbox;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.*;

/** Finds the station, keeps one GATT connection to it and serialises writes. Everything here runs on the main thread. */
@SuppressLint("MissingPermission") // MainActivity starts this only once the permissions are granted
final class BleClient {
    enum State { IDLE, SCANNING, CONNECTING, WAITING, READY, BLUETOOTH_OFF, NOT_FOUND }
    interface Listener { void onChanged(); default void onNotice(String message) {} }

    private static BleClient instance;
    /** One client per process, shared by the screen and the background service. */
    static BleClient get(Context c) {
        if (instance == null) instance = new BleClient(c);
        return instance;
    }

    private static final String TAG = "Wattbox";
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final long SCAN_MS = 15000, CONNECT_MS = 20000, WRITE_MS = 4000, CONFIRM_MS = 5000, STALE_MS = 20000;

    private final Context ctx;
    private final SharedPreferences prefs;
    private final BluetoothManager manager;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<byte[]> writes = new ArrayDeque<>();
    private final Deque<String> log = new ArrayDeque<>();
    private final Map<Integer, Integer> pending = new HashMap<>();
    private final Protocol.Decoder decoder = new Protocol.Decoder();

    private final Set<Listener> listeners = new LinkedHashSet<>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic channel;
    private boolean writing, scanning, running, discovering;
    private int misses, writeTries;
    private long lastData;

    State state = State.IDLE;
    Station station = new Station();
    String deviceName = "";

    private BleClient(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("station", Context.MODE_PRIVATE);
        manager = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
    }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    void start() {
        if (running && state != State.NOT_FOUND) return;
        if (!running) ctx.registerReceiver(adapterSwitched, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
        running = true;
        misses = 0;
        find();
        main.removeCallbacks(watchdog);
        main.postDelayed(watchdog, 5000);
    }

    void stop() {
        if (!running) return;
        running = false;
        ctx.unregisterReceiver(adapterSwitched);
        main.removeCallbacksAndMessages(null);
        stopScan();
        closeGatt();
        set(State.IDLE);
    }

    /** Drops the remembered station and looks for any station nearby. */
    void searchAgain() {
        prefs.edit().remove("address").apply();
        stop();
        start();
    }

    private final BroadcastReceiver adapterSwitched = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int now = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (now != BluetoothAdapter.STATE_ON && now != BluetoothAdapter.STATE_OFF) return;
            main.removeCallbacks(retry);
            scanning = false;
            closeGatt();
            misses = 0;
            find();
        }
    };

    /** The station reports every second, so silence means the link is dead even if Android still calls it connected. */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (isStale()) lost("station stopped responding");
            main.postDelayed(this, 5000);
        }
    };

    boolean isStale() { return state == State.READY && SystemClock.elapsedRealtime() - lastData > STALE_MS; }

    // ---- Finding and connecting

    private static boolean isStation(String name) {
        return name != null && (name.startsWith("YIchu") || name.startsWith("eCandle"));
    }

    private void find() {
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) { set(State.BLUETOOTH_OFF); return; }
        // A station another app holds stops advertising, but Android lets apps share the connection.
        for (BluetoothDevice d : manager.getConnectedDevices(BluetoothProfile.GATT))
            if (isStation(d.getName())) { connect(d, false); return; }
        String saved = prefs.getString("address", null);
        // After two quick failures, let Android wait in the background and connect once the station is back.
        if (saved != null) { connect(adapter.getRemoteDevice(saved), misses >= 2); return; }
        scan(adapter);
    }

    private void scan(BluetoothAdapter adapter) {
        BluetoothLeScanner s = adapter.getBluetoothLeScanner();
        if (s == null) { set(State.BLUETOOTH_OFF); return; }
        set(State.SCANNING);
        scanning = true;
        s.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
        main.postDelayed(scanTimeout, SCAN_MS);
    }

    private final Runnable scanTimeout = () -> { stopScan(); set(State.NOT_FOUND); };

    private void stopScan() {
        main.removeCallbacks(scanTimeout);
        if (!scanning) return;
        scanning = false;
        BluetoothLeScanner s = manager.getAdapter().getBluetoothLeScanner();
        if (s != null) s.stopScan(scanCallback);
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            String name = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
            if (!scanning || !isStation(name != null ? name : r.getDevice().getName())) return;
            stopScan();
            connect(r.getDevice(), false);
        }
        @Override public void onScanFailed(int code) { note("scan failed " + code); stopScan(); set(State.NOT_FOUND); }
    };

    private void connect(BluetoothDevice d, boolean wait) {
        closeGatt();
        station = new Station();
        String n = d.getName();
        deviceName = n != null && n.length() > 4 ? "Infinity 1000 " + n.substring(n.length() - 4) : "Infinity 1000";
        set(wait ? State.WAITING : State.CONNECTING);
        note(wait ? "waiting for the station" : "connecting");
        gatt = d.connectGatt(ctx, wait, callback, BluetoothDevice.TRANSPORT_LE);
        if (!wait) main.postDelayed(connectTimeout, CONNECT_MS);
    }

    private final Runnable connectTimeout = () -> lost("connection timed out");

    private void lost(String why) {
        note(why);
        closeGatt();
        if (running) {
            misses++;
            set(misses >= 2 ? State.WAITING : State.CONNECTING);
            main.removeCallbacks(retry);
            main.postDelayed(retry, 1500);
        }
    }

    private final Runnable retry = this::find;

    private void closeGatt() {
        main.removeCallbacks(connectTimeout);
        main.removeCallbacks(writeTimeout);
        writes.clear(); pending.clear(); decoder.reset();
        writing = false; discovering = false; channel = null;
        if (gatt != null) { gatt.disconnect(); gatt.close(); gatt = null; }
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        /** Hops to the main thread and drops events from a connection that has since been replaced. */
        private void on(BluetoothGatt g, Runnable r) { main.post(() -> { if (g == gatt) r.run(); }); }

        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int s) {
            on(g, () -> {
                if (s == BluetoothProfile.STATE_CONNECTED) {
                    main.removeCallbacks(connectTimeout);
                    main.postDelayed(connectTimeout, CONNECT_MS); // setup has to finish too
                    if (!g.requestMtu(512)) { discovering = true; g.discoverServices(); } }
                else if (s == BluetoothProfile.STATE_DISCONNECTED) lost("disconnected, status " + status);
            });
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            on(g, () -> { note("mtu " + mtu); if (!discovering) { discovering = true; g.discoverServices(); } });
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            on(g, () -> {
                int need = BluetoothGattCharacteristic.PROPERTY_READ | BluetoothGattCharacteristic.PROPERTY_WRITE
                        | BluetoothGattCharacteristic.PROPERTY_NOTIFY;
                BluetoothGattCharacteristic found = null;
                for (BluetoothGattService s : g.getServices()) for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                    note("service " + s.getUuid() + " characteristic " + c.getUuid() + " properties " + c.getProperties());
                    if ((c.getProperties() & need) == need) found = c;
                }
                if (found == null) { lost("control channel not found"); return; }
                channel = found;
                g.setCharacteristicNotification(found, true);
                BluetoothGattDescriptor d = found.getDescriptor(CCCD);
                if (d == null) { ready(); return; }
                if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                else { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            on(g, () -> { if (status == BluetoothGatt.GATT_SUCCESS) ready(); else lost("notifications refused " + status); });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            on(g, () -> { if (status != BluetoothGatt.GATT_SUCCESS) note("write failed " + status); writeDone(); });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) {
            on(g, () -> received(v));
        }
        @Override @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33) { byte[] v = c.getValue().clone(); on(g, () -> received(v)); }
        }
    };

    private void ready() {
        main.removeCallbacks(connectTimeout);
        prefs.edit().putString("address", gatt.getDevice().getAddress()).apply();
        misses = 0;
        lastData = SystemClock.elapsedRealtime();
        set(State.READY);
        send(Protocol.request(Protocol.CMD_VERSIONS));
        send(Protocol.request(Protocol.CMD_MODEL));
        send(Protocol.text("YICHU|VER?"));
        send(Protocol.text("YICHU|WIFI|?\r\n"));
    }

    private void received(byte[] v) {
        List<Protocol.Frame> frames = decoder.feed(v);
        for (Protocol.Frame f : frames) {
            // WiFi replies carry the saved password, so they never reach the log.
            note("< " + (f.text == null ? String.format("%02X ", f.cmd) + Protocol.hex(f.payload)
                    : f.text.contains("|WIFI|") ? "(WiFi reply hidden)" : f.text));
            lastData = SystemClock.elapsedRealtime();
            station.apply(f);
            settle();
        }
        if (!frames.isEmpty()) changed();
    }

    // ---- Writing

    private void send(byte[] data) { writes.add(data); pump(); }

    private void pump() {
        if (writing || writes.isEmpty() || gatt == null || channel == null) return;
        byte[] v = writes.peek();
        writing = true;
        boolean ok;
        if (Build.VERSION.SDK_INT >= 33)
            ok = gatt.writeCharacteristic(channel, v, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS;
        else {
            channel.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            channel.setValue(v);
            ok = gatt.writeCharacteristic(channel);
        }
        note("> " + (v[0] == 0x4D ? Protocol.hex(v) : "(text command)") + (ok ? "" : " not accepted"));
        if (ok || ++writeTries >= 5) { writes.poll(); writeTries = 0; }
        main.postDelayed(writeTimeout, ok ? WRITE_MS : 200);
    }

    private final Runnable writeTimeout = this::writeDone;

    private void writeDone() {
        main.removeCallbacks(writeTimeout);
        writing = false;
        main.postDelayed(this::pump, 60); // the module drops back-to-back commands
    }

    // ---- Commands. A changed value counts as pending until the station reports it back.

    private static int key(int cmd, int id) { return cmd << 8 | id; }

    void setSwitch(int id, boolean on) { command(Protocol.SET_SWITCH, id, on ? 1 : 0, false); }
    void setTimer(int id, int value) { command(Protocol.SET_TIMER, id, value, true); }
    void setLevel(int id, int value) { command(Protocol.SET_LEVEL, id, value, false); }
    void setChargeWatts(int w) { command(Protocol.SET_POWER, Protocol.CHARGE_WATTS, w, true); }

    private void command(int cmd, int id, int value, boolean word) {
        if (state != State.READY) return;
        int k = key(cmd, id);
        pending.put(k, value);
        send(word ? Protocol.setWord(cmd, id, value) : Protocol.setByte(cmd, id, value));
        main.postDelayed(() -> {
            if (pending.containsKey(k) && pending.get(k) == value) {
                pending.remove(k);
                for (Listener l : new ArrayList<>(listeners)) l.onNotice("The power station didn't confirm that change");
                changed();
            }
        }, CONFIRM_MS);
        changed();
    }

    boolean isPending(int cmd, int id) { return pending.containsKey(key(cmd, id)); }

    /** What to show: the requested value while pending, otherwise the reported one. */
    int shown(int cmd, int id) {
        Integer p = pending.get(key(cmd, id));
        return p != null ? p : reported(cmd, id);
    }

    private void settle() { pending.entrySet().removeIf(e -> reported(e.getKey() >> 8, e.getKey() & 0xFF) == e.getValue()); }

    private int reported(int cmd, int id) {
        Station s = station;
        if (cmd == Protocol.SET_SWITCH) switch (id) {
            case Protocol.AC: return s.ac ? 1 : 0;
            case Protocol.DC: return s.dc ? 1 : 0;
            case Protocol.USB: return s.usb ? 1 : 0;
            case Protocol.CONSTANT_POWER: return s.constantPower ? 1 : 0;
            case Protocol.SILENT: return s.silent ? 1 : 0;
            case Protocol.KEY_SOUND: return s.keySound ? 1 : 0;
            case Protocol.WIFI: return s.wifi ? 1 : 0;
        }
        if (cmd == Protocol.SET_TIMER) switch (id) {
            case Protocol.TIMER_STANDBY: return s.standbyMin;
            case Protocol.TIMER_SCREEN: return s.screenSec;
            case Protocol.TIMER_DC: return s.dcOffMin;
            case Protocol.TIMER_AC: return s.acOffMin;
            case Protocol.TIMER_USB: return s.usbOffMin;
        }
        if (cmd == Protocol.SET_LEVEL) return id == Protocol.LIGHT ? s.light : s.backlight;
        return s.chargeWatts;
    }

    /** Saves the network, then restarts the WiFi radio one confirmed step at a time. */
    void joinWifi(String name, String password) {
        send(Protocol.text("YICHU|WIFI|" + name + "|" + password + "\r\n"));
        main.postDelayed(() -> setSwitch(Protocol.WIFI, false), 1500);
        main.postDelayed(() -> setSwitch(Protocol.WIFI, true), 4000);
        main.postDelayed(() -> send(Protocol.text("YICHU|WIFI_RESET")), 6000);
        main.postDelayed(() -> send(Protocol.text("YICHU|WIFI|?\r\n")), 10000);
    }

    void forgetWifi() {
        send(Protocol.text("YICHU|WIFI_CTL|CLEAN"));
        main.postDelayed(() -> send(Protocol.text("YICHU|WIFI|?\r\n")), 1500);
    }

    // ---- Reporting

    private void set(State s) { state = s; changed(); }
    private void changed() { for (Listener l : new ArrayList<>(listeners)) l.onChanged(); }

    private void note(String s) {
        Log.i(TAG, s);
        log.add(String.format(Locale.ROOT, "%1$tT  %2$s", new Date(), s));
        while (log.size() > 300) log.poll();
    }

    String logText() { return String.join("\n", log); }
}
