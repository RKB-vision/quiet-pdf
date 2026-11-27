#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$PWD/.sdk}"
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
key="${QUIETPDF_KEYSTORE:?Set QUIETPDF_KEYSTORE and QUIETPDF_STOREPASS}"
export QUIETPDF_STOREPASS="${QUIETPDF_STOREPASS:?Set the signing password}"
# Build intermediates belong to this invocation; a rebuilt APK must not pick up stale classes.
mkdir -p build dist
work=$(mktemp -d "$PWD/build/run.XXXXXX")
trap 'rm -r "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" "$work/generated"
"$tools/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets --java "$work/generated" -o "$work/unsigned.apk" "$work/resources.zip"
find app/src/main/java "$work/generated" -name '*.java' -print0 | xargs -0 javac --release 8 -classpath "$platform" -d "$work/classes"
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --lib "$platform" --min-api 23 --output "$work/dex" "$work/classes.jar"
(cd "$work/dex" && zip -q ../unsigned.apk classes.dex)
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias quietpdf --ks-pass env:QUIETPDF_STOREPASS --out dist/QuietPDF.apk "$work/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs dist/QuietPDF.apk
"$tools/zipalign" -c 4 dist/QuietPDF.apk
(cd dist && shasum -a 256 QuietPDF.apk > QuietPDF.apk.sha256)
