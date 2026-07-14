package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class Cat048DecoderTest {

    private final RadarSite site = new RadarSite(25, 10, 50.0, 10.0, 30);
    private final Cat048Decoder decoder = new Cat048Decoder(site);

    @Test
    @DisplayName("decodes a hand-built CAT048 record with independently computed field values")
    void decodesKnownRecord() {
        // FSPEC D5 D4 selects items 010,140,040,090,220,240,161,200.
        // 140: 0x000100 = 256 counts / 128  -> 2.0 s
        // 040: rho 0x0A00=2560 /256 -> 10 NM;  theta 0x2000=8192 * 360/65536 -> 45 deg
        // 090: 0x0190=400 * 0.25 -> FL100 -> 10000 ft
        // 240: "TEST" packed as 6-bit chars
        // 161: 0x002A -> track 42
        // 200: gs 0x0666=1638 * 2^-14 * 3600 -> ~359.96 kt;  heading 0x4000 -> 90 deg
        byte[] body = HexFormat.of().parseHex(
                "D5D4" + "190A" + "000100" + "0A002000" + "0190"
                        + "3C4B26" + "5054D4820820" + "002A" + "06664000");

        Track t = decoder.decode(new AsterixRecord(48, body));

        assertThat(t.id().trackNumber()).isEqualTo(42);
        assertThat(t.icao24()).isEqualTo("3C4B26");
        assertThat(t.callsign()).isEqualTo("TEST");
        assertThat(t.timeOfDaySec()).isEqualTo(2.0);
        assertThat(t.source()).isEqualTo(TrackSource.RADAR_CAT048);
        assertThat(t.sourceStrength()).isEqualTo(30);

        assertThat(t.velocity().groundSpeedKt()).isCloseTo(359.96, within(0.1));
        assertThat(t.velocity().headingDeg()).isCloseTo(90.0, within(0.01));

        // Polar (10 NM @ 45deg) projected around the 50N/10E site.
        assertThat(t.position().altitudeFt()).isCloseTo(10_000, within(1.0));
        assertThat(t.position().latitudeDeg()).isCloseTo(50.11785, within(0.0005));
        assertThat(t.position().longitudeDeg()).isCloseTo(10.18334, within(0.0005));
    }

    @Test
    @DisplayName("encode -> decode round-trips every supported field")
    void roundTripsThroughEncoder() {
        AsterixRecord record = AsterixEncoder.cat048(
                25, 10, /*tod*/ 1234.5, /*rho*/ 55.25, /*theta*/ 123.0,
                /*alt*/ 37_000, /*icao*/ "AABBCC", /*callsign*/ "BAW42", /*track*/ 4001,
                /*gs*/ 480.0, /*hdg*/ 275.0);

        Track t = decoder.decode(record);

        assertThat(t.id().trackNumber()).isEqualTo(4001);
        assertThat(t.icao24()).isEqualTo("AABBCC");
        assertThat(t.callsign()).isEqualTo("BAW42");
        assertThat(t.timeOfDaySec()).isCloseTo(1234.5, within(0.01));
        assertThat(t.position().altitudeFt()).isCloseTo(37_000, within(1.0));
        assertThat(t.velocity().groundSpeedKt()).isCloseTo(480.0, within(0.2));
        assertThat(t.velocity().headingDeg()).isCloseTo(275.0, within(0.02));
    }

    @Test
    void rejectsWrongCategory() {
        assertThatThrownBy(() -> decoder.decode(new AsterixRecord(62, new byte[]{0x00})))
                .isInstanceOf(AsterixDecodeException.class)
                .hasMessageContaining("CAT62");
    }

    @Test
    void rejectsUnsupportedCompoundItem() {
        // FSPEC 0x02 -> only FRN7 (I048/130 Radar Plot Characteristics) present.
        assertThatThrownBy(() -> decoder.decode(new AsterixRecord(48, new byte[]{0x02})))
                .isInstanceOf(AsterixDecodeException.class)
                .hasMessageContaining("I048/130");
    }

    @Test
    void rejectsTruncatedRecord() {
        // FSPEC 0x80 -> FRN1 (I048/010) present but its 2 octets are missing.
        assertThatThrownBy(() -> decoder.decode(new AsterixRecord(48, new byte[]{(byte) 0x80})))
                .isInstanceOf(AsterixDecodeException.class)
                .hasMessageContaining("unexpected end of record");
    }
}
