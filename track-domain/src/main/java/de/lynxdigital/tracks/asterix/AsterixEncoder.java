package de.lynxdigital.tracks.asterix;

import java.io.ByteArrayOutputStream;
import java.util.HexFormat;

/**
 * Minimal ASTERIX <em>encoder</em> for the fixed-item subsets that {@link Cat048Decoder}
 * and {@link Cat062Decoder} understand. It exists so the project can <b>generate</b>
 * realistic sample data (and so tests can round-trip encode-&gt;decode), rather than
 * shipping opaque hand-typed hex. Field scaling mirrors the decoders exactly.
 */
public final class AsterixEncoder {

    private AsterixEncoder() {
    }

    /** CAT048 target report with items 010,140,040,090,220,240,161,200 (FSPEC D5 D4). */
    public static AsterixRecord cat048(int sac, int sic, double tod, double rhoNm, double thetaDeg,
                                       double altFt, String icao24Hex, String callsign,
                                       int trackNumber, double gsKt, double headingDeg) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0xD5);
        b.write(0xD4);
        // I048/010
        u8(b, sac); u8(b, sic);
        // I048/140 (1/128 s)
        u24(b, (int) Math.round(tod * 128.0));
        // I048/040 rho (1/256 NM), theta (360/2^16)
        u16(b, (int) Math.round(rhoNm * 256.0));
        u16(b, (int) Math.round(thetaDeg * 65536.0 / 360.0) & 0xFFFF);
        // I048/090 flight level (1/4 FL), flag bits zero
        u16(b, ((int) Math.round((altFt / 100.0) / 0.25)) & 0x3FFF);
        // I048/220 aircraft address
        u24(b, (int) Long.parseLong(icao24Hex, 16));
        // I048/240 aircraft identification
        writeAircraftId(b, callsign);
        // I048/161 track number (12-bit)
        u16(b, trackNumber & 0x0FFF);
        // I048/200 velocity: gs (2^-14 NM/s), heading (360/2^16)
        u16(b, (int) Math.round(gsKt / 3600.0 * (1 << 14)) & 0xFFFF);
        u16(b, (int) Math.round(headingDeg * 65536.0 / 360.0) & 0xFFFF);
        return block(48, b.toByteArray());
    }

    /** CAT062 system track with items 010,070,105,185,245,040,136 (FSPEC 9B 29 20). */
    public static AsterixRecord cat062(int sac, int sic, double tod, double latDeg, double lonDeg,
                                       double altFt, String callsign, int trackNumber,
                                       double gsKt, double headingDeg) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0x9B);
        b.write(0x29);
        b.write(0x20);
        // I062/010
        u8(b, sac); u8(b, sic);
        // I062/070 (1/128 s)
        u24(b, (int) Math.round(tod * 128.0));
        // I062/105 position WGS-84 (180/2^25 deg)
        double lsb = 180.0 / (1 << 25);
        u32(b, (int) Math.round(latDeg / lsb));
        u32(b, (int) Math.round(lonDeg / lsb));
        // I062/185 velocity cartesian (0.25 m/s), Vx=East Vy=North
        double gsMs = gsKt / 1.943_844_49;
        double vEast = gsMs * Math.sin(Math.toRadians(headingDeg));
        double vNorth = gsMs * Math.cos(Math.toRadians(headingDeg));
        u16(b, ((int) Math.round(vEast / 0.25)) & 0xFFFF);
        u16(b, ((int) Math.round(vNorth / 0.25)) & 0xFFFF);
        // I062/245 target identification (1 octet STI + 6 octets chars)
        u8(b, 0x00);
        writeAircraftId(b, callsign);
        // I062/040 track number
        u16(b, trackNumber & 0xFFFF);
        // I062/136 measured flight level (1/4 FL)
        u16(b, ((int) Math.round((altFt / 100.0) / 0.25)) & 0xFFFF);
        return block(62, b.toByteArray());
    }

    /** Serialise records to the bundled hex sample format (one data block per line). */
    public static String toHexSample(Iterable<AsterixRecord> records) {
        HexFormat hex = HexFormat.of().withUpperCase();
        StringBuilder sb = new StringBuilder();
        for (AsterixRecord r : records) {
            int len = 3 + r.body().length;
            sb.append("%02X%04X".formatted(r.category(), len));
            sb.append(hex.formatHex(r.body()));
            sb.append('\n');
        }
        return sb.toString();
    }

    private static AsterixRecord block(int category, byte[] body) {
        return new AsterixRecord(category, body);
    }

    private static void writeAircraftId(ByteArrayOutputStream b, String callsign) {
        String s = (callsign == null ? "" : callsign);
        long bits = 0;
        for (int i = 0; i < 8; i++) {
            char c = i < s.length() ? Character.toUpperCase(s.charAt(i)) : ' ';
            bits = (bits << 6) | encode6Bit(c);
        }
        for (int shift = 40; shift >= 0; shift -= 8) {
            b.write((int) ((bits >> shift) & 0xFF));
        }
    }

    private static int encode6Bit(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A' + 1;
        if (c >= '0' && c <= '9') return c - '0' + 48;
        return 0x20; // space / unsupported
    }

    private static void u8(ByteArrayOutputStream b, int v)  { b.write(v & 0xFF); }
    private static void u16(ByteArrayOutputStream b, int v) { b.write((v >> 8) & 0xFF); b.write(v & 0xFF); }
    private static void u24(ByteArrayOutputStream b, int v) { b.write((v >> 16) & 0xFF); b.write((v >> 8) & 0xFF); b.write(v & 0xFF); }
    private static void u32(ByteArrayOutputStream b, int v) { b.write((v >> 24) & 0xFF); b.write((v >> 16) & 0xFF); b.write((v >> 8) & 0xFF); b.write(v & 0xFF); }
}
