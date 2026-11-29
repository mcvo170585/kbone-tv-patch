#!/usr/bin/env bash
# Rebuild the TV patch from YOUR OWN KBONE.apk. Nothing proprietary is in this repo.
set -euo pipefail

: "${1:?usage: build.sh /path/to/KBONE.apk}"

SRC_APK="$1"
WORK="${PWD}/build"
JAR="${PWD}/apktool.jar"                 # apktool 2.x
SDK="${ANDROID_HOME:-$HOME/Documents/Android/Sdk}"
BUILD_TOOLS="$SDK/build-tools/36.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
KEYSTORE="${PWD}/keystore/debug.jks"
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"

mkdir -p "$WORK" "$(dirname "$KEYSTORE")"
cp "$SRC_APK" "$WORK/original.apk"

# 1. decode (do this once; apply docs/PATCHES.md by hand to the decoded tree)
if [ ! -d "$WORK/decoded" ]; then
  java -jar "$JAR" d -o "$WORK/decoded" "$WORK/original.apk"
  echo "Decoded. Now apply every change in docs/PATCHES.md, then run this script again."
  exit 0
fi

# 2. build the virtual mouse dex
rm -rf "$WORK/classes" "$WORK/dex"
mkdir -p "$WORK/classes" "$WORK/dex"
javac -source 8 -target 8 -cp "$PLATFORM" \
  -d "$WORK/classes" "$REPO_ROOT/TvMouse.java"
# All .class files, including the anonymous inner classes (TvMouse$1, ...);
# passing only TvMouse.class produces a dex that crashes with
# NoClassDefFoundError: Lcom/kbvision/android/kbone/TvMouse$1;
"$BUILD_TOOLS/d8" --min-api 21 --lib "$PLATFORM" \
  --output "$WORK/dex" "$WORK"/classes/com/kbvision/android/kbone/*.class

# 3. rebuild, append dex, align, sign
java -jar "$JAR" b -o "$WORK/patched-unsigned.apk" "$WORK/decoded"
cp "$WORK/dex/classes.dex" "$WORK/classes9.dex"
(cd "$WORK" && zip -u patched-unsigned.apk classes9.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$WORK/patched-unsigned.apk" "$WORK/patched-aligned.apk"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias tvpatch -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=kbone-tv-patch" -noprompt
fi
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --v1-signing-enabled true --v2-signing-enabled true \
  --out "$WORK/KBONE-tv-patched.apk" "$WORK/patched-aligned.apk"
"$BUILD_TOOLS/apksigner" verify "$WORK/KBONE-tv-patched.apk"

echo "Done: $WORK/KBONE-tv-patched.apk"
