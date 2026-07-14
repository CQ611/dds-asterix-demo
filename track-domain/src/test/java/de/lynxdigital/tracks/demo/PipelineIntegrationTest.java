package de.lynxdigital.tracks.demo;

import de.lynxdigital.tracks.Topics;
import de.lynxdigital.tracks.adapter.archive.InMemoryTrackArchive;
import de.lynxdigital.tracks.adapter.inmemory.InMemoryTrackBus;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.port.TrackWriter;
import de.lynxdigital.tracks.service.RecorderService;
import de.lynxdigital.tracks.service.TrackCorrelator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end test of the whole pipeline (replay -> correlate -> record) over the in-memory
 * bus, driven by real ASTERIX bytes decoded from {@link ScenarioData}. Proves the two
 * showcase behaviours emerge from the composed services, not just in isolation.
 */
class PipelineIntegrationTest {

    @Test
    void replayThroughProcessorToRecorderShowsFusionAndFailover() {
        List<Track> recorded;

        // Held in try-with-resources exactly as the service mains hold it: a TrackBus owns a
        // DDS participant in production, and releasing it is part of the contract under test.
        try (InMemoryTrackBus bus = new InMemoryTrackBus()) {
            // The scenario spans ~10s of surveillance time but replays instantly here, so the
            // correlator is driven by a simulated clock advanced to each sample's time-of-day.
            // Production wires it to System::nanoTime instead.
            AtomicLong simNanos = new AtomicLong();
            TrackWriter systemWriter = bus.writerFor(Topics.SYSTEM_TRACKS);
            bus.readerFor(Topics.RAW_TRACKS)
                    .subscribe(new TrackCorrelator(systemWriter, 1.5, 60.0, simNanos::get));

            InMemoryTrackArchive archive = new InMemoryTrackArchive();
            bus.readerFor(Topics.SYSTEM_TRACKS).subscribe(new RecorderService(archive));

            TrackWriter rawWriter = bus.writerFor(Topics.RAW_TRACKS);
            for (Track t : ScenarioData.mergedDecodedFeed()) {
                simNanos.set((long) (t.timeOfDaySec() * 1_000_000_000L));
                rawWriter.write(t);
            }
            recorded = archive.tracks();
        }

        assertThat(recorded).isNotEmpty();

        // Fusion: the CAT062 callsign is carried onto every republished sample.
        assertThat(recorded).allSatisfy(t -> assertThat(t.callsign()).isEqualTo("DLH123"));

        // All samples concern the same keyed instance.
        assertThat(recorded).allSatisfy(t -> assertThat(t.id().trackNumber()).isEqualTo(3001));

        // Ownership: the primary radar (strength 30) owns early, the backup (20) owns at the end.
        assertThat(recorded).anySatisfy(t -> assertThat(t.sourceStrength()).isEqualTo(30));
        Track last = recorded.get(recorded.size() - 1);
        assertThat(last.source()).isEqualTo(TrackSource.RADAR_CAT048);
        assertThat(last.sourceStrength()).isEqualTo(20);
    }
}
