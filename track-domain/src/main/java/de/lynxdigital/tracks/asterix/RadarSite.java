package de.lynxdigital.tracks.asterix;

/**
 * Static configuration of a radar sensor: its data-source identity (SAC/SIC), its
 * geodetic site (needed to turn CAT048 polar measurements into lat/lon) and the DDS
 * ownership strength to stamp on tracks it produces.
 *
 * <p>Giving a primary radar a higher {@code ownershipStrength} than a backup radar is
 * how the redundant-sensor failover demo is configured.
 *
 * @param sac               System Area Code
 * @param sic               System Identification Code
 * @param latitudeDeg       site latitude (WGS-84)
 * @param longitudeDeg      site longitude (WGS-84)
 * @param ownershipStrength strength stamped on produced tracks (higher wins under EXCLUSIVE ownership)
 */
public record RadarSite(int sac, int sic, double latitudeDeg, double longitudeDeg, int ownershipStrength) {

    public RadarSite {
        if (latitudeDeg < -90 || latitudeDeg > 90) {
            throw new IllegalArgumentException("site latitude out of range: " + latitudeDeg);
        }
    }

    /** A sensible default sensor for demos: Frankfurt-ish, SAC/SIC 25/10, primary strength. */
    public static RadarSite demoPrimary() {
        return new RadarSite(25, 10, 50.0379, 8.5622, 30);
    }

    public static RadarSite demoBackup() {
        return new RadarSite(25, 11, 50.0379, 8.5622, 20);
    }
}
