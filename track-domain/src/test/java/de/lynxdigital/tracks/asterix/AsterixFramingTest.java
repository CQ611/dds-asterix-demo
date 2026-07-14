package de.lynxdigital.tracks.asterix;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsterixFramingTest {

    @Test
    void parsesFspecAcrossExtensionOctets() {
        // 0x81 -> FRN1 set + FX; 0x40 -> FRN9 set (second octet covers FRN 8..14), FX clear.
        ByteCursor cursor = new ByteCursor(new byte[]{(byte) 0x81, 0x40});
        Fspec fspec = Fspec.readFrom(cursor);

        assertThat(fspec.has(1)).isTrue();
        assertThat(fspec.has(9)).isTrue();
        assertThat(fspec.has(2)).isFalse();
        assertThat(fspec.highestFrn()).isEqualTo(9);
        assertThat(cursor.remaining()).isZero(); // both FSPEC octets consumed
    }

    @Test
    void framesMultipleDataBlocks() {
        // Two minimal blocks: CAT 48 len 4 body {0x00}, CAT 62 len 5 body {0x11,0x22}.
        byte[] stream = HexFormat.of().parseHex("30000400" + "3E000511 22".replace(" ", ""));
        List<AsterixRecord> records = AsterixSampleReader.parseBlocks(stream);

        assertThat(records).hasSize(2);
        assertThat(records.get(0).category()).isEqualTo(48);
        assertThat(records.get(0).body()).containsExactly(0x00);
        assertThat(records.get(1).category()).isEqualTo(62);
        assertThat(records.get(1).body()).containsExactly(0x11, 0x22);
    }

    @Test
    void readsHexSampleIgnoringCommentsAndWhitespace() {
        String text = """
                # a comment line
                30 00 04 00     # CAT048 block, one body octet
                """;
        List<AsterixRecord> records = AsterixSampleReader.readHex(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));

        assertThat(records).hasSize(1);
        assertThat(records.get(0).category()).isEqualTo(48);
    }

    @Test
    void rejectsInvalidBlockLength() {
        assertThatThrownBy(() -> AsterixSampleReader.parseBlocks(HexFormat.of().parseHex("300002")))
                .isInstanceOf(AsterixDecodeException.class)
                .hasMessageContaining("invalid block length");
    }

    @Test
    void encoderProducesReadableBlocks() {
        var record = AsterixEncoder.cat048(25, 10, 10.0, 40.0, 90.0,
                35_000, "3C4B26", "DLH1", 1234, 450, 90);
        String hex = AsterixEncoder.toHexSample(List.of(record));

        List<AsterixRecord> reparsed = AsterixSampleReader.readHex(
                new ByteArrayInputStream(hex.getBytes(StandardCharsets.UTF_8)));
        assertThat(reparsed).hasSize(1);
        assertThat(reparsed.get(0)).isEqualTo(record);
    }
}
