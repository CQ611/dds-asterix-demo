package de.lynxdigital.tracks.demo;

import de.lynxdigital.tracks.asterix.AsterixEncoder;
import de.lynxdigital.tracks.asterix.AsterixRecord;
import de.lynxdigital.tracks.asterix.Cat048Decoder;
import de.lynxdigital.tracks.asterix.Cat062Decoder;
import de.lynxdigital.tracks.asterix.RadarSite;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A canned surveillance scenario for the demo and the generated sample files.
 *
 * <p>Single target <b>DLH123</b>, track number 3001, flying east at FL350 / 450 kt:
 * <ul>
 *   <li>An SDPS emits two CAT062 <b>system tracks</b> early on, carrying the callsign.</li>
 *   <li>A <b>primary radar</b> (strength 30) sends CAT048 plots for t = 0..5 s, then goes silent.</li>
 *   <li>A <b>backup radar</b> (strength 20) sends CAT048 plots for the whole run.</li>
 * </ul>
 * Downstream this exercises both showcase behaviours: ownership keeps the primary while it
 * is alive and <b>fails over to the backup</b> once the primary misses its deadline, and the
 * callsign from CAT062 is <b>fused</b> onto the (blank-callsign) radar plots.
 */
public final class ScenarioData {

    public static final RadarSite PRIMARY = new RadarSite(25, 10, 50.0379, 8.5622, 30);
    public static final RadarSite BACKUP  = new RadarSite(25, 11, 50.0379, 8.5622, 20);
    public static final int SDPS_STRENGTH = TrackSource.SDPS_CAT062.defaultStrength();

    // The SDPS is its own sensor and must carry its own Data Source Identifier: ownership is
    // held per SAC/SIC, so giving it the primary radar's identity would make the correlator
    // (correctly) treat the two as one sensor refreshing the same instance.
    private static final int SDPS_SAC = 25;
    private static final int SDPS_SIC = 1;

    // Must fit CAT048's 12-bit I048/161 track number (0..4095) so CAT048 and CAT062 agree on the key.
    private static final int TRACK = 3001;
    private static final String ICAO24 = "3C4B26";
    private static final String CALLSIGN = "DLH123";
    private static final double ALT_FT = 35_000;
    private static final double GS_KT = 450;
    private static final double HDG = 90; // due east

    private ScenarioData() {
    }

    /** CAT062 system tracks (t = 0,1 s) that introduce the callsign. */
    public static List<AsterixRecord> systemFeed() {
        List<AsterixRecord> out = new ArrayList<>();
        for (int t = 0; t <= 1; t++) {
            out.add(AsterixEncoder.cat062(SDPS_SAC, SDPS_SIC, t,
                    50.0500, 8.9000 + t * 0.0010, ALT_FT, CALLSIGN, TRACK, GS_KT, HDG));
        }
        return out;
    }

    /** Primary radar CAT048 plots, t = 0..5 s, then it goes silent. */
    public static List<AsterixRecord> primaryFeed() {
        return radarFeed(PRIMARY, 0, 5);
    }

    /** Backup radar CAT048 plots for the whole run, t = 0..10 s. */
    public static List<AsterixRecord> backupFeed() {
        return radarFeed(BACKUP, 0, 10);
    }

    private static List<AsterixRecord> radarFeed(RadarSite site, int fromSec, int toSec) {
        List<AsterixRecord> out = new ArrayList<>();
        for (int t = fromSec; t <= toSec; t++) {
            out.add(AsterixEncoder.cat048(site.sac(), site.sic(), t,
                    40.0 + t * 0.1, HDG, ALT_FT, ICAO24, "" /* radar has no callsign */,
                    TRACK, GS_KT, HDG));
        }
        return out;
    }

    /**
     * Decode every feed with its own decoder and merge the tracks in time order (ties
     * broken by descending ownership strength, so the strongest sensor is offered first).
     * This is what {@code LocalDemo} pushes through the in-memory pipeline.
     */
    public static List<Track> mergedDecodedFeed() {
        Cat048Decoder primaryDecoder = new Cat048Decoder(PRIMARY);
        Cat048Decoder backupDecoder = new Cat048Decoder(BACKUP);
        Cat062Decoder systemDecoder = new Cat062Decoder(SDPS_STRENGTH);

        List<Track> tracks = new ArrayList<>();
        systemFeed().forEach(r -> tracks.add(systemDecoder.decode(r)));
        primaryFeed().forEach(r -> tracks.add(primaryDecoder.decode(r)));
        backupFeed().forEach(r -> tracks.add(backupDecoder.decode(r)));

        tracks.sort(Comparator
                .comparingDouble(Track::timeOfDaySec)
                .thenComparing(Comparator.comparingInt(Track::sourceStrength).reversed()));
        return tracks;
    }
}
