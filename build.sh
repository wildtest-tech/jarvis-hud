#!/usr/bin/env bash
# Build script for the JARVIS HUD app (no Gradle: aapt2 + javac + d8 + apksigner).
set -euo pipefail
cd "$(dirname "$0")"

SDK="$HOME/android-sdk"
BT="$SDK/build-tools/36.0.0"
AJ="$SDK/platforms/android-34/android.jar"

# The SDK's own aapt2/zipalign binaries are x86_64 and cannot run on this
# ARM device, so use Termux's aapt2 (same tool, native build) and skip
# zipalign (only a performance optimisation, not required to install).
AAPT2="$(command -v aapt2)"
DEX="bash $BT/d8"
SIGN="$(command -v apksigner)"

rm -rf build
mkdir -p build/gen build/obj

echo "[1/6] compiling resources"
"$AAPT2" compile --dir res -o build/res.zip

echo "[2/6] linking APK + generating R.java"
"$AAPT2" link \
  -o build/base.apk \
  -I "$AJ" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 21 \
  --target-sdk-version 34 \
  --java build/gen \
  build/res.zip

echo "[3/6] compiling Java"
mapfile -t SOURCES < <(find src build/gen -name '*.java')
javac --release 11 -nowarn -cp "$AJ" -d build/obj "${SOURCES[@]}"

echo "[4/6] dexing"
mapfile -t CLASSES < <(find build/obj -name '*.class')
$DEX --release --min-api 21 --lib "$AJ" --output build "${CLASSES[@]}"

echo "[5/6] packaging"
cp build/base.apk build/app-unsigned.apk
(cd build && zip -q -j app-unsigned.apk classes.dex)

KS=debug.keystore
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias androiddebugkey \
    -storepass android -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi

echo "[6/6] signing"
$SIGN sign \
  --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out build/jarvis-hud.apk build/app-unsigned.apk

$SIGN verify --print-certs build/jarvis-hud.apk | head -3
echo "OK -> $PWD/build/jarvis-hud.apk"
