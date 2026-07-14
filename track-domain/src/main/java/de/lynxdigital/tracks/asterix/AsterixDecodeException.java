package de.lynxdigital.tracks.asterix;

/** Thrown when an ASTERIX record is malformed or uses items the decoder does not support. */
public class AsterixDecodeException extends RuntimeException {
    public AsterixDecodeException(String message) {
        super(message);
    }
}
