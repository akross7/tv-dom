#!/usr/bin/env bash
# Builds dist/tvdom.apk with the bare Android SDK tools (no Gradle).
set -euo pipefail
cd "$(dirname "$0")/app"
SDK="${ANDROID_HOME:?set ANDROID_HOME}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
JAR="$SDK/platforms/android-34/android.jar"
KS="${KEYSTORE:-$HOME/.tvdom/debug.keystore}"
B=build
rm -rf "$B" ../dist && mkdir -p "$B/gen" "$B/classes" "$B/dex" ../dist "$(dirname "$KS")"
"$BT/aapt2" compile --dir res -o "$B/res.zip"
"$BT/aapt2" link -o "$B/base.apk" -I "$JAR" --manifest AndroidManifest.xml --java "$B/gen" \
  --min-sdk-version 30 --target-sdk-version 30 "$B/res.zip"
javac -nowarn -Xlint:-options --release 11 -classpath "$JAR" -d "$B/classes" $(find src "$B/gen" -name '*.java')
"$BT/d8" --min-api 30 --lib "$JAR" --output "$B/dex" $(find "$B/classes" -name '*.class')
cp "$B/base.apk" "$B/unsigned.apk"
(cd "$B/dex" && zip -q -u ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$B/unsigned.apk" "$B/aligned.apk"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
  -alias tvdom -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=tvdom" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --out ../dist/tvdom.apk "$B/aligned.apk"
ls -l ../dist/tvdom.apk
