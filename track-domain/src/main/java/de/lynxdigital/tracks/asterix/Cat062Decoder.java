package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Position;
import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.model.Velocity;

/**
 * Decoder for ASTERIX <b>Category 062</b> - SDPS System Tracks (fused/multi-sensor).
 *
 * <p>Unlike CAT048, a system track already carries a WGS-84 position (I062/105) and a
 * Cartesian velocity (I062/185), so no sensor projection is needed. This decoder supports
 * a fixed-length subset of the UAP: I062/010 (Data Source), I062/070 (Time of Track),
 * I062/105 (Position WGS-84), I062/185 (Velocity Cartesian), I062/245 (Target Id),
 * I062/040 (Track Number) and I062/136 (Measured Flight Level). Any other present item
 * raises an {@link AsterixDecodeException} rather than silently mis-parsing.
 */
public final class Cat062Decoder implements AsterixDecoder {

    // --- Field Reference Numbers in the CAT062 UAP ---
    private static final int FRN_DATA_SOURCE = 1;   // I062/010
    private static final int FRN_TIME        = 4;   // I062/070
    private static final int FRN_POS_WGS84   = 5;   // I062/105
    private static final int FRN_VEL_CART    = 7;   // I062/185
    private static final int FRN_TARGET_ID   = 10;  // I062/245
    private static final int FRN_TRACK_NUM   = 12;  // I062/040
    private static final int FRN_MEAS_FL     = 17;  // I062/136

    // --- Scaling constants ---
    private static final double TOD_LSB_SEC = 1.0 / 128.0;         // I062/070
    private static final double WGS_LSB_DEG = 180.0 / (1 << 25);   // I062/105, 180/2^25 deg
    private static final double VEL_LSB_MS  = 0.25;                // I062/185, 0.25 m/s
    private static final double FL_LSB      = 0.25;                // I062/136, quarter flight level
    private static final double KT_PER_MS   = 1.943_844_49;        // m/s -> knots

    private final int ownershipStrength;

    public Cat062Decoder() {
        this(TrackSource.SDPS_CAT062.defaultStrength());
    }

    public Cat062Decoder(int ownershipStrength) {
        this.ownershipStrength = ownershipStrength;
    }

    @Override
    public int category() {
        return 62;
    }

    @Override
    public Track decode(AsterixRecord record) {
        if (record.category() != 62) {
            throw new AsterixDecodeException("expected CAT062 but got CAT" + record.category());
        }
        ByteCursor c = new ByteCursor(record.body());
        Fspec fspec = Fspec.readFrom(c);
        rejectUnsupported(fspec);

        double timeOfDay = 0.0;
        double lat = 0.0, lon = 0.0;
        Double flightLevel = null;
        String callsign = null;
        Integer trackNumber = null;
        Velocity velocity = Velocity.UNKNOWN;
        SourceId sourceId = SourceId.UNKNOWN;

        if (fspec.has(FRN_DATA_SOURCE)) {
            sourceId = SourceId.of(c.u8(), c.u8()); // I062/010 SAC/SIC - identifies the SDPS
        }
        if (fspec.has(FRN_TIME)) {
            timeOfDay = c.u24() * TOD_LSB_SEC;
        }
        if (fspec.has(FRN_POS_WGS84)) {
            lat = c.s32() * WGS_LSB_DEG;
            lon = c.s32() * WGS_LSB_DEG;
        }
        if (fspec.has(FRN_VEL_CART)) {
            double vEastMs = c.s16() * VEL_LSB_MS;
            double vNorthMs = c.s16() * VEL_LSB_MS;
            velocity = cartesianToVelocity(vEastMs, vNorthMs);
        }
        if (fspec.has(FRN_TARGET_ID)) {
            c.u8();                                   // STI / spare
            callsign = Cat048Decoder.decodeAircraftId(c.take(6));
        }
        if (fspec.has(FRN_TRACK_NUM)) {
            trackNumber = c.u16();
        }
        if (fspec.has(FRN_MEAS_FL)) {
            flightLevel = c.s16() * FL_LSB;
        }

        if (trackNumber == null) {
            throw new AsterixDecodeException("CAT062 record has no Track Number (I062/040) to key on");
        }
        double altFt = (flightLevel != null) ? flightLevel * 100.0 : 0.0;

        return Track.builder(TrackId.of(trackNumber))
                .callsign(callsign)
                .position(Position.of(lat, lon, altFt))
                .velocity(velocity)
                .timeOfDaySec(timeOfDay)
                .source(TrackSource.SDPS_CAT062)
                .sourceId(sourceId)
                .strength(ownershipStrength)
                .build();
    }

    private static Velocity cartesianToVelocity(double vEastMs, double vNorthMs) {
        double speedMs = Math.hypot(vEastMs, vNorthMs);
        double headingDeg = Math.toDegrees(Math.atan2(vEastMs, vNorthMs)); // 0 = North, CW
        return Velocity.of(speedMs * KT_PER_MS, headingDeg);
    }

    private static void rejectUnsupported(Fspec fspec) {
        for (int frn = 1; frn <= fspec.highestFrn(); frn++) {
            if (fspec.has(frn) && !isSupported(frn)) {
                throw new AsterixDecodeException(
                        "CAT062 FRN " + frn + " is present but not supported by this decoder");
            }
        }
    }

    private static boolean isSupported(int frn) {
        return frn == FRN_DATA_SOURCE || frn == FRN_TIME || frn == FRN_POS_WGS84
                || frn == FRN_VEL_CART || frn == FRN_TARGET_ID || frn == FRN_TRACK_NUM
                || frn == FRN_MEAS_FL;
    }
}
