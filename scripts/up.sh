#!/usr/bin/env bash
# Bring up the distributed DDS setup with the project-local license (./rti-license/rti_license.dat).
#
# Requires the RTI Connext *Java* runtime (nddsjava.jar + native libs + rtiddsgen).
# The pip `rti.connext` package is the Python API and does NOT provide these.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."   # project root

LICENSE="rti-license/rti_license.dat"
if [ ! -f "$LICENSE" ]; then
    echo "Missing license. Put it at: $PWD/$LICENSE" >&2
    exit 1
fi

# Resolve the Connext install: an exported RTI_CONNEXT_HOME wins, otherwise fall back to
# deploy/docker/.env - the same file compose itself reads (see deploy/docker/.env.example).
if [ -z "${RTI_CONNEXT_HOME:-}" ] && [ -f deploy/docker/.env ]; then
    RTI_CONNEXT_HOME=$(grep -E '^RTI_CONNEXT_HOME=' deploy/docker/.env | cut -d= -f2-)
fi
if [ -z "${RTI_CONNEXT_HOME:-}" ]; then
    echo "RTI_CONNEXT_HOME is not set and deploy/docker/.env has no value for it." >&2
    echo "Copy deploy/docker/.env.example to deploy/docker/.env and point it at your" >&2
    echo "RTI Connext Java install (the host bundle with lib/java/nddsjava.jar - not the" >&2
    echo "pip package), or export RTI_CONNEXT_HOME yourself." >&2
    exit 1
fi
export RTI_CONNEXT_HOME

if [ ! -f "$RTI_CONNEXT_HOME/lib/java/nddsjava.jar" ]; then
    echo "No nddsjava.jar under $RTI_CONNEXT_HOME/lib/java - that path is not a Connext Java install." >&2
    exit 1
fi

echo "License:          $PWD/$LICENSE"
echo "RTI_CONNEXT_HOME: $RTI_CONNEXT_HOME"
exec docker compose -f deploy/docker/docker-compose.yml up --build "$@"
