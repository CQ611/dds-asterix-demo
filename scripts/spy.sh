#!/usr/bin/env bash
# Watch live DDS traffic with rtiddsspy. Requires the stack to be running (scripts/up.sh).
#
# Two non-obvious requirements, both handled here:
#
#  1. The spy must run INSIDE the compose network. The services discover each other by
#     unicast (NDDS_DISCOVERY_PEERS = compose service names) because Docker's bridge does
#     not reliably pass the multicast that RTPS discovery normally uses. A spy on the host
#     would therefore discover nothing. `docker compose exec` puts it on the same network
#     and it inherits NDDS_DISCOVERY_PEERS + RTI_LICENSE_FILE from the container env.
#
#  2. It must use a QoS profile with EXCLUSIVE ownership. OWNERSHIP is a "must match"
#     policy: our writers are EXCLUSIVE, rtiddsspy defaults to SHARED, so with default QoS
#     it prints "New writer ..." but never any samples. TrackLibrary::TrackReader matches.
#     (-useFirstPublicationQos does NOT help - it only adopts RELIABILITY and DURABILITY.)
#
# We cd to /tmp rather than /app so the QoS file is loaded exactly once: Connext
# auto-loads USER_QOS_PROFILES.xml from the working directory, and passing -qosFile for the
# same file from /app would load it twice ("::TrackLibrary::Base already exists").
#
# Usage:
#   scripts/spy.sh                              # all topics, with sample values
#   scripts/spy.sh -topicRegex SystemTracks     # just the processor's output
#   scripts/spy.sh -showEntityQos               # debug why something isn't matching
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

COMPOSE_FILE=deploy/docker/docker-compose.yml
DOMAIN="${DDS_DOMAIN:-42}"

if ! docker compose -f "$COMPOSE_FILE" ps --services --filter status=running 2>/dev/null | grep -q processor; then
    echo "The 'processor' container isn't running. Start the stack first: scripts/up.sh" >&2
    exit 1
fi

exec docker compose -f "$COMPOSE_FILE" exec processor sh -c \
    "cd /tmp && NDDSHOME=/opt/rti /opt/rti/bin/rtiddsspy \
        -domainId ${DOMAIN} \
        -qosFile /app/USER_QOS_PROFILES.xml \
        -qosProfile TrackLibrary::TrackReader \
        -printSample $*"
