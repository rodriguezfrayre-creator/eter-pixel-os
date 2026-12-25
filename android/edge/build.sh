#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/34.0.0:$PATH"
jar="$ANDROID_HOME/platforms/android-34/android.jar"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac --release 8 -encoding UTF-8 -classpath "$jar" -d "$tmp" Edge.java
d8 --min-api 29 --lib "$jar" --output "$tmp" "$tmp/"*.class
cp "$tmp/classes.dex" ../Edge.dex
