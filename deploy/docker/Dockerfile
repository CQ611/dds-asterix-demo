# ---------------------------------------------------------------------------
# Multi-stage image for the ASTERIX/DDS microservices.
#
# The default build produces the three service fat-jars (in-memory bus). For the
# distributed RTI Connext path, mount your licensed RTI install and the adapter jar
# at runtime (see docker-compose.yml) - RTI's native libraries cannot be baked into
# a public image.
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY track-domain track-domain
COPY service-asterix-replay service-asterix-replay
COPY service-track-processor service-track-processor
COPY service-track-recorder service-track-recorder
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app
# Service fat-jars
COPY --from=build /src/service-asterix-replay/target/service-asterix-replay.jar   /app/replay.jar
COPY --from=build /src/service-track-processor/target/service-track-processor.jar /app/processor.jar
COPY --from=build /src/service-track-recorder/target/service-track-recorder.jar   /app/recorder.jar
# QoS + sample data
COPY deploy/qos/USER_QOS_PROFILES.xml /app/USER_QOS_PROFILES.xml
COPY deploy/samples /app/samples
COPY deploy/docker/entrypoint.sh /app/entrypoint.sh
RUN chmod +x /app/entrypoint.sh

# APP selects the jar (replay|processor|recorder). RTI bits are optional mounts:
#   /opt/rti/lib/java/nddsjava.jar  and  /opt/rti/lib/<arch>  (native libs)
#   /opt/rti-adapter/dds-adapter-rti.jar
# NOTE: Connext auto-loads USER_QOS_PROFILES.xml from the working dir (/app), so do NOT
# also set NDDS_QOS_PROFILES to it - that loads the file twice and fails with a duplicate
# profile ("::TrackLibrary::Base already exists").
ENV APP=processor \
    RTI_ARCH=x64Linux4gcc8.5.0
ENTRYPOINT ["/app/entrypoint.sh"]
