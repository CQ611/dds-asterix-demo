package de.lynxdigital.tracks.adapter.archive;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.service.TrackArchive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * Appends recorded tracks to a CSV file - a simple, inspectable archive for the running
 * recorder service. One row per sample; the header is written when the file is created.
 *
 * <p>Rows are written with an explicit {@code \n} and {@link Locale#ROOT} formatting, so the
 * output is byte-identical regardless of the host's platform or locale - a CSV that changes
 * shape depending on where it ran is not much of an archive. Text fields are quoted per
 * RFC 4180 when they contain a comma, quote or newline.
 */
public final class CsvTrackArchive implements TrackArchive {

    private static final String HEADER =
            "tod_sec,track,icao24,callsign,lat,lon,alt_ft,gs_kt,heading_deg,source,sensor,strength";
    private static final char LF = '\n';

    private final Writer out;

    public CsvTrackArchive(Path file) {
        try {
            boolean fresh = !Files.exists(file) || Files.size(file) == 0;
            Path parent = file.getParent();   // null for a bare relative filename
            if (parent != null) {
                Files.createDirectories(parent);
            }
            this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (fresh) {
                out.write(HEADER);
                out.write(LF);
                out.flush();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot open CSV archive: " + file, e);
        }
    }

    @Override
    public synchronized void store(Track t) {
        try {
            out.write(String.format(Locale.ROOT, "%.3f,%d,%s,%s,%.6f,%.6f,%.0f,%.1f,%.1f,%s,%s,%d",
                    t.timeOfDaySec(),
                    t.id().trackNumber(),
                    csv(t.icao24()),
                    csv(t.callsign()),
                    t.position().latitudeDeg(),
                    t.position().longitudeDeg(),
                    t.position().altitudeFt(),
                    t.velocity().groundSpeedKt(),
                    t.velocity().headingDeg(),
                    t.source(),
                    csv(t.sourceId().toString()),   // which sensor owned this sample
                    t.sourceStrength()));
            out.write(LF);
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write track to CSV archive", e);
        }
    }

    /** RFC 4180 escaping: quote the field if it contains a delimiter, quote or newline. */
    private static String csv(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuoting = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needsQuoting) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    @Override
    public void close() {
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot close CSV archive", e);
        }
    }
}
