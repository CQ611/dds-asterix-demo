package de.lynxdigital.tracks.service;

import de.lynxdigital.tracks.model.Track;

/**
 * Controls the timing of replay: given the previous and current track, decide how long
 * to wait before publishing the current one. Abstracting this keeps {@link ReplayService}
 * deterministic under test - {@link #NONE} replays with zero delay, while
 * {@link #wallClock(double)} reproduces the original inter-sample timing.
 */
@FunctionalInterface
public interface ReplayPacer {

    /** Pace before publishing {@code current}; {@code previous} is {@code null} for the first sample. */
    void paceBefore(Track previous, Track current);

    /** No delay - used in unit tests so assertions run instantly. */
    ReplayPacer NONE = (previous, current) -> { };

    /**
     * Sleep for the wall-clock gap between successive samples' Time-of-Day, divided by
     * {@code speedFactor} (2.0 = twice real time). Used by the running replay service.
     */
    static ReplayPacer wallClock(double speedFactor) {
        if (speedFactor <= 0) {
            throw new IllegalArgumentException("speedFactor must be > 0");
        }
        return (previous, current) -> {
            if (previous == null) {
                return;
            }
            double deltaSec = current.timeOfDaySec() - previous.timeOfDaySec();
            if (deltaSec <= 0) {
                return;
            }
            long millis = (long) (deltaSec * 1000.0 / speedFactor);
            if (millis > 0) {
                try {
                    Thread.sleep(millis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
    }
}
