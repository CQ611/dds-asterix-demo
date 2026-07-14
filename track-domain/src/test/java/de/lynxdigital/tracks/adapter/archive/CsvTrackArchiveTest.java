package de.lynxdigital.tracks.adapter.archive;

import de.lynxdigital.tracks.TestTracks;
import de.lynxdigital.tracks.model.Position;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.model.Velocity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvTrackArchiveTest {

    @TempDir
    Path dir;

    private String rawBytes(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("writes a header once, then one row per sample, terminated with \\n")
    void writesHeaderAndRows() throws IOException {
        Path file = dir.resolve("out.csv");
        try (CsvTrackArchive archive = new CsvTrackArchive(file)) {
            archive.store(TestTracks.radar(TestTracks.PRIMARY_RADAR, 3001, 1.0, 30, "DLH123"));
            archive.store(TestTracks.radar(TestTracks.PRIMARY_RADAR, 3001, 2.0, 30, "DLH123"));
        }

        String raw = rawBytes(file);
        assertThat(raw).startsWith("tod_sec,track,icao24,callsign,");
        // Explicit \n, never the platform separator - the archive must be byte-identical anywhere.
        assertThat(raw).doesNotContain("\r");
        assertThat(raw).endsWith("\n");

        List<String> lines = Files.readAllLines(file);
        assertThat(lines).hasSize(3);                       // header + 2 rows
        assertThat(lines.get(1)).contains("3001", "DLH123", "25/10");
    }

    @Test
    @DisplayName("re-opening appends rather than duplicating the header")
    void appendsWithoutRepeatingHeader() throws IOException {
        Path file = dir.resolve("out.csv");
        try (CsvTrackArchive a = new CsvTrackArchive(file)) {
            a.store(TestTracks.radar(TestTracks.PRIMARY_RADAR, 1, 1.0, 30, "AAA"));
        }
        try (CsvTrackArchive b = new CsvTrackArchive(file)) {
            b.store(TestTracks.radar(TestTracks.PRIMARY_RADAR, 2, 2.0, 30, "BBB"));
        }

        List<String> lines = Files.readAllLines(file);
        assertThat(lines).hasSize(3);
        assertThat(lines.stream().filter(l -> l.startsWith("tod_sec")).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("quotes fields containing a comma or quote (RFC 4180) so rows never split")
    void escapesAwkwardFields() throws IOException {
        Path file = dir.resolve("out.csv");
        // A callsign is normally 6-bit alphanumerics, but a Track can be built from any wire
        // data, so the archive must not be able to emit a row that breaks the column count.
        Track nasty = Track.builder(TrackId.of(7))
                .callsign("BA,42\"X")
                .position(Position.of(50, 8, 1000))
                .velocity(Velocity.of(400, 90))
                .timeOfDaySec(1.0)
                .sourceId(TestTracks.PRIMARY_RADAR)
                .strength(30)
                .build();

        try (CsvTrackArchive archive = new CsvTrackArchive(file)) {
            archive.store(nasty);
        }

        List<String> lines = Files.readAllLines(file);
        assertThat(lines).hasSize(2);
        // Comma-containing value is quoted; the embedded quote is doubled.
        assertThat(lines.get(1)).contains("\"BA,42\"\"X\"");
        // Header and row still agree on column count once quoted fields are respected.
        assertThat(splitCsv(lines.get(1))).hasSameSizeAs(splitCsv(lines.get(0)));
    }

    /** Minimal RFC 4180 splitter, just enough to prove the row is well-formed. */
    private static List<String> splitCsv(String line) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') {
                    inQuotes = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
