#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Indica el directorio del SDK}"
export PATH="$JAVA_HOME/bin:$PATH"
jar="$ANDROID_HOME/platforms/android-34/android.jar"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"$JAVA_HOME/bin/javac" --release 8 -classpath "$jar" -d "$tmp" Eter.java
"$ANDROID_HOME/build-tools/34.0.0/d8" --min-api 29 --lib "$jar" --output "$tmp" "$tmp/Eter.class"
cp "$tmp/classes.dex" Eter.dex
tools="$ANDROID_HOME/build-tools/34.0.0"
mkdir "$tmp"/{images,wall}
cp wallpaper/original.jpg ../assets/*.jpg "$tmp/images"
"$JAVA_HOME/bin/javac" --release 8 -classpath "$jar" -d "$tmp/wall" wallpaper/*.java
"$tools/d8" --min-api 29 --lib "$jar" --output "$tmp/wall" "$tmp/wall/os/eter/wall/"*.class
"$tools/aapt2" compile --dir wallpaper/res -o "$tmp/resources.zip"
"$tools/aapt2" link "$tmp/resources.zip" -I "$jar" --manifest wallpaper/AndroidManifest.xml -A "$tmp/images" -o "$tmp/app.apk"
(cd "$tmp/wall" && "$JAVA_HOME/bin/jar" uf ../app.apk classes.dex)
"$tools/zipalign" -f 4 "$tmp/app.apk" "$tmp/aligned.apk"
: "${ETER_KEY:?Indica el almacén de firma local}"
"$tools/apksigner" sign --v4-signing-enabled false --ks "$ETER_KEY" --ks-pass env:ETER_PASS --out Wall.apk "$tmp/aligned.apk"
