# Infinity 1000 Bluetooth protocol

Wattbox uses only the parts that matter on the Infinity 1000. The rest is kept here for reference.

Worked out from MyEnergy 1.8.9 (`com.megmeet.MyEnergy`). "Seen" means confirmed on a real MGI032GR1HEU.

## Connection

- Advertises as `YIchu:<MAC>` (other units: `eCandle…`). No pairing, encryption or password, so anyone in range can control it.
- Service `0000abf0-…`, characteristic `0000abf1-…` for both writing and notifications. Request an MTU of 512.
- Two apps on the same phone can share the connection.

## Frames

`magic(2) address(2) command(1) length(2, big endian) payload crc(2)`

Requests start `4D4D 0010`, replies start `574C`. The checksum is CRC16-Modbus over everything before it, low byte first.
Example, USB on: `4D4D 0010 60 0002 A201 3DF2`

## Status, sent by the station about once a second (seen)

**50, switches.** 4 bytes, bits from the lowest: 0 always set so far, 1 AC output, 2 DC output, 3 USB output, 4 AC charging, 5 DC charging, 6 constant power, 8 silent, 9 button sounds, 10 WiFi.
Bit 5 was also set while charging from AC only, so don't read it as solar.

**51, system.** Records of `id(1) length(1) data`, with 16-bit values:
- `AA` watts: 0 total in, 1 AC in, 2 DC/solar in, 4 total out, 5 AC out, 6 DC out, 7 car socket, 9 wireless, 10 USB-A, 12 onwards USB-C. This model sends only 12 values, so where USB-C appears is unconfirmed.
- `AB` times: 0 minutes left (0 in every frame seen), 3 station off, 4 screen off (seconds), 5 DC off, 6 AC off, 7 USB off, 8–12 the time remaining on each. Minutes unless noted.
- `AC` unknown, looks like internal temperatures.
- `BA` bytes: 1 lamp, 2 screen brightness, 3–4 maximum charging watts.

**53, battery.** Byte 0 charge %, byte 29 number of sensors, then signed 16-bit temperatures in 0.1 °C. **52** was always zero.

## Commands

| Command | Payload | Meaning |
|---|---|---|
| `0C` | none | Firmware versions and serial number (seen) |
| `0A` | none | Model (seen) |
| `60` | id, 0/1 | `A0` AC, `A1` DC, `A2` USB, `A3` constant power, `A4` silent, `A5` sounds, `A6` WiFi |
| `61` | id, 16-bit | `A0` station off, `A1` screen off, `A2` DC off, `A3` AC off, `A4` USB off |
| `62` | `A2`, 16-bit | Maximum charging watts |
| `63` | id, byte | `A0` lamp, `A1` screen brightness (this model has neither) |

The station answers with the same command number and `01` when it accepts.

Text commands on the same characteristic: `YICHU|VER?`, `YICHU|SN|?`, `YICHU|WIFI|?`, `YICHU|WIFI|name|password`, `YICHU|WIFI_CTL|CLEAN`, `YICHU|WIFI_RESET`.
The `WIFI|?` reply contains the saved WiFi password in plain text.

Firmware updates use `YC-OTA-…` text commands. This app deliberately doesn't implement them.
