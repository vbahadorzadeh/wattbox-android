package app.wattbox;

/** Wording shared by the screen and the notification. */
final class Status {
    private Status() {}

    static String hoursMinutes(int v) {
        return v < 60 ? v + " min" : v % 60 == 0 ? v / 60 + " h" : v / 60 + " h " + v % 60 + " min";
    }

    /** What the battery is doing, e.g. "2 h 10 min left". */
    static String battery(Station s) {
        if (!s.hasBattery || !s.hasSystem) return "Reading status";
        boolean charging = s.inWatts > s.outWatts;
        if (charging && s.soc >= 100) return "Full";
        int minutes = s.estimateMinutes();
        if (minutes > 0) return "About " + hoursMinutes(minutes) + (charging ? " until full" : " left");
        if (charging) return "Charging";
        if (s.outWatts > 0) return "In use";
        return s.soc >= 100 ? "Full" : "Idle";
    }

    static String connection(BleClient b) {
        switch (b.state) {
            case READY: return "Connected";
            case CONNECTING: case SCANNING: return "Connecting";
            case WAITING: return "Out of reach. Reconnects by itself";
            case BLUETOOTH_OFF: return "Bluetooth is off";
            case NOT_FOUND: return "Not found";
            default: return "Disconnected";
        }
    }
}
