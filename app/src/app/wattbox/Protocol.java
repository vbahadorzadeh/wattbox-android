package app.wattbox;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wire format of the Infinity 1000's Bluetooth link. No Android dependencies, so it can be unit tested on a PC.
 *
 * Binary frame: magic(2) address(2) command(1) length(2, big endian) payload crc16-modbus(2, low byte first).
 * Requests start 4D 4D, replies and status pushes start 57 4C. The Bluetooth module itself speaks "YICHU|..." text.
 */
final class Protocol {
    private Protocol() {}

    static final int CMD_MODEL = 0x0A, CMD_VERSIONS = 0x0C;
    static final int CMD_SWITCHES = 0x50, CMD_SYSTEM = 0x51, CMD_BATTERY = 0x53;
    static final int SET_SWITCH = 0x60, SET_TIMER = 0x61, SET_POWER = 0x62, SET_LEVEL = 0x63;

    // SET_SWITCH ids
    static final int AC = 0xA0, DC = 0xA1, USB = 0xA2, CONSTANT_POWER = 0xA3, SILENT = 0xA4, KEY_SOUND = 0xA5, WIFI = 0xA6;
    // SET_TIMER ids. Screen is in seconds, every other timer in minutes; 0 means never.
    static final int TIMER_STANDBY = 0xA0, TIMER_SCREEN = 0xA1, TIMER_DC = 0xA2, TIMER_AC = 0xA3, TIMER_USB = 0xA4;
    // SET_POWER id
    static final int CHARGE_WATTS = 0xA2;
    // SET_LEVEL ids
    static final int LIGHT = 0xA0, BACKLIGHT = 0xA1;

    static final int LIGHT_OFF = 0, LIGHT_LOW = 0x28, LIGHT_HIGH = 0x64, LIGHT_SOS = 0xFF;

    static byte[] request(int cmd, byte... payload) {
        byte[] f = new byte[7 + payload.length + 2];
        f[0] = 0x4D; f[1] = 0x4D; f[2] = 0x00; f[3] = 0x10; f[4] = (byte) cmd;
        f[5] = (byte) (payload.length >> 8); f[6] = (byte) payload.length;
        System.arraycopy(payload, 0, f, 7, payload.length);
        int crc = crc16(f, f.length - 2);
        f[f.length - 2] = (byte) crc; f[f.length - 1] = (byte) (crc >> 8);
        return f;
    }

    static byte[] setByte(int cmd, int id, int value) { return request(cmd, (byte) id, (byte) value); }

    static byte[] setWord(int cmd, int id, int value) {
        return request(cmd, (byte) id, (byte) (value >> 8), (byte) value);
    }

    static byte[] text(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static int crc16(byte[] b, int len) {
        int crc = 0xFFFF;
        for (int i = 0; i < len; i++) {
            crc ^= b[i] & 0xFF;
            for (int k = 0; k < 8; k++) crc = (crc & 1) != 0 ? (crc >> 1) ^ 0xA001 : crc >> 1;
        }
        return crc;
    }

    static final class Frame {
        final int cmd; final byte[] payload; final String text;
        Frame(int cmd, byte[] payload, String text) { this.cmd = cmd; this.payload = payload; this.text = text; }
    }

    /** Rebuilds frames from notifications, which may split or join them. Frames with a bad checksum are dropped. */
    static final class Decoder {
        private static final int MAX_PAYLOAD = 1024;
        private byte[] buf = new byte[0];
        int badFrames;

        void reset() { buf = new byte[0]; }

        List<Frame> feed(byte[] chunk) {
            List<Frame> out = new ArrayList<>();
            // The module sends each text reply as one notification, with or without a line ending.
            if (startsWith(chunk, 0, 'Y', 'I')) {
                reset();
                out.add(new Frame(-1, null, new String(chunk, StandardCharsets.UTF_8).trim()));
                return out;
            }
            ByteArrayOutputStream joined = new ByteArrayOutputStream();
            joined.write(buf, 0, buf.length); joined.write(chunk, 0, chunk.length);
            buf = joined.toByteArray();
            int at = 0;
            while (true) {
                while (at < buf.length && !startsWith(buf, at, 0x57, 0x4C)
                        && !(at == buf.length - 1 && buf[at] == 0x57)) at++;
                if (buf.length - at < 7) break;
                int len = u16(buf, at + 5);
                if (len > MAX_PAYLOAD) { at++; badFrames++; continue; }
                int total = 7 + len + 2;
                if (buf.length - at < total) break;
                byte[] f = Arrays.copyOfRange(buf, at, at + total);
                int crc = (f[total - 2] & 0xFF) | (f[total - 1] & 0xFF) << 8;
                if (crc != crc16(f, total - 2)) { at++; badFrames++; continue; }
                out.add(new Frame(f[4] & 0xFF, Arrays.copyOfRange(f, 7, 7 + len), null));
                at += total;
            }
            buf = Arrays.copyOfRange(buf, at, buf.length);
            return out;
        }

        private static boolean startsWith(byte[] b, int at, int x, int y) {
            return b.length >= at + 2 && (b[at] & 0xFF) == x && (b[at + 1] & 0xFF) == y;
        }
    }

    static int u8(byte[] b, int i) { return i < b.length ? b[i] & 0xFF : 0; }
    static int u16(byte[] b, int i) { return u8(b, i) << 8 | u8(b, i + 1); }

    /** Splits id(1) length(1) value(length) records. */
    static Map<Integer, byte[]> tlv(byte[] p) {
        Map<Integer, byte[]> m = new LinkedHashMap<>();
        for (int i = 0; i + 2 <= p.length; ) {
            int id = u8(p, i), len = u8(p, i + 1);
            if (i + 2 + len > p.length) break;
            m.put(id, Arrays.copyOfRange(p, i + 2, i + 2 + len));
            i += 2 + len;
        }
        return m;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02X", x));
        return s.toString();
    }
}
