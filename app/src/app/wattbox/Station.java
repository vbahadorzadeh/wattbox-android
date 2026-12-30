package app.wattbox;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Last known state of the power station, filled in from decoded frames. */
final class Station {
    // From the Infinity 1000 datasheet
    static final int CAPACITY_WH = 1004, AC_LIMIT_WATTS = 300;

    boolean hasSwitches, hasSystem, hasBattery;

    boolean ac, dc, usb, acCharging, dcCharging, constantPower, silent, keySound, wifi;
    int soc;
    double temperature = Double.NaN;

    int inWatts, acInWatts, dcInWatts;
    int outWatts, acOutWatts, dcOutWatts, carWatts, wirelessWatts, usbAWatts, usbCWatts;
    int minutesLeft;
    int standbyMin, screenSec, dcOffMin, acOffMin, usbOffMin;
    int light, backlight, chargeWatts;
    boolean hasLevels;

    String model = "", serial = "";
    String mainVersion = "", inverterDcVersion = "", inverterAcVersion = "", bmsVersion = "", gatewayVersion = "";
    String wifiName; // null until the station answers; empty when none is saved

    /** Minutes until empty or full at the current power, or 0 if it can't be estimated. This model never reports its own figure. */
    int estimateMinutes() {
        if (minutesLeft > 0) return minutesLeft;
        int net = inWatts - outWatts;
        if (!hasBattery || Math.abs(net) < 5) return 0;
        double wh = CAPACITY_WH * (net > 0 ? 100 - soc : soc) / 100.0;
        int minutes = (int) Math.round(wh / Math.abs(net) * 60);
        return minutes < 60 ? minutes : Math.round(minutes / 10f) * 10;
    }

    /** Watts drawn from one switched output. */
    int load(int id) { return id == Protocol.AC ? acOutWatts : id == Protocol.DC ? dcOutWatts : usbAWatts + usbCWatts; }

    void apply(Protocol.Frame f) {
        if (f.text != null) { applyText(f.text); return; }
        switch (f.cmd) {
            case Protocol.CMD_SWITCHES: switches(f.payload); break;
            case Protocol.CMD_SYSTEM: system(f.payload); break;
            case Protocol.CMD_BATTERY: battery(f.payload); break;
            case Protocol.CMD_VERSIONS: versions(f.payload); break;
            case Protocol.CMD_MODEL: model(f.payload); break;
            default: break;
        }
    }

    private void switches(byte[] p) {
        if (p.length < 2) return;
        int bits = Protocol.u16(p, p.length - 2);
        ac = bit(bits, 1); dc = bit(bits, 2); usb = bit(bits, 3);
        acCharging = bit(bits, 4); dcCharging = bit(bits, 5); constantPower = bit(bits, 6);
        silent = bit(bits, 8); keySound = bit(bits, 9); wifi = bit(bits, 10);
        hasSwitches = true;
    }

    private static boolean bit(int v, int n) { return (v >> n & 1) == 1; }

    private void system(byte[] p) {
        Map<Integer, byte[]> m = Protocol.tlv(p);
        byte[] w = m.get(0xAA);
        if (w != null && w.length >= 22) {
            inWatts = Protocol.u16(w, 0); acInWatts = Protocol.u16(w, 2); dcInWatts = Protocol.u16(w, 4);
            outWatts = Protocol.u16(w, 8); acOutWatts = Protocol.u16(w, 10); dcOutWatts = Protocol.u16(w, 12);
            carWatts = Protocol.u16(w, 14); wirelessWatts = Protocol.u16(w, 18); usbAWatts = Protocol.u16(w, 20);
            int c = 0;
            for (int i = 24; i + 1 < w.length; i += 2) c += Protocol.u16(w, i);
            usbCWatts = c;
            hasSystem = true;
        }
        byte[] t = m.get(0xAB);
        if (t != null && t.length >= 16) {
            minutesLeft = Protocol.u16(t, 0);
            standbyMin = Protocol.u16(t, 6); screenSec = Protocol.u16(t, 8);
            dcOffMin = Protocol.u16(t, 10); acOffMin = Protocol.u16(t, 12); usbOffMin = Protocol.u16(t, 14);
        }
        byte[] l = m.get(0xBA);
        if (l != null && l.length >= 5) {
            light = Protocol.u8(l, 1); backlight = Protocol.u8(l, 2); chargeWatts = Protocol.u16(l, 3);
            hasLevels = true;
        }
    }

    private void battery(byte[] p) {
        if (p.length < 1) return;
        soc = Math.min(100, Protocol.u8(p, 0));
        hasBattery = true;
        int sensors = Protocol.u8(p, 29);
        if (sensors > 0 && 30 + sensors * 2 <= p.length) {
            double sum = 0;
            for (int i = 0; i < sensors; i++) sum += (short) Protocol.u16(p, 30 + i * 2);
            temperature = sum / sensors / 10;
        }
    }

    private void versions(byte[] p) {
        Map<Integer, byte[]> m = Protocol.tlv(p);
        if (m.containsKey(0xFA)) serial = ascii(m.get(0xFA));
        mainVersion = dotted(m.get(0xAB)); inverterDcVersion = dotted(m.get(0xAC));
        inverterAcVersion = dotted(m.get(0xAD)); bmsVersion = dotted(m.get(0xAE));
    }

    private void model(byte[] p) {
        byte[] name = Protocol.tlv(p).get(0xAB);
        if (name != null) model = ascii(name);
    }

    private void applyText(String s) {
        String[] r = s.split("\\|", -1);
        if (r.length > 6 && r[1].equals("VER")) {
            StringBuilder v = new StringBuilder(); // the module sends versions as hex text
            try {
                for (int i = 0; i + 2 <= r[2].length(); i += 2)
                    v.append(i > 0 ? "." : "").append(Integer.parseInt(r[2].substring(i, i + 2), 16));
                gatewayVersion = v.toString();
            } catch (NumberFormatException e) { gatewayVersion = r[2]; }
        } else if (r.length > 3 && r[1].equals("WIFI")) {
            wifiName = r[2].startsWith("%") ? "" : r[2]; // "%YIDUDIAN-WIFI%" is the factory placeholder
        }
    }

    private static String ascii(byte[] b) {
        int n = 0;
        while (n < b.length && b[n] != 0) n++;
        return new String(b, 0, n, StandardCharsets.US_ASCII).replaceAll("\\p{Cntrl}", "").trim();
    }

    private static String dotted(byte[] b) {
        if (b == null) return "";
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(s.length() > 0 ? "." : "").append(x & 0xFF);
        return s.toString();
    }
}
