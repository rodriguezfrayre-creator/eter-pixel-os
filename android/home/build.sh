#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/34.0.0:$PATH"
jar="$ANDROID_HOME/platforms/android-34/android.jar"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp"/{assets,classes}
cp /usr/share/fonts/ttf-readex-pro/ReadexPro-{Regular,SemiBold}.ttf /usr/share/fonts/OTF/SpaceGrotesk-Bold.otf "$tmp/assets/"
cp ../../assets/{theme.json,MaterialSymbolsRounded.woff2} "$tmp/assets/"
pyftsubset /usr/share/fonts/TTF/JetBrainsMonoNerdFont-Medium.ttf --unicodes='U+0000-00FF,U+2000-206F' --output-file="$tmp/assets/mono.ttf"
python3 - "$tmp/assets" <<'PY'
import sys
from fontTools.ttLib import TTFont
from pathlib import Path
p=Path(sys.argv[1])/"MaterialSymbolsRounded.woff2"
f=TTFont(p)
f.flavor=None
f.save(p.with_suffix(".ttf"))
p.unlink()
PY
javac --release 8 -encoding UTF-8 -classpath "$jar" -d "$tmp/classes" *.java
d8 --min-api 29 --lib "$jar" --output "$tmp" "$tmp/classes/os/eter/home/"*.class
aapt2 compile --dir res -o "$tmp/res.zip"
aapt2 link "$tmp/res.zip" -I "$jar" --manifest AndroidManifest.xml -A "$tmp/assets" -o "$tmp/app.apk"
(cd "$tmp" && jar uf app.apk classes.dex)
zipalign -f 4 "$tmp/app.apk" "$tmp/aligned.apk"
apksigner sign --v4-signing-enabled false --ks "$ETER_KEY" --ks-pass env:ETER_PASS --out ../Home.apk "$tmp/aligned.apk"
