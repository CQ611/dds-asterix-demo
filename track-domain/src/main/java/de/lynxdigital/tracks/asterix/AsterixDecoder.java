package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Track;

/**
 * Decodes one {@link AsterixRecord} into a domain {@link Track}.
 *
 * <p>Implementations are category-specific ({@link Cat048Decoder}, {@link Cat062Decoder}).
 * A decoder is pure - given the same bytes it always yields the same track - which is
 * exactly what makes it straightforward to pin down with table-driven JUnit tests.
 */
public interface AsterixDecoder {

    /** ASTERIX category this decoder understands (e.g. 48). */
    int category();

    /** @throws AsterixDecodeException if the record is malformed or unsupported */
    Track decode(AsterixRecord record);
}
