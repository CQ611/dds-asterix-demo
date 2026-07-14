package de.lynxdigital.tracks.recorder;

import de.lynxdigital.tracks.Topics;
import de.lynxdigital.tracks.adapter.archive.CsvTrackArchive;
import de.lynxdigital.tracks.config.AppConfig;
import de.lynxdigital.tracks.config.BusFactory;
import de.lynxdigital.tracks.config.Shutdown;
import de.lynxdigital.tracks.port.TrackBus;
import de.lynxdigital.tracks.service.RecorderService;

import java.nio.file.Path;

/**
 * Archive microservice - a pure DDS subscriber. Records every {@code SystemTracks} sample
 * to a CSV file. Demonstrates a third, independently-deployable participant that joins the
 * same DDS domain and topic with no code change to the publishers.
 */
public final class RecorderMain {

    public static void main(String[] args) throws InterruptedException {
        AppConfig cfg = AppConfig.fromEnvironment();
        Path out = Path.of(System.getProperty("recording.file",
                System.getenv().getOrDefault("RECORDING_FILE", "recordings/system-tracks.csv")));

        System.out.printf("[recorder] bus=%s domain=%d topic=%s -> %s%n",
                cfg.busKind(), cfg.domainId(), Topics.SYSTEM_TRACKS, out.toAbsolutePath());

        Shutdown shutdown = Shutdown.install();
        RecorderService recorder = null;
        try (TrackBus bus = BusFactory.create(cfg);
             CsvTrackArchive archive = new CsvTrackArchive(out)) {
            recorder = new RecorderService(archive);
            bus.readerFor(Topics.SYSTEM_TRACKS).subscribe(recorder);

            System.out.println("[recorder] running; Ctrl-C to stop.");
            shutdown.await();
        } finally {
            if (recorder != null) {
                System.out.printf("[recorder] recorded %d samples%n", recorder.recordedCount());
            }
            // Releases the hook, which is blocking until the reader and CSV are closed.
            shutdown.cleanupComplete();
        }
    }
}
