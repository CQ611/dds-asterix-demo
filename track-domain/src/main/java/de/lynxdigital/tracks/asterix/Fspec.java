package de.lynxdigital.tracks.asterix;

import java.util.BitSet;

/**
 * The ASTERIX <em>Field Specification</em> that prefixes every record.
 *
 * <p>It is a sequence of octets; in each octet the seven most-significant bits flag
 * the presence of the next seven Field Reference Numbers (FRNs, in UAP order) and the
 * least-significant bit (FX) indicates whether another FSPEC octet follows. So octet 1
 * covers FRN 1-7, octet 2 covers FRN 8-14, and so on.
 */
final class Fspec {

    private final BitSet present = new BitSet();

    private Fspec() {
    }

    static Fspec readFrom(ByteCursor cursor) {
        Fspec fspec = new Fspec();
        int frnBase = 0;
        boolean more = true;
        while (more) {
            int octet = cursor.u8();
            for (int bit = 0; bit < 7; bit++) {
                // bit 0 here == MSB == FRN (frnBase + 1)
                boolean set = (octet & (0x80 >> bit)) != 0;
                if (set) {
                    fspec.present.set(frnBase + bit + 1);
                }
            }
            more = (octet & 0x01) != 0; // FX
            frnBase += 7;
        }
        return fspec;
    }

    boolean has(int frn) {
        return present.get(frn);
    }

    int highestFrn() {
        return present.length() - 1;
    }
}
