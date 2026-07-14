package de.lynxdigital.tracks.model;

/**
 * Horizontal velocity expressed as ground speed (knots) and heading/track angle
 * (degrees, 0 = North, clockwise).
 */
public record Velocity(double groundSpeedKt, double headingDeg) {

    public Velocity {
        if (groundSpeedKt < 0.0) {
            throw new IllegalArgumentException("ground speed must be >= 0: " + groundSpeedKt);
        }
        // Normalise heading into [0, 360)
        headingDeg = ((headingDeg % 360.0) + 360.0) % 360.0;
    }

    public static final Velocity UNKNOWN = new Velocity(0.0, 0.0);

    public static Velocity of(double groundSpeedKt, double headingDeg) {
        return new Velocity(groundSpeedKt, headingDeg);
    }
}
