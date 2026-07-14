#!/usr/bin/env sh
# Launches one service, adding the RTI adapter + native libs to the classpath/library-path
# if they are mounted.
#
# Note: compose sets BUS=rti, so the RTI mounts are REQUIRED. If they are missing the service
# fails fast with a clear error from BusFactory rather than silently doing something useless -
# an in-memory bus cannot carry data between containers, so there is nothing to fall back to.
set -eu

case "$APP" in
    replay)    JAR=/app/replay.jar;    MAIN=de.lynxdigital.tracks.replay.ReplayMain ;;
    processor) JAR=/app/processor.jar; MAIN=de.lynxdigital.tracks.processor.ProcessorMain ;;
    recorder)  JAR=/app/recorder.jar;  MAIN=de.lynxdigital.tracks.recorder.RecorderMain ;;
    *) echo "unknown APP='$APP' (expected replay|processor|recorder)"; exit 2 ;;
esac

CP="$JAR"
LIBPATH=""
if [ -f /opt/rti-adapter/dds-adapter-rti.jar ] && [ -f /opt/rti/lib/java/nddsjava.jar ]; then
    CP="$CP:/opt/rti-adapter/dds-adapter-rti.jar:/opt/rti/lib/java/nddsjava.jar"
    LIBPATH="-Djava.library.path=/opt/rti/lib/${RTI_ARCH}"
    echo "[entrypoint] RTI Connext detected - using DDS transport."
elif [ "${BUS:-}" = "rti" ]; then
    echo "[entrypoint] ERROR: BUS=rti but RTI is not mounted." >&2
    echo "[entrypoint] Expected /opt/rti/lib/java/nddsjava.jar and /opt/rti-adapter/dds-adapter-rti.jar." >&2
    echo "[entrypoint] Set RTI_CONNEXT_HOME (deploy/docker/.env) and build the adapter:" >&2
    echo "[entrypoint]   mvn -Prti -pl dds-adapter-rti -am package" >&2
    exit 3
else
    echo "[entrypoint] RTI not mounted; BUS=${BUS:-inmemory} (single-process only, no cross-container traffic)."
fi

exec java ${LIBPATH} ${JAVA_OPTS:-} -cp "$CP" "$MAIN"
