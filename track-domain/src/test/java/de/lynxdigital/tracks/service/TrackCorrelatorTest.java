package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.TestTracks;
import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.port.TrackWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TrackCorrelatorTest {

    private static final double DEADLINE_SEC = 1.5;
    private static final double RETENTION_SEC = 15.0;

    /** Controllable monotonic clock: no sleeping, fully deterministic. */
    private static final class FakeClock {
        private long nanos;
        long get() {
            return nanos;
        }
        void advanceSeconds(double seconds) {
            nanos += (long) (seconds * TimeUnit.SECONDS.toNanos(1));
        }
    }

    private final FakeClock clock = new FakeClock();

    @Mock
    private TrackWriter output;

    @Captor
    private ArgumentCaptor<Track> published;

    private TrackCorrelator correlator() {
        return new TrackCorrelator(output, DEADLINE_SEC, RETENTION_SEC, clock::get);
    }

    @Test
    @DisplayName("EXCLUSIVE ownership: the strongest sensor wins, weaker samples are dropped")
    void strongerSourceWinsWhileAlive() {
        TrackCorrelator c = correlator();

        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC"));
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 0.0, 20, "ABC")); // weaker -> dropped

        verify(output, times(1)).write(published.capture());
        assertThat(published.getValue().sourceId()).isEqualTo(TestTracks.PRIMARY_RADAR);
    }

    @Test
    @DisplayName("ties do not flip: an equal-strength rival never displaces the incumbent owner")
    void equalStrengthRivalDoesNotStealOwnership() {
        TrackCorrelator c = correlator();

        // SDPS owns first; the primary radar reports the same instance at the SAME strength.
        c.onTrack(TestTracks.system(1, 0.0, 30, "DLH123"));
        clock.advanceSeconds(0.1);
        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.1, 30, "DLH123"));
        clock.advanceSeconds(0.1);
        c.onTrack(TestTracks.system(1, 0.2, 30, "DLH123"));

        // Only the SDPS samples are republished - real Connext keeps a stable owner on ties.
        verify(output, times(2)).write(published.capture());
        assertThat(published.getAllValues())
                .extracting(Track::source)
                .containsExactly(TrackSource.SDPS_CAT062, TrackSource.SDPS_CAT062);
    }

    @Test
    @DisplayName("a strictly stronger sensor preempts the owner immediately")
    void strictlyStrongerPreempts() {
        TrackCorrelator c = correlator();

        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 0.0, 20, "ABC"));
        clock.advanceSeconds(0.1);
        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.1, 30, "ABC")); // 30 > 20

        verify(output, times(2)).write(published.capture());
        assertThat(published.getAllValues())
                .extracting(Track::sourceStrength)
                .containsExactly(20, 30);
    }

    @Test
    @DisplayName("ownership fails over to the backup once the primary misses its deadline")
    void failsOverAfterDeadline() {
        TrackCorrelator c = correlator();

        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC")); // primary owns

        clock.advanceSeconds(1.0);                                                // within deadline
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 1.0, 20, "ABC"));  // still dropped

        clock.advanceSeconds(1.0);                                                // now 2.0s > 1.5s
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 2.0, 20, "ABC"));  // failover

        verify(output, times(2)).write(published.capture());
        assertThat(published.getAllValues())
                .extracting(Track::sourceStrength)
                .containsExactly(30, 20);
    }

    @Test
    @DisplayName("failover survives a replay loop restarting time-of-day at zero")
    void failoverUsesWallClockNotTimeOfDay() {
        TrackCorrelator c = correlator();

        // Owner reports late in the feed...
        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 10.0, 30, "ABC"));
        // ...then the feed loops and the backup reports with a LOWER time-of-day.
        clock.advanceSeconds(2.0); // real elapsed time exceeds the deadline
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 0.0, 20, "ABC"));

        // Time-of-day went backwards (0.0 - 10.0 < 0); only a real clock gets this right.
        verify(output, times(2)).write(published.capture());
        assertThat(published.getAllValues().get(1).sourceStrength()).isEqualTo(20);
    }

    @Test
    @DisplayName("callsign fusion: a cached callsign is carried onto later blank-callsign plots")
    void fusesCallsignFromEarlierSample() {
        TrackCorrelator c = correlator();

        c.onTrack(TestTracks.system(1, 0.0, 30, "DLH123"));                       // CAT062 has it
        clock.advanceSeconds(2.0);                                                // SDPS goes stale
        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 1.0, 30, ""));    // radar lacks it

        verify(output, times(2)).write(published.capture());
        Track fused = published.getAllValues().get(1);
        assertThat(fused.source()).isEqualTo(TrackSource.RADAR_CAT048);
        assertThat(fused.callsign()).isEqualTo("DLH123");
    }

    @Test
    void disposeClearsOwnershipAndForwardsDispose() {
        TrackCorrelator c = correlator();
        Track primary = TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC");

        c.onTrack(primary);
        c.onDisposed(TrackId.of(1));
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 1, 0.1, 20, "ABC")); // owner cleared

        verify(output).dispose(TrackId.of(1));
        verify(output, times(2)).write(published.capture());
        assertThat(published.getAllValues().get(1).sourceStrength()).isEqualTo(20);
    }

    @Test
    void independentTracksDoNotAffectEachOther() {
        TrackCorrelator c = correlator();

        c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 0.0, 30, "ABC"));
        c.onTrack(TestTracks.radar(TestTracks.BACKUP_RADAR, 2, 0.0, 20, "XYZ")); // different key

        verify(output, times(2)).write(org.mockito.ArgumentMatchers.any());
        verify(output, never()).dispose(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("per-track state is evicted once a track goes quiet, so memory stays bounded")
    void evictsStaleInstances() {
        TrackCorrelator c = correlator();

        // Enough distinct tracks to trigger a sweep (every 512 accepted samples).
        for (int i = 0; i < 600; i++) {
            c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, i, 0.0, 30, "ABC"));
        }
        assertThat(c.trackedInstances()).isGreaterThan(0);

        // All of them fall silent for well over the retention window, then one new track arrives
        // and triggers the next sweep.
        clock.advanceSeconds(RETENTION_SEC + 1);
        for (int i = 0; i < 512; i++) {
            c.onTrack(TestTracks.radar(TestTracks.PRIMARY_RADAR, 9000, 0.0, 30, "ABC"));
        }

        assertThat(c.trackedInstances()).isEqualTo(1); // only the still-active track remains
    }
}
