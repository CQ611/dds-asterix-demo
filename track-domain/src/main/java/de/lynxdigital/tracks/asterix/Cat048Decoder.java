package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Position;
import de.lynxdigital.tracks.model.SourceId;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.TrackSource;
import de.lynxdigital.tracks.model.Velocity;

import java.util.HexFormat;

/**
 * Decoder for ASTERIX <b>Category 048</b> - Monoradar Target Reports (Eurocontrol UAP).
 *
 * <p>Supports the fixed-length items typically present in a plot: I048/010 (Data Source),
 * I048/140 (Time of Day), I048/040 (Measured Position in polar coordinates), I048/090
 * (Flight Level), I048/220 (Aircraft Address), I048/240 (Aircraft Identification),
 * I048/161 (Track Number) and I048/200 (Calculated Track Velocity, polar). Variable items
 * that may appear before them (I048/020, I048/070) are consumed to stay byte-aligned;
 * unsupported compound items cause an {@link AsterixDecodeException}.
 *
 * <p>The measured position is polar (range/azimuth) relative to the radar site, so the
 * decoder projects it to WGS-84 using an equirectangular approximation around
 * {@link RadarSite} - accurate enough for a few hundred NM of radar coverage.
 */
public final class Cat048Decoder implements AsterixDecoder {

    // --- Field Reference Numbers in the CAT048 UAP ---
    private static final int FRN_DATA_SOURCE   = 1;  // I048/010
    private static final int FRN_TIME_OF_DAY   = 2;  // I048/140
    private static final int FRN_REPORT_DESCR  = 3;  // I048/020 (variable, FX)
    private static final int FRN_MEAS_POS_POLAR= 4;  // I048/040
    private static final int FRN_MODE_3A       = 5;  // I048/070
    private static final int FRN_FLIGHT_LEVEL  = 6;  // I048/090
    private static final int FRN_PLOT_CHARS     = 7;  // I048/130 (compound - unsupported)
    private static final int FRN_AIRCRAFT_ADDR = 8;  // I048/220
    private static final int FRN_AIRCRAFT_ID   = 9;  // I048/240
    private static final int FRN_MODE_S_MB     = 10; // I048/250 (repetitive)
    private static final int FRN_TRACK_NUMBER  = 11; // I048/161
    private static final int FRN_CALC_POS_CART = 12; // I048/042
    private static final int FRN_TRACK_VELOCITY= 13; // I048/200
    private static final int FRN_TRACK_STATUS  = 14; // I048/170 (variable, FX)

    // --- Scaling constants (LSB values from the spec) ---
    private static final double TOD_LSB_SEC   = 1.0 / 128.0;          // I048/140
    private static final double RHO_LSB_NM    = 1.0 / 256.0;          // I048/040 range
    private static final double THETA_LSB_DEG = 360.0 / 65536.0;      // I048/040 azimuth
    private static final double FL_LSB        = 0.25;                 // I048/090, quarter flight level
    private static final double GS_LSB_NM_S   = 1.0 / (1 << 14);      // I048/200, 2^-14 NM/s
    private static final double HDG_LSB_DEG   = 360.0 / 65536.0;      // I048/200 heading
    private static final double NM_PER_DEG_LAT = 60.0;
    private static final double KT_PER_NM_S    = 3600.0;              // NM/second -> knots

    private final RadarSite site;

    public Cat048Decoder(RadarSite site) {
        this.site = site;
    }

    @Override
    public int category() {
        return 48;
    }

