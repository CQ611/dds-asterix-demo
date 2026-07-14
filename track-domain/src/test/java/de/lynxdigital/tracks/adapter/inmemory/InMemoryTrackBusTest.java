package de.lynxdigital.tracks.adapter.inmemory;

import de.lynxdigital.tracks.TestTracks;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.port.TrackListener;
import de.lynxdigital.tracks.port.TrackReader;
import de.lynxdigital.tracks.port.TrackWriter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryTrackBusTest {

    private static final String TOPIC = "T";

    @Test
    void deliversWritesToAllSubscribers() {
        InMemoryTrackBus bus = new InMemoryTrackBus();
        List<Track> a = new ArrayList<>();
        List<Track> b = new ArrayList<>();
        bus.readerFor(TOPIC).subscribe(a::add);
        bus.readerFor(TOPIC).subscribe(b::add);

        Track t = TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC");
        bus.writerFor(TOPIC).write(t);

        assertThat(a).containsExactly(t);
        assertThat(b).containsExactly(t);
    }

    @Test
    void isolatesTopics() {
        InMemoryTrackBus bus = new InMemoryTrackBus();
        List<Track> other = new ArrayList<>();
        bus.readerFor("other").subscribe(other::add);

        bus.writerFor(TOPIC).write(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC"));

        assertThat(other).isEmpty();
    }

    @Test
    void unsubscribeStopsDelivery() {
        InMemoryTrackBus bus = new InMemoryTrackBus();
        List<Track> received = new ArrayList<>();
        TrackReader.Subscription sub = bus.readerFor(TOPIC).subscribe(received::add);
        TrackWriter writer = bus.writerFor(TOPIC);

        writer.write(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC"));
        sub.close();
        writer.write(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 1.0, 30, "ABC"));

        assertThat(received).hasSize(1);
    }

    @Test
    void disposeReachesListenersAsDisposed() {
        InMemoryTrackBus bus = new InMemoryTrackBus();
        List<TrackId> disposed = new ArrayList<>();
        bus.readerFor(TOPIC).subscribe(new TrackListener() {
            @Override public void onTrack(Track track) { }
            @Override public void onDisposed(TrackId id) { disposed.add(id); }
        });

        bus.writerFor(TOPIC).dispose(TrackId.of(1));

        assertThat(disposed).containsExactly(TrackId.of(1));
    }
}
