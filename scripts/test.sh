#!/usr/bin/env bash
# Build everything and run the full unit-test suite (no DDS needed).
source "$(dirname "${BASH_SOURCE[0]}")/env.sh"
cd "$ROOT"
"$MVN" -DskipTests=false test "$@"
