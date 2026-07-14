package de.lynxdigital.tracks.adapter.inmemory;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.port.TrackBus;
import de.lynxdigital.tracks.port.TrackListener;
import de.lynxdigital.tracks.port.TrackReader;
import de.lynxdigital.tracks.port.TrackWriter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A single-JVM {@link TrackBus} that dispatches every {@link TrackWriter#write} straight
 * to the listeners registered on the matching topic's {@link TrackReader}.
 *
 * <p>It deliberately has no QoS, no network and no threading: it exists so the domain
 * pipeline (replay - processor - recorder) can be wired end-to-end in one process for
 * the {@code LocalDemo} and for integration-style unit tests. The real cross-container
 * transport is {@code RtiTrackBus}.
 *
 * <p>Delivery is synchronous on the caller thread, which makes tests deterministic
 * (no waiting, no flakiness).
 */
public final class InMemoryTrackBus implements TrackBus {

    private final Map<String, CopyOnWriteArrayList<TrackListener>> listenersByTopic = new ConcurrentHashMap<>();

    @Override
    public TrackWriter writerFor(String topic) {
        listenersByTopic.computeIfAbsent(topic, t -> new CopyOnWriteArrayList<>());
        return new InMemoryWriter(topic);
    }

    @Override
    public TrackReader readerFor(String topic) {
        listenersByTopic.computeIfAbsent(topic, t -> new CopyOnWriteArrayList<>());
        return new InMemoryReader(topic);
    }

    @Override
    public void close() {
        listenersByTopic.clear();
    }

    private List<TrackListener> listeners(String topic) {
        return listenersByTopic.computeIfAbsent(topic, t -> new CopyOnWriteArrayList<>());
    }

    private final class InMemoryWriter implements TrackWriter {
        private final String topic;

        InMemoryWriter(String topic) {
            this.topic = topic;
        }

        @Override
        public void write(Track track) {
            for (TrackListener l : listeners(topic)) {
                l.onTrack(track);
            }
        }

        @Override
        public void dispose(TrackId id) {
            for (TrackListener l : listeners(topic)) {
                l.onDisposed(id);
            }
        }
    }

    private final class InMemoryReader implements TrackReader {
        private final String topic;

        InMemoryReader(String topic) {
            this.topic = topic;
        }

        @Override
        public Subscription subscribe(TrackListener listener) {
            listeners(topic).add(listener);
            return () -> listeners(topic).remove(listener);
        }
    }
}
