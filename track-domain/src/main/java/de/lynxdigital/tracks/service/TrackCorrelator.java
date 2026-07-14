package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.port.TrackListener;
import de.lynxdigital.tracks.port.TrackWriter;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * The <b>processor</b> microservice's logic: subscribe to raw sensor tracks, pick a single
 * authoritative sample per track and republish it as a system track.
 *
 * <p>It emulates DDS {@code OWNERSHIP = EXCLUSIVE} at application level so the behaviour is
 * unit-testable without a broker. The rules match Connext's:
 * <ul>
 *   <li>the first sensor to report an instance becomes its <b>owner</b>;</li>
 *   <li>the owner keeps ownership while it keeps reporting - <b>ties do not flip</b>, a rival
 *       of <em>equal</em> strength never displaces the incumbent;</li>
 *   <li>a <b>strictly stronger</b> sensor preempts the owner immediately;</li>
 *   <li>if the owner goes silent for longer than {@code ownerDeadline} (its DDS
 *       {@code DEADLINE}/{@code LIVELINESS} would expire), the next sensor to report takes
 *       over - the redundant-radar handover.</li>
 * </ul>
 *
 * <p>Ownership is tracked per {@link SourceId} (the ASTERIX SAC/SIC), which is the domain's
 * stand-in for the owning DataWriter that Connext would track internally.
 *
 * <p><b>Time</b> comes from an injected {@link LongSupplier} of nanoseconds, not from the
 * samples' time-of-day. Time-of-day is unusable as a clock here: it restarts whenever a replay
 * loops and wraps at midnight, which would make elapsed times go negative and silently disable
 * failover. Tests inject a fake clock, so they stay deterministic without sleeping.
 *
 * <p>It also performs a small <b>fusion</b> step: radar plots often lack a callsign, so the
 * last known callsign for a track (typically from a CAT062 sample) is carried onto later
 * samples that are missing it.
 *
 * <p>Per-instance state is evicted once a track has not been heard from for
 * {@code retention} (default 10x the deadline), so a long-running processor does not grow
 * without bound on feeds where tracks are never explicitly disposed.
 */
public final class TrackCorrelator implements TrackListener {

    /** Sweep for stale instances every N accepted samples, to keep the common path O(1). */
    private static final int SWEEP_INTERVAL = 512;
    private static final long DEFAULT_RETENTION_FACTOR = 10;

    private record Owner(SourceId sourceId, int strength, long lastSeenNanos) { }

    private final TrackWriter output;
    private final long ownerDeadlineNanos;
    private final long retentionNanos;
    private final LongSupplier clockNanos;
    private final Map<TrackId, Owner> owners = new HashMap<>();
    private final Map<TrackId, String> lastCallsign = new HashMap<>();
    private int sinceSweep;

    /** Production constructor: real monotonic clock, retention = 10x the deadline. */
    public TrackCorrelator(TrackWriter output, double ownerDeadlineSec) {
        this(output, ownerDeadlineSec, ownerDeadlineSec * DEFAULT_RETENTION_FACTOR, System::nanoTime);
    }

    /**
     * @param ownerDeadlineSec silence after which the owner loses ownership
     * @param retentionSec     silence after which per-track state is forgotten entirely
     * @param clockNanos       monotonic nanosecond source ({@code System::nanoTime} in production)
     */
    public TrackCorrelator(TrackWriter output, double ownerDeadlineSec, double retentionSec,
                           LongSupplier clockNanos) {
        this.output = output;
        this.ownerDeadlineNanos = (long) (ownerDeadlineSec * TimeUnit.SECONDS.toNanos(1));
        this.retentionNanos = (long) (retentionSec * TimeUnit.SECONDS.toNanos(1));
        this.clockNanos = clockNanos;
    }

    @Override
    public void onTrack(Track incoming) {
        long now = clockNanos.getAsLong();
        if (!accept(incoming, now)) {
            return;
        }
        output.write(fuse(incoming));
        if (++sinceSweep >= SWEEP_INTERVAL) {
            sinceSweep = 0;
            evictStale(now);
        }
    }

    @Override
    public void onDisposed(TrackId id) {
        owners.remove(id);
        lastCallsign.remove(id);
        output.dispose(id);
    }

    private boolean accept(Track incoming, long now) {
        Owner current = owners.get(incoming.id());
        boolean win =
                current == null                                              // nobody owns it yet
                || current.sourceId().equals(incoming.sourceId())            // the owner refreshing
                || incoming.sourceStrength() > current.strength()            // strictly stronger preempts
                || (now - current.lastSeenNanos()) > ownerDeadlineNanos;     // owner went silent
        if (win) {
            owners.put(incoming.id(),
                    new Owner(incoming.sourceId(), incoming.sourceStrength(), now));
        }
        return win;
    }

    private Track fuse(Track incoming) {
        if (incoming.callsign() != null && !incoming.callsign().isBlank()) {
            lastCallsign.put(incoming.id(), incoming.callsign());
            return incoming;
        }
        String known = lastCallsign.get(incoming.id());
        return (known != null) ? incoming.withCallsign(known) : incoming;
    }

    /** Forget tracks not heard from for {@code retention}; keeps both maps bounded. */
    private void evictStale(long now) {
        Iterator<Map.Entry<TrackId, Owner>> it = owners.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<TrackId, Owner> e = it.next();
            if (now - e.getValue().lastSeenNanos() > retentionNanos) {
                lastCallsign.remove(e.getKey());
                it.remove();
            }
        }
    }

    /** Number of tracks currently held in memory - exposed so tests can assert eviction. */
    int trackedInstances() {
        return owners.size();
    }
}
