package de.lynxdigital.tracks.config;

import de.lynxdigital.tracks.adapter.inmemory.InMemoryTrackBus;
import de.lynxdigital.tracks.port.TrackBus;

/**
 * Chooses the {@link TrackBus} implementation at runtime. The RTI adapter is loaded
 * reflectively so that {@code track-domain} and the service jars compile and test with
 * <em>no</em> dependency on RTI Connext; the {@code rti} implementation is only required
 * on the runtime classpath when {@code bus=rti} is actually selected.
 */
public final class BusFactory {

    private static final String RTI_BUS_CLASS = "de.lynxdigital.tracks.adapter.rti.RtiTrackBus";

    private BusFactory() {
    }

    public static TrackBus create(AppConfig config) {
        if ("rti".equalsIgnoreCase(config.busKind())) {
            return newRtiBus(config.domainId());
        }
        return new InMemoryTrackBus();
    }

    private static TrackBus newRtiBus(int domainId) {
        try {
            Class<?> clazz = Class.forName(RTI_BUS_CLASS);
            return (TrackBus) clazz.getConstructor(int.class).newInstance(domainId);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "bus=rti was requested but the RTI adapter is not available. Build the project "
                            + "with -Prti, set NDDSHOME, and put the RTI native libraries on "
                            + "java.library.path. Underlying error: " + e.getMessage(), e);
        }
    }
}
