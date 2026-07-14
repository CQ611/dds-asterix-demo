package de.lynxdigital.tracks.port;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;

/**
 * Outbound port modelling a DDS {@code DataWriter<Track>}.
 *
 * <p>Application services depend on this interface, never on RTI Connext types.
 * Two implementations exist:
 * <ul>
 *   <li>{@code InMemoryTrackWriter} - synchronous, used by the local demo and tests;</li>
 *   <li>{@code RtiTrackWriter} - wraps a real {@code TrackDataWriter} (built with {@code -Prti}).</li>
 * </ul>
 *
 * <p>In tests we hand services a Mockito mock of this port and assert on
 * {@code verify(writer).write(...)}, so service logic is validated with no broker,
 * no network and no multicast.
 */
public interface TrackWriter extends AutoCloseable {

    /**
     * Publish a track sample. Maps to {@code DataWriter.write()}; the instance key is
     * {@link Track#id()}.
     */
    void write(Track track);

    /**
     * Signal that a track no longer exists (aircraft landed / left coverage). Maps to
     * {@code DataWriter.dispose()}, which moves the DDS instance to state DISPOSED.
     * Only the key is needed - that is all DDS requires to identify the instance.
     */
    default void dispose(TrackId id) {
        // no-op for simple transports; overridden by the DDS adapter
    }

    @Override
    default void close() {
        // optional
    }
}
