package de.lynxdigital.tracks.config;

import de.lynxdigital.tracks.asterix.RadarSite;

/**
 * Runtime configuration for the services, read from {@code -D} system properties (falling
 * back to environment variables), so the same jar behaves differently per container.
 *
 * <table>
 *   <tr><th>Property</th><th>Env</th><th>Meaning</th><th>Default</th></tr>
 *   <tr><td>bus</td><td>BUS</td><td>{@code inmemory} or {@code rti}</td><td>inmemory</td></tr>
 *   <tr><td>dds.domain</td><td>DDS_DOMAIN</td><td>DDS domain id</td><td>0</td></tr>
 *   <tr><td>replay.speed</td><td>REPLAY_SPEED</td><td>replay speed factor</td><td>1.0</td></tr>
 *   <tr><td>owner.deadline</td><td>OWNER_DEADLINE</td><td>ownership failover deadline (s)</td><td>4.0</td></tr>
 *   <tr><td>sample.file</td><td>SAMPLE_FILE</td><td>ASTERIX hex sample path</td><td>(bundled)</td></tr>
 *   <tr><td>radar.strength</td><td>RADAR_STRENGTH</td><td>this radar's ownership strength</td><td>30</td></tr>
 * </table>
 */
public record AppConfig(
        String busKind,
        int domainId,
        double replaySpeed,
        double ownerDeadlineSec,
        String sampleFile,
        RadarSite radarSite) {

    public static AppConfig fromEnvironment() {
        int strength = (int) num("radar.strength", "RADAR_STRENGTH", 30);
        RadarSite site = new RadarSite(
                (int) num("radar.sac", "RADAR_SAC", 25),
                (int) num("radar.sic", "RADAR_SIC", 10),
                num("radar.lat", "RADAR_LAT", 50.0379),
                num("radar.lon", "RADAR_LON", 8.5622),
                strength);
        return new AppConfig(
                str("bus", "BUS", "inmemory"),
                (int) num("dds.domain", "DDS_DOMAIN", 0),
                num("replay.speed", "REPLAY_SPEED", 1.0),
                num("owner.deadline", "OWNER_DEADLINE", 4.0),
                str("sample.file", "SAMPLE_FILE", null),
                site);
    }

    private static String str(String prop, String env, String def) {
        String v = System.getProperty(prop);
        if (v == null) {
            v = System.getenv(env);
        }
        return v != null ? v : def;
    }

    private static double num(String prop, String env, double def) {
        String v = str(prop, env, null);
        return v != null ? Double.parseDouble(v) : def;
    }
}
