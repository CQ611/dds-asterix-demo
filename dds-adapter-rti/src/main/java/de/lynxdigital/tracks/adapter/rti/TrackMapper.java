package de.lynxdigital.tracks.adapter.rti;

import de.lynxdigital.tracks.dds.gen.TrackSample;
import de.lynxdigital.tracks.dds.gen.TrackSourceKind;
import de.lynxdigital.tracks.model.Position;
import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.model.Velocity;

/**
 * Translates between the domain {@link Track} and the rtiddsgen-generated
 * {@link TrackSample}. Keeping the mapping in one place means the generated DDS type never
 * leaks into the domain or the services.
 */
final class TrackMapper {

    private TrackMapper() {
    }

    static void copyInto(Track src, TrackSample dst) {
        dst.trackNumber = src.id().trackNumber();
        dst.sac = src.sourceId().sac();
        dst.sic = src.sourceId().sic();
        dst.icao24 = src.icao24() == null ? "" : src.icao24();
        dst.callsign = src.callsign() == null ? "" : src.callsign();
        dst.latitudeDeg = src.position().latitudeDeg();
        dst.longitudeDeg = src.position().longitudeDeg();
        dst.altitudeFt = src.position().altitudeFt();
        dst.groundSpeedKt = src.velocity().groundSpeedKt();
        dst.headingDeg = src.velocity().headingDeg();
        dst.timeOfDaySec = src.timeOfDaySec();
        dst.source = toKind(src.source());
        dst.sourceStrength = src.sourceStrength();
    }

    static Track toDomain(TrackSample s) {
        return Track.builder(TrackId.of(s.trackNumber))
                .icao24(emptyToNull(s.icao24))
                .callsign(emptyToNull(s.callsign))
                .position(Position.of(s.latitudeDeg, s.longitudeDeg, s.altitudeFt))
                .velocity(Velocity.of(s.groundSpeedKt, s.headingDeg))
                .timeOfDaySec(s.timeOfDaySec)
                .source(fromKind(s.source))
                .sourceId(SourceId.of(s.sac, s.sic))
                .strength(s.sourceStrength)
                .build();
    }

    /** The instance key of a sample - the only field valid on a dispose notification. */
    static TrackId keyOf(TrackSample s) {
        return TrackId.of(s.trackNumber);
    }

    private static TrackSourceKind toKind(TrackSource source) {
        return switch (source) {
            case RADAR_CAT048 -> TrackSourceKind.RADAR_CAT048;
            case SDPS_CAT062 -> TrackSourceKind.SDPS_CAT062;
        };
    }

    private static TrackSource fromKind(TrackSourceKind kind) {
        return kind == TrackSourceKind.SDPS_CAT062 ? TrackSource.SDPS_CAT062 : TrackSource.RADAR_CAT048;
    }

    private static String emptyToNull(String s) {
        return (s == null || s.isEmpty()) ? null : s;
    }
}
