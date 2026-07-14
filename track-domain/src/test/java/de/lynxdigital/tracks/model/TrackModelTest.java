package de.lynxdigital.tracks.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrackModelTest {

    @Test
    void builderDefaultsStrengthFromSource() {
        Track t = Track.builder(TrackId.of(1)).source(TrackSource.SDPS_CAT062).build();
        assertThat(t.sourceStrength()).isEqualTo(TrackSource.SDPS_CAT062.defaultStrength());
    }

    @Test
    void withCallsignIsANonMutatingCopy() {
        Track original = Track.builder(TrackId.of(1)).callsign(null).build();
        Track named = original.withCallsign("DLH1");

        assertThat(original.callsign()).isNull();
        assertThat(named.callsign()).isEqualTo("DLH1");
        assertThat(named.id()).isEqualTo(original.id());
    }

    @Test
    void positionRejectsOutOfRangeLatitude() {
        assertThatThrownBy(() -> Position.of(91.0, 0.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void velocityNormalisesHeadingIntoZeroTo360() {
        assertThat(Velocity.of(100, 370).headingDeg()).isEqualTo(10.0);
        assertThat(Velocity.of(100, -90).headingDeg()).isEqualTo(270.0);
    }

    @Test
    void trackRejectsTimeOfDayOutOfRange() {
        assertThatThrownBy(() -> Track.builder(TrackId.of(1)).timeOfDaySec(86_400.0).build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
