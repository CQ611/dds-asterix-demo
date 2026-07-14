package de.lynxdigital.tracks.demo;

import de.lynxdigital.tracks.Topics;
import de.lynxdigital.tracks.adapter.archive.InMemoryTrackArchive;
import de.lynxdigital.tracks.adapter.inmemory.InMemoryTrackBus;
import de.lynxdigital.tracks.model.Track;
import java.util.concurrent.atomic.AtomicLong;
import de.lynxdigital.tracks.port.TrackWriter;
import de.lynxdigital.tracks.service.RecorderService;
import de.lynxdigital.tracks.service.TrackCorrelator;

/**
 * Runs the whole replay - process - record pipeline in a single JVM over the
 * {@link InMemoryTrackBus}, with no DDS on the classpath. It proves the domain end-to-end
 * and prints a table that visibly shows (a) callsign fusion and (b) ownership failover from
 * the primary to the backup radar once the primary goes silent.
 *
 * <p>Run: {@code scripts/demo.sh}
 */
public final class LocalDemo {

    private static final double OWNER_DEADLINE_SEC = 1.5;

    public static void main(String[] args) {
        try (InMemoryTrackBus bus = new InMemoryTrackBus()) {
            // The scenario covers ~10s of surveillance time but is replayed instantly, so the
            // correlator runs on a simulated clock advanced to each sample's time-of-day.
            // The real services wire it to System::nanoTime (see TrackCorrelator).
            AtomicLong simNanos = new AtomicLong();

            // Processor: RawTracks -> (ownership + fusion) -> SystemTracks
            TrackWriter systemWriter = bus.writerFor(Topics.SYSTEM_TRACKS);
            TrackCorrelator processor =
                    new TrackCorrelator(systemWriter, OWNER_DEADLINE_SEC, 60.0, simNanos::get);
            bus.readerFor(Topics.RAW_TRACKS).subscribe(processor);

            // Recorder: SystemTracks -> archive
            InMemoryTrackArchive archive = new InMemoryTrackArchive();
            bus.readerFor(Topics.SYSTEM_TRACKS).subscribe(new RecorderService(archive));

            // Replay: publish decoded ASTERIX tracks onto RawTracks (synchronous dispatch)
            TrackWriter rawWriter = bus.writerFor(Topics.RAW_TRACKS);
            var feed = ScenarioData.mergedDecodedFeed();
            System.out.printf("Replaying %d ASTERIX-decoded samples through the pipeline...%n%n",
                    feed.size());
            for (Track t : feed) {
                simNanos.set((long) (t.timeOfDaySec() * 1_000_000_000L));
                rawWriter.write(t);
            }

            printArchive(archive);
        }
    }

    private static void printArchive(InMemoryTrackArchive archive) {
        System.out.println("Recorded SYSTEM tracks (what a downstream display would see):");
        System.out.println("  t(s)  track   source        strength  callsign  position");
        System.out.println("  ----  ------  ------------  --------  --------  ------------------");
        for (Track t : archive.tracks()) {
            System.out.printf("  %4.1f  %-6d  %-12s  %8d  %-8s  %.4f, %.4f%n",
                    t.timeOfDaySec(),
                    t.id().trackNumber(),
                    t.source(),
                    t.sourceStrength(),
                    t.callsignOpt().orElse("-"),
                    t.position().latitudeDeg(),
                    t.position().longitudeDeg());
        }
        System.out.printf("%n%d samples recorded. One owner at a time - no duplicate timestamps:%n"
                + "  SDPS(30) owns, then the primary radar(30) takes over once the SDPS goes quiet,%n"
                + "  then the backup(20) takes over when the primary stops at t=5s.%n"
                + "The callsign from CAT062 is fused onto the radar plots, which carry none.%n",
                archive.size());
    }
}
