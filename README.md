# Wattbox

Unofficial Android app for the Growatt Infinity 1000 power station. It replaces MyEnergy with a direct Bluetooth connection: no account, no cloud, no internet permission.

<p>
  <img src="docs/power.png" width="300" alt="Main screen: AC and solar inputs, a battery filled to 62%, and AC and USB outlet switches">
  <img src="docs/notification.png" width="380" alt="Notification with charge, watts in and out, and AC and USB buttons">
</p>

*The main screen is shown with sample data.*

## Features

- Live charge, AC and solar input, AC and USB output, battery temperature and estimated time left
- AC and USB switches, with a warning before cutting power to something in use
- Maximum charging power
- Stays connected in the background and reconnects by itself
- Status notification with outlet switches, plus the charge as a number in the status bar
- Light and dark themes
- Extra settings that MyEnergy hides for this model: auto-off timers, silent mode, button sounds, AC constant power and WiFi. The station accepts them, but some may do nothing.

## Install

1. Download the APK from the [latest release](https://github.com/vbahadorzadeh/wattbox-android/releases/latest) on your phone and open it. Android asks you to allow installs from your browser.
2. Open Wattbox and allow Bluetooth and notifications.
3. In Settings, tap **Battery saver** and allow background use, so Android doesn't stop the connection.

Needs Android 8.0 or newer.

## Compatibility

Tested on one Infinity 1000 (model `MGI032GR1HEU`, inverter firmware 1.7.0) with a Samsung phone on Android 17. Not yet confirmed: switching the AC output from the app, USB-C power readings, and reconnecting after going out of range. [Reports are welcome](https://github.com/vbahadorzadeh/wattbox-android/issues).

Wattbox can't update the station's firmware. Use MyEnergy for that.

## Security

The station has no Bluetooth password. Anyone in range can control it, and can read the WiFi password saved on it. If you don't use its WiFi, choose **Forget network** under Settings > WiFi network.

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
| `MainActivity.java`, `StationView.java`, `OutletSwitch.java` | Interface |

The Bluetooth protocol is documented in [PROTOCOL.md](PROTOCOL.md).

## License

[MIT](LICENSE)

Wattbox is an independent project, not affiliated with or endorsed by Growatt or Megmeet. Product names belong to their owners. It controls mains-voltage equipment and comes without any warranty, so use it at your own risk.
