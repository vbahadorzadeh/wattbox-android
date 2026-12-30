# Wattbox

Unofficial Android app for the Growatt Infinity 1000 power station. It replaces MyEnergy with a direct Bluetooth connection: no account, no cloud, no internet permission.

<p>
  <img src="docs/power.png" width="260" alt="Main screen in the light theme: AC and solar inputs, a battery filled to 62%, and AC and USB switches">
  <img src="docs/power-dark.png" width="260" alt="Main screen in the dark theme with a full battery">
  <img src="docs/settings.png" width="240" alt="Settings: stay connected, add widget, and maximum charging power">
</p>

*The light screenshot uses sample data. The others are from a real station.*

| Home screen widget | Status notification |
|---|---|
| <img src="docs/widget.png" width="380" alt="Widget with charge, watts in and out, and AC and USB buttons"> | <img src="docs/notification.png" width="380" alt="Notification with charge, watts in and out, and AC and USB buttons"> |

## Features

- Live charge, AC and solar input, AC and USB output, battery temperature and estimated time left
- AC and USB switches, with a warning before cutting power to something in use
- Maximum charging power
- Stays connected in the background and reconnects by itself
- Status notification with outlet switches, plus the charge as a number in the status bar
- Resizable home screen widget with live status and outlet switches (Settings > Add home screen widget)
- Light and dark themes

## Install

1. Download the APK from the [latest release](https://github.com/vbahadorzadeh/wattbox-android/releases/latest) on your phone and open it. Android asks you to allow installs from your browser.
2. Open Wattbox and allow Bluetooth and notifications.
3. In Settings, tap **Battery saver** and allow background use, so Android doesn't stop the connection.

Needs Android 8.0 or newer.

Wattbox finds a station within a few metres by itself, with no pairing or password, and remembers it. To move to a different one, switch the old station off, wait for "Power station out of reach", then tap **Search for another station**.

## Compatibility

Tested on one Infinity 1000 (model `MGI032GR1HEU`, inverter firmware 1.7.0) with a Samsung phone on Android 17. Not yet confirmed: readings with a real load connected (USB-C is worked out from the total), and reconnecting after going out of range. [Reports are welcome](https://github.com/vbahadorzadeh/wattbox-android/issues).

Wattbox can't update the station's firmware. Use MyEnergy for that.

## Security

The station has no Bluetooth password. Anyone in range can control it, and can read the WiFi password saved on it. Wattbox doesn't use WiFi. If a network is saved on the station, Settings shows **Forget WiFi network**, which removes it and turns the station's WiFi off.

## Build

Needs JDK 17 and the Android SDK (platform 34, build-tools 34.0.0). There are no other dependencies. The script expects macOS with Homebrew's `openjdk@17`; elsewhere, set `JAVA_HOME` and `ANDROID_HOME`.

```bash
./build.sh install
```

This runs the protocol tests, builds `build/wattbox.apk` and installs it on the connected phone. Your build is signed with your own debug key, so uninstall the release version first.

| File | Role |
|---|---|
| `Protocol.java` | Frames, checksum, decoding. No Android code, tested by `test/ProtocolTest.java` |
| `Station.java` | Turns frames into values |
| `BleClient.java` | Scanning, connection, reconnecting, sending commands |
| `StationService.java` | Background connection and notification |
| `StationWidget.java` | Home screen widget |
| `MainActivity.java`, `StationView.java`, `OutletSwitch.java` | Interface |

The Bluetooth protocol is documented in [PROTOCOL.md](PROTOCOL.md).

## License

[MIT](LICENSE)

Wattbox is an independent project, not affiliated with or endorsed by Growatt or Megmeet. Product names belong to their owners. It controls mains-voltage equipment and comes without any warranty, so use it at your own risk.
