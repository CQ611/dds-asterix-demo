package de.lynxdigital.tracks;

import de.lynxdigital.tracks.model.Position;
import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.model.Velocity;

/** Small builders so the service tests read clearly. */
public final class TestTracks {

    /** Distinct sensors, so ownership tests can tell publishers apart by SAC/SIC. */
    public static final SourceId PRIMARY_RADAR = SourceId.of(25, 10);
    public static final SourceId BACKUP_RADAR = SourceId.of(25, 11);
    public static final SourceId SDPS = SourceId.of(25, 1);

    private TestTracks() {
    }

    public static Track radar(SourceId from, int trackNumber, double tod, int strength, String callsign) {
        return Track.builder(TrackId.of(trackNumber))
                .callsign(callsign)
                .position(Position.of(50.0, 8.0, 35_000))
                .velocity(Velocity.of(450, 90))
                .timeOfDaySec(tod)
                .source(TrackSource.RADAR_CAT048)
                .sourceId(from)
                .strength(strength)
                .build();
    }

    public static Track system(int trackNumber, double tod, int strength, String callsign) {
        return Track.builder(TrackId.of(trackNumber))
                .callsign(callsign)
                .position(Position.of(50.0, 8.0, 35_000))
                .velocity(Velocity.of(450, 90))
                .timeOfDaySec(tod)
                .source(TrackSource.SDPS_CAT062)
                .sourceId(SDPS)
                .strength(strength)
                .build();
    }
}
