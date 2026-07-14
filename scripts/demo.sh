#!/usr/bin/env bash
# Run the in-process end-to-end demo (replay -> processor -> recorder, in-memory bus).
source "$(dirname "${BASH_SOURCE[0]}")/env.sh"
cd "$ROOT"
"$MVN" -q -pl track-domain -DskipTests package
java -cp track-domain/target/classes de.lynxdigital.tracks.demo.LocalDemo
