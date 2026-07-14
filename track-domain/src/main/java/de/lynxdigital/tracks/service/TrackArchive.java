package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.model.Track;

/** Sink for persisted tracks. Kept as a port so the recorder can be tested with a mock. */
public interface TrackArchive extends AutoCloseable {

    void store(Track track);

    @Override
    default void close() {
    }
}
