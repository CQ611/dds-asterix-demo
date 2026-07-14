#!/usr/bin/env bash
# Run the whole pipeline as plain HOST processes over real RTI Connext DDS - no Docker.
#
# Why this exists: host-side GUI tools (RTI Launcher, Admin Console) and a host rtiddsspy
# CANNOT see the Dockerised stack - the containers discover each other by unicast on the
# compose network, and the container->host return path is blocked. Running the services as
# host processes puts them in the same network namespace as your GUI tools, so Admin Console
# just works. Use this when you want to *look* at the traffic; use scripts/up.sh to show the
# containerised microservice deployment.
#
# Usage:
#   scripts/run-native.sh          # start all 5 services in the background
#   scripts/run-native.sh stop     # stop them
#   scripts/run-native.sh status   # what's running
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

PIDDIR=logs
# Bracket the first char so the pattern can never match this script's own command line.
MAIN_PATTERN="[d]e\.lynxdigital\.tracks\..*Main"
mkdir -p "$PIDDIR" recordings

stop_all() {
    local stopped=0
    for pidfile in "$PIDDIR"/*.pid; do
        [ -e "$pidfile" ] || continue
        local pid; pid=$(cat "$pidfile")
        if kill -0 "$pid" 2>/dev/null; then kill "$pid" 2>/dev/null || true; stopped=$((stopped+1)); fi
        rm -f "$pidfile"
    done
    # The shutdown hook blocks until the DDS participant is deleted, so give the JVMs a
    # moment to exit before concluding anything is stuck.
    local waited=0
    while pgrep -f "$MAIN_PATTERN" >/dev/null 2>&1 && [ "$waited" -lt 8 ]; do
        sleep 1
        waited=$((waited + 1))
    done

    # Safety net. Relying on the pid files alone is fragile: if they are lost (deleted,
    # crash, a stray `rm`), stop silently leaves services running, and the next run gets a
    # SECOND processor publishing onto the same topic. With a warm cache in one and a cold
    # cache in the other, that produces output no single-process explanation can account for.
    if pgrep -f "$MAIN_PATTERN" >/dev/null 2>&1; then
        echo "forcing strays that did not exit (no pid file, or hung)" >&2
        pkill -KILL -f "$MAIN_PATTERN" 2>/dev/null || true
    fi
    echo "stopped $stopped process(es)"
}

status_all() {
    local any=0
    for pidfile in "$PIDDIR"/*.pid; do
        [ -e "$pidfile" ] || continue
        local pid; pid=$(cat "$pidfile"); local name; name=$(basename "$pidfile" .pid)
        if kill -0 "$pid" 2>/dev/null; then echo "  running  $name (pid $pid)"; any=1
        else echo "  dead     $name"; fi
    done
    [ "$any" = 1 ] || echo "  nothing running"
}

case "${1:-start}" in
    stop)   stop_all; exit 0 ;;
    status) status_all; exit 0 ;;
esac

# --- locate RTI (env var, else the compose .env) ---
if [ -z "${RTI_CONNEXT_HOME:-}" ] && [ -f deploy/docker/.env ]; then
    RTI_CONNEXT_HOME=$(grep -E '^RTI_CONNEXT_HOME=' deploy/docker/.env | cut -d= -f2-)
fi
: "${RTI_CONNEXT_HOME:?set RTI_CONNEXT_HOME, or put it in deploy/docker/.env}"
[ -f "$RTI_CONNEXT_HOME/lib/java/nddsjava.jar" ] || {
    echo "No nddsjava.jar under $RTI_CONNEXT_HOME/lib/java - not a Connext Java install." >&2; exit 1; }

ARCH="${RTI_ARCH:-x64Linux4gcc8.5.0}"
export NDDSHOME="$RTI_CONNEXT_HOME"
export RTI_LICENSE_FILE="$PWD/rti-license/rti_license.dat"
[ -f "$RTI_LICENSE_FILE" ] || { echo "Missing license at $RTI_LICENSE_FILE" >&2; exit 1; }

# Load QoS explicitly. We run from the project root, which has no USER_QOS_PROFILES.xml, so
# Connext's working-directory auto-load can't also pick it up (loading it twice fails with
# "::TrackLibrary::Base already exists").
export NDDS_QOS_PROFILES="$PWD/deploy/qos/USER_QOS_PROFILES.xml"

ADAPTER=dds-adapter-rti/target/dds-adapter-rti.jar
[ -f "$ADAPTER" ] || { echo "Build the adapter first: NDDSHOME=$RTI_CONNEXT_HOME mvn -Prti -pl dds-adapter-rti -am package" >&2; exit 1; }
for j in service-asterix-replay service-track-processor service-track-recorder; do
    [ -f "$j/target/$j.jar" ] || { echo "Build the services first: mvn -DskipTests package" >&2; exit 1; }
done

RTI_CP="$RTI_CONNEXT_HOME/lib/java/nddsjava.jar:$ADAPTER"
LIBPATH="-Djava.library.path=$RTI_CONNEXT_HOME/lib/$ARCH"
COMMON="-Dbus=rti -Ddds.domain=${DDS_DOMAIN:-42}"

start() {                     # start <name> <jar> <mainclass> [extra -D...]
    local name=$1 jar=$2 main=$3; shift 3
    # shellcheck disable=SC2086
    java $LIBPATH $COMMON "$@" -cp "$jar:$RTI_CP" "$main" > "$PIDDIR/$name.log" 2>&1 &
    echo $! > "$PIDDIR/$name.pid"
    echo "  started $name (pid $!) -> $PIDDIR/$name.log"
}

if pgrep -f "$MAIN_PATTERN" >/dev/null 2>&1; then
    echo "Services are already running. Starting a second set would put duplicate publishers" >&2
    echo "on the same DDS domain and make the output meaningless. Stop them first:" >&2
    echo "  scripts/run-native.sh stop" >&2
    exit 1
fi

echo "Starting native DDS pipeline on domain ${DDS_DOMAIN:-42}..."
start processor       service-track-processor/target/service-track-processor.jar \
      de.lynxdigital.tracks.processor.ProcessorMain -Downer.deadline=1.5
start recorder        service-track-recorder/target/service-track-recorder.jar \
      de.lynxdigital.tracks.recorder.RecorderMain -Drecording.file=recordings/system-tracks-native.csv
start replay-primary  service-asterix-replay/target/service-asterix-replay.jar \
      de.lynxdigital.tracks.replay.ReplayMain -Dradar.strength=30 -Dradar.sic=10 \
      -Dsample.file=deploy/samples/radar-primary.ast.hex
start replay-backup   service-asterix-replay/target/service-asterix-replay.jar \
      de.lynxdigital.tracks.replay.ReplayMain -Dradar.strength=20 -Dradar.sic=11 \
      -Dsample.file=deploy/samples/radar-backup.ast.hex
start replay-sdps     service-asterix-replay/target/service-asterix-replay.jar \
      de.lynxdigital.tracks.replay.ReplayMain -Dradar.strength=40 \
      -Dsample.file=deploy/samples/system.ast.hex

cat <<EOF

Pipeline is running as host processes. Now host-side tools can see it:

  RTI Launcher / Admin Console:   NDDSHOME=$RTI_CONNEXT_HOME $RTI_CONNEXT_HOME/bin/rtilauncher
  Command-line spy:               $RTI_CONNEXT_HOME/bin/rtiddsspy -domainId ${DDS_DOMAIN:-42} -printSample
  Recorded output:                recordings/system-tracks-native.csv
  Failover demo:                  kill \$(cat $PIDDIR/replay-primary.pid) \$(cat $PIDDIR/replay-sdps.pid)

  Stop everything:                scripts/run-native.sh stop
EOF
