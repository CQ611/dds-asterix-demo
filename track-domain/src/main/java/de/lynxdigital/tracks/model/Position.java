package de.lynxdigital.tracks.model;

/**
 * A geodetic position (WGS-84). Altitude is a barometric/geometric height in feet.
 *
 * <p>Radar reports (ASTERIX CAT048) deliver a <em>polar</em> measured position
 * (range/azimuth) relative to the sensor; {@link de.lynxdigital.tracks.asterix.Cat048Decoder}
 * converts that to lat/lon given the sensor site. System tracks (CAT062) already carry
 * a Cartesian/WGS-84 position.
 */
public record Position(double latitudeDeg, double longitudeDeg, double altitudeFt) {

    public Position {
        if (latitudeDeg < -90.0 || latitudeDeg > 90.0) {
            throw new IllegalArgumentException("latitude out of range: " + latitudeDeg);
        }
        if (longitudeDeg < -180.0 || longitudeDeg > 180.0) {
            throw new IllegalArgumentException("longitude out of range: " + longitudeDeg);
        }
    }

    public static Position of(double lat, double lon, double altFt) {
        return new Position(lat, lon, altFt);
    }
}
