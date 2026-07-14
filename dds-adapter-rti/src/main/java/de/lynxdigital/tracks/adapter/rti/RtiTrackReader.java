package de.lynxdigital.tracks.adapter.rti;

import com.rti.dds.infrastructure.RETCODE_NO_DATA;
import com.rti.dds.infrastructure.ResourceLimitsQosPolicy;
import com.rti.dds.infrastructure.StatusKind;
import com.rti.dds.subscription.DataReader;
import com.rti.dds.subscription.DataReaderAdapter;
import com.rti.dds.subscription.InstanceStateKind;
import com.rti.dds.subscription.LivelinessChangedStatus;
import com.rti.dds.subscription.RequestedDeadlineMissedStatus;
import com.rti.dds.subscription.RequestedIncompatibleQosStatus;
import com.rti.dds.subscription.SampleInfo;
import com.rti.dds.subscription.SampleInfoSeq;
import com.rti.dds.subscription.SampleLostStatus;
import com.rti.dds.subscription.SampleStateKind;
import com.rti.dds.subscription.Subscriber;
import com.rti.dds.subscription.ViewStateKind;
import com.rti.dds.topic.Topic;
import de.lynxdigital.tracks.dds.gen.TrackSample;
import de.lynxdigital.tracks.dds.gen.TrackSampleDataReader;
import de.lynxdigital.tracks.dds.gen.TrackSampleSeq;
import de.lynxdigital.tracks.model.TrackId;
import de.lynxdigital.tracks.port.TrackListener;
import de.lynxdigital.tracks.port.TrackReader;

/**
 * DDS {@code DataReader<TrackSample>} behind the {@link TrackReader} port. Delivery is
 * event-driven: an on-data-available listener take()s new samples and forwards them to the
 * registered {@link TrackListener}.
 *
 * <p>The listener also reports the QoS statuses that matter operationally - requested deadline
 * missed, liveliness changed, incompatible QoS and samples lost. Without these a DDS
 * application fails silently: an incompatible reader simply never receives anything, and a
 * missed deadline is exactly the event that drives ownership failover.
 */
final class RtiTrackReader implements TrackReader {

    private final TrackSampleDataReader reader;
    private final String topicName;

    RtiTrackReader(Subscriber subscriber, Topic topic, String qosLibrary) {
        this.topicName = topic.get_name();
        this.reader = (TrackSampleDataReader) subscriber.create_datareader_with_profile(
                topic, qosLibrary, "TrackReader", null, StatusKind.STATUS_MASK_NONE);
        if (reader == null) {
            throw new IllegalStateException("failed to create DataReader for " + topicName);
        }
    }

    @Override
    public Subscription subscribe(TrackListener listener) {
        DataReaderAdapter bridge = new DataReaderAdapter() {
            @Override
            public void on_data_available(DataReader r) {
                drain(listener);
            }

            @Override
            public void on_requested_deadline_missed(DataReader r, RequestedDeadlineMissedStatus s) {
                System.err.printf("[dds] %s: requested DEADLINE missed (total=%d)%n",
                        topicName, s.total_count);
            }

            @Override
            public void on_requested_incompatible_qos(DataReader r, RequestedIncompatibleQosStatus s) {
                // The silent killer: a mismatch here means data never arrives at all.
                System.err.printf("[dds] %s: INCOMPATIBLE QoS - last policy id=%d (total=%d)%n",
                        topicName, s.last_policy_id, s.total_count);
            }

            @Override
            public void on_liveliness_changed(DataReader r, LivelinessChangedStatus s) {
                System.err.printf("[dds] %s: liveliness changed (alive=%d, not_alive=%d)%n",
                        topicName, s.alive_count, s.not_alive_count);
            }

            @Override
            public void on_sample_lost(DataReader r, SampleLostStatus s) {
                System.err.printf("[dds] %s: sample lost (total=%d)%n", topicName, s.total_count);
            }
        };
        reader.set_listener(bridge, StatusKind.DATA_AVAILABLE_STATUS
                | StatusKind.REQUESTED_DEADLINE_MISSED_STATUS
                | StatusKind.REQUESTED_INCOMPATIBLE_QOS_STATUS
                | StatusKind.LIVELINESS_CHANGED_STATUS
                | StatusKind.SAMPLE_LOST_STATUS);
        return () -> reader.set_listener(null, StatusKind.STATUS_MASK_NONE);
    }

    private void drain(TrackListener listener) {
        TrackSampleSeq data = new TrackSampleSeq();
        SampleInfoSeq infos = new SampleInfoSeq();
        try {
            reader.take(data, infos,
                    ResourceLimitsQosPolicy.LENGTH_UNLIMITED,
                    SampleStateKind.ANY_SAMPLE_STATE,
                    ViewStateKind.ANY_VIEW_STATE,
                    InstanceStateKind.ANY_INSTANCE_STATE);
            for (int i = 0; i < data.size(); i++) {
                SampleInfo info = (SampleInfo) infos.get(i);
                TrackSample sample = (TrackSample) data.get(i);
                if (info.valid_data) {
                    listener.onTrack(TrackMapper.toDomain(sample));
                } else if (info.instance_state == InstanceStateKind.NOT_ALIVE_DISPOSED_INSTANCE_STATE) {
                    listener.onDisposed(keyOf(info));
                }
            }
        } catch (RETCODE_NO_DATA ignored) {
            // no samples currently available
        } finally {
            reader.return_loan(data, infos);
        }
    }

    /**
     * Recover the instance key of a dispose notification.
     *
     * <p>When {@code valid_data == false} the sample buffer holds no usable data - only the
     * instance is identified - so the key must be read back from the reader with
     * {@code get_key_value()} rather than by reading fields off the sample.
     */
    private TrackId keyOf(SampleInfo info) {
        TrackSample keyHolder = new TrackSample();
        reader.get_key_value(keyHolder, info.instance_handle);
        return TrackMapper.keyOf(keyHolder);
    }

    @Override
    public void close() {
        reader.get_subscriber().delete_datareader(reader);
    }
}
