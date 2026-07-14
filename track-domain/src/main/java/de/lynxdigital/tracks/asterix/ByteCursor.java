package de.lynxdigital.tracks.asterix;

import java.util.Arrays;

/**
 * Big-endian, forward-only cursor over an ASTERIX record body with unsigned reads.
 * All multi-octet ASTERIX fields are big-endian (network order).
 */
final class ByteCursor {

    private final byte[] data;
    private int pos;

    ByteCursor(byte[] data) {
        this.data = data;
    }

    int position()      { return pos; }
    int remaining()     { return data.length - pos; }
    boolean hasRemaining() { return pos < data.length; }

    /** Unsigned 8-bit. */
    int u8() {
        require(1);
        return data[pos++] & 0xFF;
    }

    /** Unsigned 16-bit. */
    int u16() {
        return (u8() << 8) | u8();
    }

    /** Unsigned 24-bit. */
    int u24() {
        return (u8() << 16) | (u8() << 8) | u8();
    }

    /** Unsigned 32-bit as a long (0 .. 2^32-1). */
    long u32() {
        return ((long) u8() << 24) | (u8() << 16) | (u8() << 8) | u8();
    }

    /** Signed 16-bit (two's complement). */
    int s16() {
        int v = u16();
        return (v & 0x8000) != 0 ? v - 0x10000 : v;
    }

    /** Signed 32-bit (two's complement). */
    int s32() {
        return (int) u32();
    }

    byte[] take(int n) {
        require(n);
        byte[] out = Arrays.copyOfRange(data, pos, pos + n);
        pos += n;
        return out;
    }

    /**
     * Consume a variable-length item whose extension is controlled by the FX bit
     * (least-significant bit of each octet): keep reading octets while FX is set.
     * Used for items like I048/020 (Target Report Descriptor) whose content we do
     * not decode but must skip to stay byte-aligned for later items.
     */
    void skipFxExtended() {
        int octet;
        do {
            octet = u8();
        } while ((octet & 0x01) != 0);
    }

    private void require(int n) {
        if (pos + n > data.length) {
            throw new AsterixDecodeException(
                    "unexpected end of record: need %d byte(s) at offset %d but only %d remain"
                            .formatted(n, pos, data.length - pos));
        }
    }
}
