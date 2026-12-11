#!/usr/bin/env bash
# Build CYBERAI Guardian APK without Gradle (host has Gradle 4.10.3, too old for AGP).
# Pipeline: aapt2 compile/link -> javac -> d8 -> zip -> zipalign -> apksigner.
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35"
BUILD="$PROJECT_DIR/build"
KEYSTORE="${CYBERAI_KEYSTORE:-$HOME/.openclaw/workspace-main/projects/cyberai-guardian-android/keystore/guardian-debug.jks}"
KEY_ALIAS="guardian"
KEY_PASS="${CYBERAI_KEY_PASS:-cyberai-dev}"

rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/generated" "$BUILD/classes" "$BUILD/dex" "$BUILD/res" "$BUILD/assets"

echo "==> aapt2 compile resources"
"$BT/aapt2" compile --dir "$PROJECT_DIR/res" -o "$BUILD/compiled/res.zip"

echo "==> aapt2 link"
"$BT/aapt2" link \
  -o "$BUILD/generated/base.apk" \
  -I "$PLATFORM/android.jar" \
  --manifest "$PROJECT_DIR/AndroidManifest.xml" \
  -R "$BUILD/compiled/res.zip" \
  --java "$BUILD/generated" \
  --min-sdk-version 29 \
  --target-sdk-version 35 \
  --version-code 1 \
  --version-name 1.0.0 \
  --auto-add-overlay

echo "==> javac"
SRCS=$(find "$PROJECT_DIR/src" "$BUILD/generated" -name '*.java' 2>/dev/null)
javac --release 17 -nowarn \
  -classpath "$PLATFORM/android.jar" \
  -d "$BUILD/classes" $SRCS

if [ -z "$(find "$BUILD/classes" -name '*.class' -print -quit)" ]; then
  echo "!! no class files produced — javac failed"; exit 1
fi

echo "==> d8 dex"
find "$BUILD/classes" -name '*.class' > "$BUILD/classlist.txt"
"$BT/d8" --lib "$PLATFORM/android.jar" \
  --min-api 29 --output "$BUILD/dex" \
  @"$BUILD/classlist.txt"

echo "==> package"
cp "$BUILD/generated/base.apk" "$BUILD/unsigned.apk"
python3 - "$BUILD/unsigned.apk" "$BUILD/dex/classes.dex" <<'PY'
import sys, zipfile, shutil, os
apk, dex = sys.argv[1], sys.argv[2]
tmp = apk + ".tmp"
with zipfile.ZipFile(apk, 'r') as zin, \
     zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        if item.filename == 'classes.dex':
            continue
        zout.writestr(item, zin.read(item.filename))
    zout.write(dex, 'classes.dex')
shutil.move(tmp, apk)
print("classes.dex embedded:", os.path.getsize(dex), "bytes")
PY

echo "==> zipalign"
"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "==> signing"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v -keystore "$KEYSTORE" -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -dname "CN=CYBERAI Guardian, OU=Prototype, O=CYBERAI, L=Kali, S=NY, C=US"
  echo "created signing keystore"
fi
"$BT/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --out "$PROJECT_DIR/CYBERAI-Guardian.apk" "$BUILD/aligned.apk"

echo "==> verify"
"$BT/apksigner" verify --print-certs "$PROJECT_DIR/CYBERAI-Guardian.apk" | head -20
"$BT/aapt" dump badging "$PROJECT_DIR/CYBERAI-Guardian.apk" | head -6
sha256sum "$PROJECT_DIR/CYBERAI-Guardian.apk"
ls -la "$PROJECT_DIR/CYBERAI-Guardian.apk"
