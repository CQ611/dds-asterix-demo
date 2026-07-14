package de.lynxdigital.tracks.replay;

import de.lynxdigital.tracks.Topics;
import de.lynxdigital.tracks.asterix.AsterixRecord;
import de.lynxdigital.tracks.asterix.AsterixSampleReader;
import de.lynxdigital.tracks.asterix.DecoderRegistry;
import de.lynxdigital.tracks.config.AppConfig;
import de.lynxdigital.tracks.config.BusFactory;
import de.lynxdigital.tracks.config.Shutdown;
import de.lynxdigital.tracks.port.TrackBus;
import de.lynxdigital.tracks.port.TrackWriter;
import de.lynxdigital.tracks.service.ReplayPacer;
import de.lynxdigital.tracks.service.ReplayService;

import java.nio.file.Path;
import java.util.List;

/**
 * Publisher microservice. Decodes an ASTERIX hex sample and publishes the resulting
 * {@code Track}s on the {@code RawTracks} DDS topic, honouring the original timing. The
 * feed loops so late-joining subscribers still see traffic. One instance represents one
 * sensor - run two with different {@code RADAR_STRENGTH} to demonstrate ownership failover.
 *
 * <p>Configure via {@code -D}/env (see {@link AppConfig}); typically {@code bus=rti} in a
 * container, and {@code SAMPLE_FILE} pointing at one of the generated feeds.
 */
public final class ReplayMain {

    public static void main(String[] args) throws Exception {
        AppConfig cfg = AppConfig.fromEnvironment();
        if (cfg.sampleFile() == null) {
            System.err.println("Set -Dsample.file=/path/to/feed.ast.hex (or SAMPLE_FILE).");
            System.exit(2);
        }

        List<AsterixRecord> records = AsterixSampleReader.readHexFile(Path.of(cfg.sampleFile()));
        DecoderRegistry decoders = DecoderRegistry.withDefaults(cfg.radarSite());

        System.out.printf("[replay] bus=%s domain=%d strength=%d speed=%.1f file=%s (%d records)%n",
                cfg.busKind(), cfg.domainId(), cfg.radarSite().ownershipStrength(),
                cfg.replaySpeed(), cfg.sampleFile(), records.size());

        Shutdown shutdown = Shutdown.install();
        try (TrackBus bus = BusFactory.create(cfg)) {
            TrackWriter writer = bus.writerFor(Topics.RAW_TRACKS);
            ReplayService replay = new ReplayService(decoders, writer, ReplayPacer.wallClock(cfg.replaySpeed()),
                    e -> System.err.println("[replay] skipped bad record: " + e.getMessage()));

            long loop = 0;
            while (shutdown.running()) {
                ReplayService.ReplayStats stats = replay.replay(records, shutdown::running);
                System.out.printf("[replay] loop %d done: published=%d skipped=%d%n",
                        ++loop, stats.published(), stats.skipped());
                shutdown.sleep(1000);
            }
        } finally {
            // Let the shutdown hook return only once the participant is really gone.
            shutdown.cleanupComplete();
        }
    }
}
