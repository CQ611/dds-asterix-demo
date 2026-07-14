package de.lynxdigital.tracks.model;

/**
 * Identity of a track. This is the DDS <em>instance key</em>: on the wire the
 * corresponding IDL field is annotated {@code @key}, so DDS treats every distinct
 * {@code trackNumber} as its own lifecycle-managed instance (NEW / ALIVE / DISPOSED).
 *
 * @param trackNumber the surveillance track number: ASTERIX I062/040 for system tracks, or
 *                    I048/161 for radar plots. A CAT048 plot that carries no track number
 *                    falls back to its 24-bit ICAO aircraft address (I048/220); a plot with
 *                    neither cannot be keyed and is rejected by the decoder.
 */
public record TrackId(int trackNumber) implements Comparable<TrackId> {

    public TrackId {
        if (trackNumber < 0) {
            throw new IllegalArgumentException("track number must be >= 0: " + trackNumber);
        }
    }

    public static TrackId of(int trackNumber) {
        return new TrackId(trackNumber);
    }

    @Override
    public int compareTo(TrackId o) {
        return Integer.compare(this.trackNumber, o.trackNumber);
    }

    @Override
    public String toString() {
        return "TRK-" + trackNumber;
    }
}
