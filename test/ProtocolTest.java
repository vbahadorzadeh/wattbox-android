package app.wattbox;

import java.util.List;

/** Plain-Java checks, run by build.sh before packaging. */
public class ProtocolTest {
    static int n;
    static void eq(Object want, Object got) {
        n++;
        if (!want.equals(got)) throw new AssertionError("wanted " + want + " but got " + got);
    }
    static byte[] reply(int cmd, String hex) {
        byte[] p = new byte[hex.length() / 2];
        for (int i = 0; i < p.length; i++) p[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        byte[] f = Protocol.request(cmd, p);
        f[0] = 0x57; f[1] = 0x4C;
        int c = Protocol.crc16(f, f.length - 2);
        f[f.length - 2] = (byte) c; f[f.length - 1] = (byte) (c >> 8);
        return f;
    }
    public static void main(String[] a) {
        // Expected bytes computed with the CRC tables shipped in MyEnergy 1.8.9
        eq("4D4D00100A0000AD1B", Protocol.hex(Protocol.request(Protocol.CMD_MODEL)));
        eq("4D4D00100C00004D1A", Protocol.hex(Protocol.request(Protocol.CMD_VERSIONS)));
        eq("4D4D0010600002A3013C62", Protocol.hex(Protocol.setByte(Protocol.SET_SWITCH, 0xA3, 1)));

        Protocol.Decoder d = new Protocol.Decoder();
        Station s = new Station();
        byte[] sw = reply(0x50, "0612"); // bits 1, 4, 9, 10
        eq(0, d.feed(java.util.Arrays.copyOf(sw, 5)).size());
        List<Protocol.Frame> got = d.feed(java.util.Arrays.copyOfRange(sw, 5, sw.length));
        eq(1, got.size()); s.apply(got.get(0));
        eq(true, s.ac); eq(false, s.usb); eq(true, s.wifi);

        byte[] bad = sw.clone(); bad[7] ^= 1;
        eq(0, d.feed(bad).size());
        eq(1, d.feed(sw).size()); // recovers after a corrupt frame

        StringBuilder b = new StringBuilder("4B");
        for (int i = 1; i < 29; i++) b.append("00");
        s.apply(d.feed(reply(0x53, b + "02" + "00FA" + "FFF6")).get(0));
        eq(75, s.soc); eq(12.0, s.temperature); // (25.0 + -1.0) / 2

        s.apply(d.feed(reply(0x51, "AA1C" + "0064" + "0064" + "0000" + "0000" + "0032" + "0028" + "0000" + "0000"
                + "0000" + "0000" + "0003" + "0000" + "0004" + "0005"
                + "AB10" + "0078" + "0000" + "0000" + "003C" + "012C" + "0005" + "000A" + "0014"
                + "AC02" + "0000" + "BA05" + "00" + "28" + "50" + "015E")).get(0));
        eq(100, s.inWatts); eq(50, s.outWatts); eq(40, s.acOutWatts); eq(3, s.usbAWatts); eq(9, s.usbCWatts);
        eq(120, s.minutesLeft);
        eq(350, s.chargeWatts);

        s.minutesLeft = 0; // 100 W in, 50 W out at 75%: 251 Wh to go at 50 W
        eq(300, s.estimateMinutes());
        s.inWatts = 0; // 753 Wh left at 50 W
        eq(900, s.estimateMinutes());
        s.outWatts = 0;
        eq(0, s.estimateMinutes());

        s.usb = true; s.outWatts = 65; // USB-C isn't reported on its own: 40 W is AC, the rest must be USB
        eq(25, s.load(Protocol.USB)); eq(40, s.load(Protocol.AC));
        eq(true, s.inUse(Protocol.USB));
        s.usb = false;
        eq(12, s.load(Protocol.USB));
        s.outWatts = 10; // 75 h 18 min left, too far off for minutes
        eq(4500, s.estimateMinutes());

        s.apply(d.feed(Protocol.text("YICHU|WIFI|Home|secret\r\n")).get(0));
        eq("Home", s.wifiName);
        System.out.println("Protocol tests passed (" + n + " checks)");
    }
}
