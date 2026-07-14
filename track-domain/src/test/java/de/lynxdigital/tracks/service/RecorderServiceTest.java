package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.TestTracks;
import de.lynxdigital.tracks.model.Track;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RecorderServiceTest {

    @Mock
    private TrackArchive archive;

    @Test
    void storesEverySampleAndCounts() {
        RecorderService recorder = new RecorderService(archive);
        Track a = TestTracks.system(1, 0.0, 30, "ABC");
        Track b = TestTracks.system(1, 1.0, 30, "ABC");

        recorder.onTrack(a);
        recorder.onTrack(b);

        InOrder inOrder = inOrder(archive);
        inOrder.verify(archive).store(a);
        inOrder.verify(archive).store(b);
        assertThat(recorder.recordedCount()).isEqualTo(2);
    }

    @Test
    void freshRecorderHasNothing() {
        assertThat(new RecorderService(archive).recordedCount()).isZero();
        verify(archive, org.mockito.Mockito.never()).store(org.mockito.ArgumentMatchers.any());
    }
}
