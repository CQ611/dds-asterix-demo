package de.lynxdigital.tracks.model;

/**
 * Identity of the sensor that produced a sample: the ASTERIX <em>Data Source Identifier</em>
 * (SAC = System Area Code, SIC = System Identification Code), carried by I048/010 and
 * I062/010.
 *
 * <p>This is the domain stand-in for the DDS <em>owner</em> of an instance. Real Connext
 * identifies the owning writer by its instance handle; we cannot see writer handles from the
 * domain layer, so {@link de.lynxdigital.tracks.service.TrackCorrelator} keys ownership on the
 * sensor identity that ASTERIX already puts on the wire.
 *
 * @param sac System Area Code
 * @param sic System Identification Code
 */
public record SourceId(int sac, int sic) {

    public SourceId {
        if (sac < 0 || sac > 255) {
            throw new IllegalArgumentException("SAC out of range 0..255: " + sac);
        }
        if (sic < 0 || sic > 255) {
            throw new IllegalArgumentException("SIC out of range 0..255: " + sic);
        }
    }

    public static SourceId of(int sac, int sic) {
        return new SourceId(sac, sic);
    }

    /** Unknown/unstated source. Used when a record carries no Data Source Identifier. */
    public static final SourceId UNKNOWN = new SourceId(0, 0);

    @Override
    public String toString() {
        return sac + "/" + sic;
    }
}
