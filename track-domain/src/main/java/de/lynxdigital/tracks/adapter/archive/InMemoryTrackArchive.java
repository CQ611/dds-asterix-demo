package de.lynxdigital.tracks.adapter.archive;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.service.TrackArchive;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** In-memory {@link TrackArchive} used by the local demo and for asserting recorded output. */
public final class InMemoryTrackArchive implements TrackArchive {

    private final List<Track> stored = new CopyOnWriteArrayList<>();

    @Override
    public void store(Track track) {
        stored.add(track);
    }

    /** Snapshot of everything recorded so far. */
    public List<Track> tracks() {
        return List.copyOf(stored);
    }

    public int size() {
        return stored.size();
    }
}
