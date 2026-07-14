package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.asterix.AsterixDecodeException;
import de.lynxdigital.tracks.asterix.AsterixEncoder;
import de.lynxdigital.tracks.asterix.AsterixRecord;
import de.lynxdigital.tracks.asterix.DecoderRegistry;
import de.lynxdigital.tracks.asterix.RadarSite;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.port.TrackWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReplayServiceTest {

    private final DecoderRegistry decoders =
            DecoderRegistry.withDefaults(new RadarSite(25, 10, 50.0, 10.0, 30));

    @Mock
    private TrackWriter writer;

    @Captor
    private ArgumentCaptor<Track> trackCaptor;

    private AsterixRecord plot(double tod, int track, String callsign) {
        return AsterixEncoder.cat048(25, 10, tod, 40.0, 90.0, 35_000,
                "3C4B26", callsign, track, 450, 90);
    }

    @Test
    void publishesEveryDecodedTrackInOrder() {
        List<AsterixRecord> records = List.of(
                plot(0.0, 100, "AAA"),
                plot(1.0, 100, "AAA"),
                plot(2.0, 100, "AAA"));

        var stats = new ReplayService(decoders, writer, ReplayPacer.NONE).replay(records);

        assertThat(stats.published()).isEqualTo(3);
        assertThat(stats.skipped()).isZero();

        verify(writer, times(3)).write(trackCaptor.capture());
        assertThat(trackCaptor.getAllValues())
                .extracting(t -> t.timeOfDaySec())
                .containsExactly(0.0, 1.0, 2.0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void skipsUndecodableRecordsAndReportsThem() {
        Consumer<AsterixDecodeException> onError = org.mockito.Mockito.mock(Consumer.class);
        // FSPEC 0x02 selects the unsupported I048/130 -> forces a decode failure.
        AsterixRecord bad = new AsterixRecord(48, new byte[]{0x02});
        List<AsterixRecord> records = List.of(plot(0.0, 100, "AAA"), bad, plot(1.0, 100, "AAA"));

        var stats = new ReplayService(decoders, writer, ReplayPacer.NONE, onError).replay(records);

        assertThat(stats.published()).isEqualTo(2);
        assertThat(stats.skipped()).isEqualTo(1);
        verify(writer, times(2)).write(org.mockito.ArgumentMatchers.any());
        verify(onError, times(1)).accept(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void emptyFeedPublishesNothing() {
        var stats = new ReplayService(decoders, writer, ReplayPacer.NONE).replay(List.of());

        assertThat(stats.total()).isZero();
        verify(writer, never()).write(org.mockito.ArgumentMatchers.any());
    }
}