    @Override
    public Track decode(AsterixRecord record) {
        if (record.category() != 48) {
            throw new AsterixDecodeException("expected CAT048 but got CAT" + record.category());
        }
        ByteCursor c = new ByteCursor(record.body());
        Fspec fspec = Fspec.readFrom(c);

        double timeOfDay = 0.0;
        Double rhoNm = null, thetaDeg = null;
        Double flightLevel = null;
        String icao24 = null;
        String callsign = null;
        Integer trackNumber = null;
        Velocity velocity = Velocity.UNKNOWN;
        // Fall back to the configured site only if the record omits I048/010.
        SourceId sourceId = SourceId.of(site.sac(), site.sic());

        // Items must be consumed strictly in UAP (FRN) order.
        if (fspec.has(FRN_DATA_SOURCE)) {
            sourceId = SourceId.of(c.u8(), c.u8()); // I048/010 SAC/SIC - identifies the sensor
        }
        if (fspec.has(FRN_TIME_OF_DAY)) {
            timeOfDay = c.u24() * TOD_LSB_SEC;
        }
        if (fspec.has(FRN_REPORT_DESCR)) {
            c.skipFxExtended(); // I048/020 Target Report Descriptor
        }
        if (fspec.has(FRN_MEAS_POS_POLAR)) {
            rhoNm = c.u16() * RHO_LSB_NM;
            thetaDeg = c.u16() * THETA_LSB_DEG;
        }
        if (fspec.has(FRN_MODE_3A)) {
            c.u16(); // Mode-3/A code + validity flags (not modelled)
        }
        if (fspec.has(FRN_FLIGHT_LEVEL)) {
            flightLevel = decodeFlightLevel(c.u16());
        }
        if (fspec.has(FRN_PLOT_CHARS)) {
            throw new AsterixDecodeException("I048/130 (Radar Plot Characteristics) not supported");
        }
        if (fspec.has(FRN_AIRCRAFT_ADDR)) {
            icao24 = HexFormat.of().withUpperCase().formatHex(c.take(3));
        }
        if (fspec.has(FRN_AIRCRAFT_ID)) {
            callsign = decodeAircraftId(c.take(6));
        }
        if (fspec.has(FRN_MODE_S_MB)) {
            int rep = c.u8();
            c.take(rep * 8); // I048/250 is REP * 8-octet MB data blocks
        }
        if (fspec.has(FRN_TRACK_NUMBER)) {
            trackNumber = c.u16() & 0x0FFF;
        }
        if (fspec.has(FRN_CALC_POS_CART)) {
            c.take(4); // I048/042 calculated Cartesian position (unused, polar preferred)
        }
        if (fspec.has(FRN_TRACK_VELOCITY)) {
            double gsKt = c.u16() * GS_LSB_NM_S * KT_PER_NM_S;
            double heading = c.u16() * HDG_LSB_DEG;
            velocity = Velocity.of(gsKt, heading);
        }
        if (fspec.has(FRN_TRACK_STATUS)) {
            c.skipFxExtended(); // I048/170 Track Status
        }
        if (fspec.highestFrn() > FRN_TRACK_STATUS) {
            throw new AsterixDecodeException(
                    "record uses FRN " + fspec.highestFrn() + " which this decoder does not support");
        }

        TrackId id = resolveTrackId(trackNumber, icao24);
        Position position = projectToWgs84(rhoNm, thetaDeg, flightLevel);

        return Track.builder(id)
                .icao24(icao24)
                .callsign(callsign)
                .position(position)
                .velocity(velocity)
                .timeOfDaySec(timeOfDay)
                .source(TrackSource.RADAR_CAT048)
                .sourceId(sourceId)
                .strength(site.ownershipStrength())
                .build();
    }

    /** I048/090: 2 spare/flag bits then a 14-bit two's-complement flight level in units of 1/4 FL. */
    private static double decodeFlightLevel(int raw16) {
        int fl14 = raw16 & 0x3FFF;
        if ((fl14 & 0x2000) != 0) {
            fl14 -= 0x4000; // sign-extend the 14-bit value
        }
        return fl14 * FL_LSB;
    }

    /** I048/240: eight 6-bit characters packed into 6 octets (ICAO/IA-5 subset). */
    static String decodeAircraftId(byte[] six) {
        long bits = 0;
        for (byte b : six) {
            bits = (bits << 8) | (b & 0xFF);
        }
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            int v = (int) ((bits >> (42 - i * 6)) & 0x3F);
            sb.append(map6Bit(v));
        }
        return sb.toString().strip();
    }

    private static char map6Bit(int v) {
        if (v >= 1 && v <= 26) return (char) ('A' + v - 1);
        if (v >= 48 && v <= 57) return (char) ('0' + v - 48);
        return ' '; // 32 = space, everything else treated as blank
    }

    private TrackId resolveTrackId(Integer trackNumber, String icao24) {
        if (trackNumber != null) {
            return TrackId.of(trackNumber);
        }
        if (icao24 != null) {
            return TrackId.of(Integer.parseInt(icao24, 16) & 0x00FF_FFFF);
        }
        throw new AsterixDecodeException("CAT048 record has neither Track Number nor Aircraft Address to key on");
    }

    private Position projectToWgs84(Double rhoNm, Double thetaDeg, Double flightLevel) {
        double altFt = (flightLevel != null) ? flightLevel * 100.0 : 0.0;
        if (rhoNm == null || thetaDeg == null) {
            return Position.of(site.latitudeDeg(), site.longitudeDeg(), altFt);
        }
        double thetaRad = Math.toRadians(thetaDeg);
        double dNorthNm = rhoNm * Math.cos(thetaRad);
        double dEastNm = rhoNm * Math.sin(thetaRad);
        double lat = site.latitudeDeg() + dNorthNm / NM_PER_DEG_LAT;
        double lon = site.longitudeDeg()
                + dEastNm / (NM_PER_DEG_LAT * Math.cos(Math.toRadians(site.latitudeDeg())));
        return Position.of(lat, lon, altFt);
    }
}
