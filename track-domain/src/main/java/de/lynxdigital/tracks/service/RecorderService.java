package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.port.TrackListener;

import java.util.concurrent.atomic.AtomicLong;

/**
 * The <b>archive</b> microservice's logic: subscribe to system tracks and persist every
 * sample to a {@link TrackArchive}. Kept thin, and writing through the archive port rather
 * than a concrete sink, so the backend stays swappable (in-memory for tests, CSV in
 * production).
 */
public final class RecorderService implements TrackListener {

    private final TrackArchive archive;
    private final AtomicLong recorded = new AtomicLong();

    public RecorderService(TrackArchive archive) {
        this.archive = archive;
    }

    @Override
    public void onTrack(Track track) {
        archive.store(track);
        recorded.incrementAndGet();
    }

    public long recordedCount() {
        return recorded.get();
    }
}
