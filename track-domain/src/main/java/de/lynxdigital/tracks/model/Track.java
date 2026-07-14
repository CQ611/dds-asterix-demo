package de.lynxdigital.tracks.model;

import java.util.Objects;
import java.util.Optional;

/**
 * An immutable surveillance track sample - the payload distributed over DDS.
 *
 * <p>This record is the domain mirror of the {@code Track} IDL type in
 * {@code dds-adapter-rti/idl/Track.idl}. Keeping the model here (and not in
 * generated DDS code) is what lets the whole core be exercised by JUnit without
 * any middleware on the classpath.
 *
 * <p>Instances are enriched through {@code withXxx} copies rather than mutation,
 * which keeps every service pure and trivially testable.
 *
 * @param id            instance key (see {@link TrackId})
 * @param icao24        24-bit ICAO aircraft address as 6 hex chars, or {@code null} if unknown
 * @param callsign      aircraft identification, or {@code null} if unknown
 * @param position      geodetic position
 * @param velocity      horizontal velocity
 * @param timeOfDaySec  seconds since local midnight (ASTERIX "Time of Day")
 * @param source        producing sensor type
 * @param sourceId      identity of the producing sensor (ASTERIX SAC/SIC) - the ownership holder
 * @param sourceStrength ownership strength for this sample (higher wins)
 */
public record Track(
        TrackId id,
        String icao24,
        String callsign,
        Position position,
        Velocity velocity,
        double timeOfDaySec,
        TrackSource source,
        SourceId sourceId,
        int sourceStrength) {

    public Track {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(velocity, "velocity");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sourceId, "sourceId");
        if (timeOfDaySec < 0.0 || timeOfDaySec >= 86_400.0) {
            throw new IllegalArgumentException("time-of-day out of range [0,86400): " + timeOfDaySec);
        }
    }

    public Optional<String> callsignOpt() {
        return Optional.ofNullable(callsign);
    }

    public Optional<String> icao24Opt() {
        return Optional.ofNullable(icao24);
    }

    public Track withCallsign(String newCallsign) {
        return new Track(id, icao24, newCallsign, position, velocity, timeOfDaySec, source, sourceId, sourceStrength);
    }

    public Track withPosition(Position newPosition) {
        return new Track(id, icao24, callsign, newPosition, velocity, timeOfDaySec, source, sourceId, sourceStrength);
    }

    public Track withStrength(int newStrength) {
        return new Track(id, icao24, callsign, position, velocity, timeOfDaySec, source, sourceId, newStrength);
    }

    /** Fluent builder - convenient for tests and decoders that fill fields incrementally. */
    public static Builder builder(TrackId id) {
        return new Builder(id);
    }

    public static final class Builder {
        private final TrackId id;
        private String icao24;
        private String callsign;
        private Position position = Position.of(0, 0, 0);
        private Velocity velocity = Velocity.UNKNOWN;
        private double timeOfDaySec;
        private TrackSource source = TrackSource.RADAR_CAT048;
        private SourceId sourceId = SourceId.UNKNOWN;
        private Integer sourceStrength;

        private Builder(TrackId id) {
            this.id = Objects.requireNonNull(id, "id");
        }

        public Builder icao24(String v)       { this.icao24 = v; return this; }
        public Builder callsign(String v)     { this.callsign = v; return this; }
        public Builder position(Position v)   { this.position = v; return this; }
        public Builder velocity(Velocity v)   { this.velocity = v; return this; }
        public Builder timeOfDaySec(double v) { this.timeOfDaySec = v; return this; }
        public Builder source(TrackSource v)  { this.source = v; return this; }
        public Builder sourceId(SourceId v)   { this.sourceId = v; return this; }
        public Builder strength(int v)        { this.sourceStrength = v; return this; }

        public Track build() {
            int strength = (sourceStrength != null) ? sourceStrength : source.defaultStrength();
            return new Track(id, icao24, callsign, position, velocity, timeOfDaySec, source, sourceId, strength);
        }
    }
}
