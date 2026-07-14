package de.lynxdigital.tracks.asterix;

import de.lynxdigital.tracks.model.Track;

import java.util.HashMap;
import java.util.Map;

/**
 * Dispatches an {@link AsterixRecord} to the {@link AsterixDecoder} registered for its
 * category. The replay service uses one registry configured with a CAT048 decoder (bound
 * to a specific {@link RadarSite}) and a CAT062 decoder.
 */
public final class DecoderRegistry {

    private final Map<Integer, AsterixDecoder> byCategory = new HashMap<>();

    public DecoderRegistry register(AsterixDecoder decoder) {
        byCategory.put(decoder.category(), decoder);
        return this;
    }

    public Track decode(AsterixRecord record) {
        AsterixDecoder decoder = byCategory.get(record.category());
        if (decoder == null) {
            throw new AsterixDecodeException("no decoder registered for CAT" + record.category());
        }
        return decoder.decode(record);
    }

    /** Default registry: CAT048 from the given radar site + CAT062 system tracks. */
    public static DecoderRegistry withDefaults(RadarSite site) {
        return new DecoderRegistry()
                .register(new Cat048Decoder(site))
                .register(new Cat062Decoder());
    }
}
