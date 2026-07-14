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
#  2. It needs no QoS configuration. rtiddsspy is a monitoring tool and matches whatever it
#     discovers - verified against our EXCLUSIVE-ownership writers with both a default spy
#     and one explicitly set to SHARED. (Your own readers are NOT so forgiving: an
#     incompatible QoS means they silently never match. See EXPLANATION.md section 11.)
#
# We cd to /tmp so Connext does not auto-load /app/USER_QOS_PROFILES.xml from the working
# directory: the spy wants stock defaults, not the application's profiles.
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
        -printSample $*"
