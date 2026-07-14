package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class Cat062DecoderTest {

    private final Cat062Decoder decoder = new Cat062Decoder(30);

    @Test
    @DisplayName("encode -> decode round-trips WGS-84 position, Cartesian velocity and callsign")
    void roundTrips() {
        AsterixRecord record = AsterixEncoder.cat062(
                25, 10, /*tod*/ 43_200.0, /*lat*/ 50.0500, /*lon*/ 8.9000,
                /*alt*/ 35_000, /*callsign*/ "DLH123", /*track*/ 5001, /*gs*/ 450.0, /*hdg*/ 90.0);

        Track t = decoder.decode(record);

        assertThat(t.id().trackNumber()).isEqualTo(5001);
        assertThat(t.callsign()).isEqualTo("DLH123");
        assertThat(t.source()).isEqualTo(TrackSource.SDPS_CAT062);
        assertThat(t.sourceStrength()).isEqualTo(30);
        assertThat(t.timeOfDaySec()).isCloseTo(43_200.0, within(0.01));

        assertThat(t.position().latitudeDeg()).isCloseTo(50.0500, within(1e-4));
        assertThat(t.position().longitudeDeg()).isCloseTo(8.9000, within(1e-4));
        assertThat(t.position().altitudeFt()).isCloseTo(35_000, within(1.0));

        // Heading 90 (due east) -> speed carried entirely in the +East velocity component.
        assertThat(t.velocity().groundSpeedKt()).isCloseTo(450.0, within(1.0));
        assertThat(t.velocity().headingDeg()).isCloseTo(90.0, within(0.5));
    }

    @Test
    @DisplayName("WGS-84 latitude uses the 180/2^25 degree LSB")
    void decodesPositionScaling() {
        // lat raw = round(1.0 / (180/2^25)) so decoded latitude must be ~1.0 deg.
        int latRaw = (int) Math.round(1.0 / (180.0 / (1 << 25)));
        int lonRaw = (int) Math.round(2.0 / (180.0 / (1 << 25)));
        String hex = "9B2920"          // FSPEC (010,070,105,185,245,040,136)
                + "190A"                // 010
                + "000000"              // 070 tod 0
                + toHex32(latRaw) + toHex32(lonRaw)  // 105
                + "00000000"            // 185 velocity 0
                + "00" + "820820820820" // 245 STI + 6 octets (arbitrary chars)
                + "0064"                // 040 track 100
                + "0000";               // 136 FL 0
        Track t = decoder.decode(new AsterixRecord(62, HexFormat.of().parseHex(hex)));

        assertThat(t.position().latitudeDeg()).isCloseTo(1.0, within(1e-5));
        assertThat(t.position().longitudeDeg()).isCloseTo(2.0, within(1e-5));
        assertThat(t.id().trackNumber()).isEqualTo(100);
    }

    @Test
    void rejectsUnsupportedItem() {
        // FSPEC 0x40 -> FRN2 which this subset decoder does not support.
        assertThatThrownBy(() -> decoder.decode(new AsterixRecord(62, new byte[]{0x40})))
                .isInstanceOf(AsterixDecodeException.class)
                .hasMessageContaining("not supported");
    }

    private static String toHex32(int v) {
        return "%08X".formatted(v);
    }
}
