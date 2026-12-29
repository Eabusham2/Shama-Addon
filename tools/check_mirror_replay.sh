#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
javac -d "$build" src/main/java/shama/addon/util/MirrorReplay.java tools/MirrorReplayTest.java
java -cp "$build" MirrorReplayTest
