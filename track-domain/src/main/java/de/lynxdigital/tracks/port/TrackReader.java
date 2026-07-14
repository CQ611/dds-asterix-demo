package de.lynxdigital.tracks.port;

/**
 * Inbound port modelling a DDS {@code DataReader<Track>}.
 *
 * <p>Subscribing registers a {@link TrackListener} that is invoked for every
 * delivered sample. The returned {@link Subscription} detaches the listener,
 * analogous to deleting a {@code DataReader}.
 */
public interface TrackReader extends AutoCloseable {

    Subscription subscribe(TrackListener listener);

    /** Handle used to cancel a subscription. */
    interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    @Override
    default void close() {
        // optional
    }
}
