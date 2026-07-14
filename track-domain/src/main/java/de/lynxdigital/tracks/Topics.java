package de.lynxdigital.tracks;

/**
 * DDS topic names shared across services. In DDS a topic is a typed, named channel
 * within a domain; publishers and subscribers rendezvous purely by matching topic
 * name + type + compatible QoS (no broker, no central config).
 */
public final class Topics {

    /** Raw sensor reports as produced by the replay service (CAT048/CAT062 decoded to Track). */
    public static final String RAW_TRACKS = "RawTracks";

    /** Correlated / de-duplicated system tracks published by the processor. */
    public static final String SYSTEM_TRACKS = "SystemTracks";

    private Topics() {
    }
}
