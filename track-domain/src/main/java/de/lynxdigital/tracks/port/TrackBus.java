package de.lynxdigital.tracks.port;

/**
 * A named pub/sub channel - the abstraction of a DDS <em>Topic</em> within a Domain.
 *
 * <p>A bus hands out a {@link TrackWriter} and {@link TrackReader} bound to one topic
 * name. Concrete buses:
 * <ul>
 *   <li>{@code InMemoryTrackBus} - single-JVM dispatch used by {@code LocalDemo} and tests;</li>
 *   <li>{@code RtiTrackBus} - a real DDS {@code DomainParticipant} + {@code Topic} (profile {@code rti}).</li>
 * </ul>
 *
 * <p>{@link de.lynxdigital.tracks.config.BusFactory} selects the implementation at
 * runtime, so the same service jar runs locally in-memory or over Connext in a container.
 */
public interface TrackBus extends AutoCloseable {

    /** @return a writer for the given topic (DDS {@code create_datawriter} on that Topic). */
    TrackWriter writerFor(String topic);

    /** @return a reader for the given topic (DDS {@code create_datareader} on that Topic). */
    TrackReader readerFor(String topic);

    @Override
    void close();
}
