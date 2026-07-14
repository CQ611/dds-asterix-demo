package de.lynxdigital.tracks.model;

/**
 * Origin of a track sample and its default DDS <em>ownership strength</em>.
 *
 * <p>In a redundant-sensor deployment several publishers write the same keyed
 * instance. With {@code OWNERSHIP = EXCLUSIVE}, DDS delivers to subscribers only
 * the sample from the writer with the highest {@code OWNERSHIP_STRENGTH}; if that
 * writer misses its {@code DEADLINE}/{@code LIVELINESS}, ownership automatically
 * fails over to the next-strongest writer. {@link de.lynxdigital.tracks.service.TrackCorrelator}
 * mirrors that rule at application level so the behaviour is unit-testable without DDS.
 */
public enum TrackSource {

    /** Monoradar target report, ASTERIX CAT048. Lower trust than a fused system track. */
    RADAR_CAT048(10),

    /**
     * System/fused track from an SDPS, ASTERIX CAT062. Preferred when available, so its
     * strength sits above every radar's - including a primary radar promoted to 30. Equal
     * strengths would tie, and a tie means ownership is decided arbitrarily and then held,
     * which makes which source you see depend on start-up timing.
     */
    SDPS_CAT062(40);

    private final int defaultStrength;

    TrackSource(int defaultStrength) {
        this.defaultStrength = defaultStrength;
    }

    /** Baseline ownership strength; a specific sensor may override (e.g. primary vs backup radar). */
    public int defaultStrength() {
        return defaultStrength;
    }
}
