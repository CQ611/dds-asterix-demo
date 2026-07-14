package de.lynxdigital.tracks.asterix;

import java.util.Arrays;
import java.util.HexFormat;

/**
 * One raw ASTERIX record: its category and the record body (FSPEC + data items),
 * i.e. the bytes of a data block <em>after</em> the 1-byte CAT and 2-byte LEN header.
 *
 * @param category ASTERIX category number (e.g. 48 or 62)
 * @param body     record bytes starting at the FSPEC
 */
public record AsterixRecord(int category, byte[] body) {

    public AsterixRecord {
        if (category < 0 || category > 255) {
            throw new IllegalArgumentException("category out of range: " + category);
        }
        body = body.clone(); // defensive copy - records should stay immutable
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public String toHex() {
        return HexFormat.of().withUpperCase().formatHex(body);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AsterixRecord r
                && r.category == category
                && Arrays.equals(r.body, body);
    }

    @Override
    public int hashCode() {
        return 31 * category + Arrays.hashCode(body);
    }

    @Override
    public String toString() {
        return "AsterixRecord(CAT%03d, %d bytes)".formatted(category, body.length);
    }
}
