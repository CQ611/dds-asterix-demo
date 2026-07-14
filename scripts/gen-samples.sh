#!/usr/bin/env bash
# Regenerate the ASTERIX hex sample feeds under deploy/samples/ from ScenarioData.
source "$(dirname "${BASH_SOURCE[0]}")/env.sh"
cd "$ROOT"
"$MVN" -q -pl track-domain -DskipTests package
java -cp track-domain/target/classes de.lynxdigital.tracks.demo.SampleFileWriter deploy/samples
