package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.asterix.AsterixDecodeException;
import de.lynxdigital.tracks.asterix.AsterixRecord;
import de.lynxdigital.tracks.asterix.DecoderRegistry;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.port.TrackWriter;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The <b>publisher</b> microservice's logic: decode a sequence of ASTERIX records to
 * {@link Track}s and publish them on a {@link TrackWriter} (a DDS {@code DataWriter} in
 * production), honouring the original inter-sample timing via a {@link ReplayPacer}.
 *
 * <p>Records that fail to decode are skipped and reported, so one malformed plot never
 * halts the feed. All collaborators are injected, which is what lets the tests drive this
 * with a Mockito-mocked writer and {@link ReplayPacer#NONE}.
 */
public final class ReplayService {

    /** Outcome of a replay run. */
    public record ReplayStats(int published, int skipped) {
        public int total() {
            return published + skipped;
        }
    }

    private final DecoderRegistry decoders;
    private final TrackWriter writer;
    private final ReplayPacer pacer;
    private final Consumer<AsterixDecodeException> onError;

    public ReplayService(DecoderRegistry decoders, TrackWriter writer, ReplayPacer pacer) {
        this(decoders, writer, pacer, e -> { });
    }

    public ReplayService(DecoderRegistry decoders, TrackWriter writer, ReplayPacer pacer,
                         Consumer<AsterixDecodeException> onError) {
        this.decoders = decoders;
        this.writer = writer;
        this.pacer = pacer;
        this.onError = onError;
    }

    public ReplayStats replay(List<AsterixRecord> records) {
        return replay(records, () -> true);
    }

    /**
     * Replay until the feed is exhausted or {@code keepGoing} returns false, so a service can
     * abort a long feed promptly on shutdown instead of finishing it first.
     */
    public ReplayStats replay(List<AsterixRecord> records, BooleanSupplier keepGoing) {
        int published = 0;
        int skipped = 0;
        Track previous = null;
        for (AsterixRecord record : records) {
            if (!keepGoing.getAsBoolean()) {
                break;
            }
            Track track;
            try {
                track = decoders.decode(record);
            } catch (AsterixDecodeException e) {
                skipped++;
                onError.accept(e);
                continue;
            }
            pacer.paceBefore(previous, track);
            writer.write(track);
            previous = track;
            published++;
        }
        return new ReplayStats(published, skipped);
    }
}
