package de.lynxdigital.tracks.asterix;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Splits a raw ASTERIX byte stream into {@link AsterixRecord}s using standard data-block
 * framing: each block is {@code CAT (1 octet) + LEN (2 octets, big-endian, total block
 * length) + body}. This scaffold assumes one record per data block, which is how the
 * bundled samples are generated.
 *
 * <p>Also reads the text sample format used under {@code deploy/samples}: one hex-encoded
 * data block per line, {@code #} starts a comment, whitespace ignored.
 */
public final class AsterixSampleReader {

    private static final HexFormat HEX = HexFormat.of();

    private AsterixSampleReader() {
    }

    /** Frame a raw stream of one or more back-to-back data blocks into records. */
    public static List<AsterixRecord> parseBlocks(byte[] stream) {
        List<AsterixRecord> records = new ArrayList<>();
        int i = 0;
        while (i < stream.length) {
            if (stream.length - i < 3) {
                throw new AsterixDecodeException("truncated data block header at offset " + i);
            }
            int category = stream[i] & 0xFF;
            int length = ((stream[i + 1] & 0xFF) << 8) | (stream[i + 2] & 0xFF);
            if (length < 3 || i + length > stream.length) {
                throw new AsterixDecodeException(
                        "invalid block length " + length + " at offset " + i);
            }
            byte[] body = new byte[length - 3];
            System.arraycopy(stream, i + 3, body, 0, length - 3);
            records.add(new AsterixRecord(category, body));
            i += length;
        }
        return records;
    }

    public static List<AsterixRecord> readHexFile(Path file) {
        try (var in = Files.newInputStream(file)) {
            return readHex(in);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read ASTERIX sample: " + file, e);
        }
    }

    /** Read the bundled hex sample format from any stream (e.g. a classpath resource). */
    public static List<AsterixRecord> readHex(InputStream in) {
        StringBuilder hex = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int comment = line.indexOf('#');
                if (comment >= 0) {
                    line = line.substring(0, comment);
                }
                hex.append(line.replaceAll("\\s+", ""));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read ASTERIX hex sample", e);
        }
        if (hex.length() % 2 != 0) {
            throw new AsterixDecodeException("hex sample has an odd number of nibbles");
        }
        return parseBlocks(HEX.parseHex(hex.toString()));
    }
}
