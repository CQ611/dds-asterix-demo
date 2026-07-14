#!/usr/bin/env bash
# Sourced by the other scripts. Uses JAVA_HOME/mvn from your PATH if present, otherwise
# falls back to a local JDK 21 + Maven under ~/.local/opt (as set up for this project).
set -euo pipefail

if ! command -v java >/dev/null 2>&1 || ! java -version 2>&1 | grep -q '"21'; then
    for jdk in "$HOME"/.local/opt/jdk-21*; do
        [ -d "$jdk" ] && export JAVA_HOME="$jdk" && export PATH="$jdk/bin:$PATH" && break
    done
fi

if command -v mvn >/dev/null 2>&1; then
    MVN=mvn
elif [ -x "$HOME/.local/opt/apache-maven-3.9.9/bin/mvn" ]; then
    MVN="$HOME/.local/opt/apache-maven-3.9.9/bin/mvn"
else
    echo "Maven not found. Install Maven 3.9+ or place it under ~/.local/opt." >&2
    exit 1
fi
export MVN

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export ROOT
