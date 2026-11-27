#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$PWD/.sdk}"
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
key="${QUIETPDF_KEYSTORE:?Set QUIETPDF_KEYSTORE and QUIETPDF_STOREPASS}"
export QUIETPDF_STOREPASS="${QUIETPDF_STOREPASS:?Set the signing password}"
mkdir -p build/classes build/dex build/generated dist
"$tools/aapt2" compile --dir app/src/main/res -o build/resources.zip
"$tools/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets --java build/generated -o build/resources.apk build/resources.zip
javac --release 8 -classpath "$platform" -d build/classes $(find app/src/main/java build/generated -name '*.java')
jar cf build/classes.jar -C build/classes .
"$tools/d8" --lib "$platform" --min-api 23 --output build/dex build/classes.jar
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$tools/apksigner" sign --ks "$key" --ks-key-alias quietpdf --ks-pass env:QUIETPDF_STOREPASS --out dist/QuietPDF.apk build/aligned.apk
"$tools/apksigner" verify --verbose --print-certs dist/QuietPDF.apk
"$tools/zipalign" -c 4 dist/QuietPDF.apk
(cd dist && shasum -a 256 QuietPDF.apk > QuietPDF.apk.sha256)
