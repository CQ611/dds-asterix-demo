package de.lynxdigital.tracks.port;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;

/**
 * Callback for delivered track samples. Mirrors the essentials of a DDS
 * {@code DataReaderListener.on_data_available(...)} loop, reduced to the two
 * events our services care about.
 */
@FunctionalInterface
public interface TrackListener {

    void onTrack(Track track);

    /**
     * A writer disposed the instance (maps to DDS {@code NOT_ALIVE_DISPOSED}).
     *
     * <p>This deliberately carries only the {@link TrackId}, not a {@link Track}: DDS delivers
     * a dispose notification with {@code valid_data == false}, where <em>only the key fields
     * are meaningful</em> and the rest of the sample is unset. Passing a whole Track here would
     * invite callers to read position/velocity that never existed.
     */
    default void onDisposed(TrackId id) {
        // default: ignore
    }
}
