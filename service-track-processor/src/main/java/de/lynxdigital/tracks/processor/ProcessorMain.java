package de.lynxdigital.tracks.processor;

import de.lynxdigital.tracks.Topics;
import de.lynxdigital.tracks.config.AppConfig;
import de.lynxdigital.tracks.config.BusFactory;
import de.lynxdigital.tracks.config.Shutdown;
import de.lynxdigital.tracks.port.TrackBus;
import de.lynxdigital.tracks.port.TrackWriter;
import de.lynxdigital.tracks.service.TrackCorrelator;

/**
 * Correlator microservice. Subscribes to {@code RawTracks}, applies EXCLUSIVE-ownership
 * selection and callsign fusion in {@link TrackCorrelator}, and republishes the winning
 * samples on {@code SystemTracks}. Both a DDS subscriber and a DDS publisher in one
 * participant - the classic "processing" node in a DDS data-flow.
 */
public final class ProcessorMain {

    public static void main(String[] args) throws InterruptedException {
        AppConfig cfg = AppConfig.fromEnvironment();
        System.out.printf("[processor] bus=%s domain=%d ownerDeadline=%.1fs %s -> %s%n",
                cfg.busKind(), cfg.domainId(), cfg.ownerDeadlineSec(),
                Topics.RAW_TRACKS, Topics.SYSTEM_TRACKS);

        Shutdown shutdown = Shutdown.install();
        try (TrackBus bus = BusFactory.create(cfg)) {
            TrackWriter out = bus.writerFor(Topics.SYSTEM_TRACKS);
            TrackCorrelator correlator = new TrackCorrelator(out, cfg.ownerDeadlineSec());
            bus.readerFor(Topics.RAW_TRACKS).subscribe(correlator);

            System.out.println("[processor] running; Ctrl-C to stop.");
            shutdown.await();
        } finally {
            // The hook blocks until this fires, so the participant is deleted before the JVM halts.
            shutdown.cleanupComplete();
        }
    }
}
