package de.lynxdigital.tracks.adapter.rti;

import com.rti.dds.domain.DomainParticipant;
import com.rti.dds.domain.DomainParticipantFactory;
import com.rti.dds.infrastructure.StatusKind;
import com.rti.dds.publication.Publisher;
import com.rti.dds.subscription.Subscriber;
import com.rti.dds.topic.Topic;
import de.lynxdigital.tracks.dds.gen.TrackSample;
import de.lynxdigital.tracks.dds.gen.TrackSampleTypeSupport;
import de.lynxdigital.tracks.port.TrackBus;
import de.lynxdigital.tracks.port.TrackReader;
import de.lynxdigital.tracks.port.TrackWriter;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * RTI Connext DDS implementation of {@link TrackBus}: one {@link DomainParticipant} hosting
 * a {@link Publisher} and {@link Subscriber}, handing out {@link RtiTrackWriter}s and
 * {@link RtiTrackReader}s bound to per-topic {@link Topic}s of type {@link TrackSample}.
 *
 * <p>QoS comes from {@code deploy/qos/USER_QOS_PROFILES.xml} (Connext auto-loads it from the
 * working directory or {@code NDDS_QOS_PROFILES}). Each participant/writer/reader is created
 * with a named profile from that file, so reliability, durability, deadline, liveliness and
 * ownership are configured declaratively rather than in code.
 *
 * <p>Instantiated reflectively by {@code de.lynxdigital.tracks.config.BusFactory} when
 * {@code bus=rti}, so nothing in the domain or services links against RTI at compile time.
 */
public final class RtiTrackBus implements TrackBus {

    private static final String QOS_LIBRARY = "TrackLibrary";
    private static final String TYPE_NAME = "de::lynxdigital::tracks::dds::gen::TrackSample";

    private final DomainParticipant participant;
    private final Publisher publisher;
    private final Subscriber subscriber;
    private final Map<String, Topic> topics = new HashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /** Ownership strength for writers this bus creates (a sensor's identity/priority). */
    private final int ownershipStrength;

    public RtiTrackBus(int domainId) {
        this.ownershipStrength = Integer.getInteger("radar.strength",
                readEnvInt("RADAR_STRENGTH", 0));

        DomainParticipantFactory factory = DomainParticipantFactory.get_instance();
        this.participant = factory.create_participant_with_profile(
                domainId, QOS_LIBRARY, "Participant", null, StatusKind.STATUS_MASK_NONE);
        if (participant == null) {
            throw new IllegalStateException("failed to create DomainParticipant on domain " + domainId);
        }
        TrackSampleTypeSupport.register_type(participant, TYPE_NAME);

        this.publisher = participant.create_publisher_with_profile(
                QOS_LIBRARY, "Publisher", null, StatusKind.STATUS_MASK_NONE);
        this.subscriber = participant.create_subscriber_with_profile(
                QOS_LIBRARY, "Subscriber", null, StatusKind.STATUS_MASK_NONE);
    }

    @Override
    public TrackWriter writerFor(String topic) {
        return new RtiTrackWriter(publisher, topicFor(topic), QOS_LIBRARY, ownershipStrength);
    }

    @Override
    public TrackReader readerFor(String topic) {
        return new RtiTrackReader(subscriber, topicFor(topic), QOS_LIBRARY);
    }

    private synchronized Topic topicFor(String name) {
        return topics.computeIfAbsent(name, n -> participant.create_topic_with_profile(
                n, TYPE_NAME, QOS_LIBRARY, "Topic", null, StatusKind.STATUS_MASK_NONE));
    }

    /**
     * Deletes the participant and everything under it. Idempotent, as {@link AutoCloseable}
     * requires: deleting an already-deleted participant crashes inside the RTI native
     * library, so a second call (e.g. a shutdown hook racing try-with-resources) is ignored.
     */
    @Override
    public void close() {
        if (participant != null && closed.compareAndSet(false, true)) {
            participant.delete_contained_entities();
            DomainParticipantFactory.get_instance().delete_participant(participant);
        }
    }

    private static int readEnvInt(String name, int def) {
        String v = System.getenv(name);
        return v != null ? Integer.parseInt(v) : def;
    }
}
