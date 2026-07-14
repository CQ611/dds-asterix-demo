package de.lynxdigital.tracks.adapter.rti;

import com.rti.dds.domain.DomainParticipantFactory;
import com.rti.dds.infrastructure.InstanceHandle_t;
import com.rti.dds.infrastructure.StatusKind;
import com.rti.dds.publication.DataWriter;
import com.rti.dds.publication.DataWriterAdapter;
import com.rti.dds.publication.DataWriterQos;
import com.rti.dds.publication.LivelinessLostStatus;
import com.rti.dds.publication.OfferedDeadlineMissedStatus;
import com.rti.dds.publication.OfferedIncompatibleQosStatus;
import com.rti.dds.publication.Publisher;
import com.rti.dds.topic.Topic;
import de.lynxdigital.tracks.dds.gen.TrackSample;
import de.lynxdigital.tracks.dds.gen.TrackSampleDataWriter;
import de.lynxdigital.tracks.model.Track;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.port.TrackWriter;

/**
 * DDS {@code DataWriter<TrackSample>} behind the {@link TrackWriter} port.
 *
 * <p>The writer is created with a QoS profile and then its {@code OWNERSHIP_STRENGTH} is set
 * from this sensor's configured strength. Under {@code OWNERSHIP = EXCLUSIVE} that is what
 * lets a primary radar override a backup, with Connext performing automatic failover when
 * the primary stops meeting its deadline/liveliness contract.
 */
final class RtiTrackWriter implements TrackWriter {

    private final TrackSampleDataWriter writer;
    private final TrackSample buffer = new TrackSample();
    private final InstanceHandle_t handle = InstanceHandle_t.HANDLE_NIL;

    RtiTrackWriter(Publisher publisher, Topic topic, String qosLibrary, int ownershipStrength) {
        String topicName = topic.get_name();
        DataWriterQos qos = new DataWriterQos();
        DomainParticipantFactory.get_instance()
                .get_datawriter_qos_from_profile(qos, qosLibrary, "TrackWriter");
        qos.ownership_strength.value = ownershipStrength;

        // Surface the statuses that otherwise fail silently: an incompatible writer simply
        // never matches, and a missed offered deadline is what triggers ownership failover.
        DataWriterAdapter statusListener = new DataWriterAdapter() {
            @Override
            public void on_offered_deadline_missed(DataWriter w, OfferedDeadlineMissedStatus s) {
                System.err.printf("[dds] %s: offered DEADLINE missed (total=%d)%n",
                        topicName, s.total_count);
            }

            @Override
            public void on_offered_incompatible_qos(DataWriter w, OfferedIncompatibleQosStatus s) {
                System.err.printf("[dds] %s: INCOMPATIBLE QoS - last policy id=%d (total=%d)%n",
                        topicName, s.last_policy_id, s.total_count);
            }

            @Override
            public void on_liveliness_lost(DataWriter w, LivelinessLostStatus s) {
                System.err.printf("[dds] %s: LIVELINESS lost (total=%d)%n", topicName, s.total_count);
            }
        };

        this.writer = (TrackSampleDataWriter) publisher.create_datawriter(topic, qos, statusListener,
                StatusKind.OFFERED_DEADLINE_MISSED_STATUS
                        | StatusKind.OFFERED_INCOMPATIBLE_QOS_STATUS
                        | StatusKind.LIVELINESS_LOST_STATUS);
        if (writer == null) {
            throw new IllegalStateException("failed to create DataWriter for " + topicName);
        }
    }

    @Override
    public void write(Track track) {
        TrackMapper.copyInto(track, buffer);
        writer.write(buffer, handle);
    }

    @Override
    public void dispose(TrackId id) {
        // Only the key matters: dispose identifies the instance, it does not carry data.
        buffer.trackNumber = id.trackNumber();
        writer.dispose(buffer, InstanceHandle_t.HANDLE_NIL);
    }

    @Override
    public void close() {
        writer.get_publisher().delete_datawriter(writer);
    }
}
