#!/bin/bash
set -e
cd "$(dirname "$0")"

echo "== 1. Godot 4.7.2 release AAR =="
mkdir -p libs
if [ ! -f libs/godot-lib-4.7.2-release.aar ]; then
  curl -L -o libs/godot-lib-4.7.2-release.aar \
    "https://github.com/godotengine/godot/releases/download/4.7.2-stable/godot-lib.4.7.2.stable.template_release.aar"
fi

echo "== 2. Patch the 4.7.2 runtime =="
python3 tools/patch_godot_lib.py libs/godot-lib-4.7.2-release.aar

echo "== 3. Godot 3.6.2 export templates =="
mkdir -p tools/dl
if [ ! -f tools/dl/godot-3.6.2-templates.tpz ]; then
  curl -L -o tools/dl/godot-3.6.2-templates.tpz \
    "https://github.com/godotengine/godot/releases/download/3.6.2-stable/Godot_v3.6.2-stable_export_templates.tpz"
fi

echo "== 4. Relocate the 3.6.2 android runtime =="
if [ ! -f tools/dl/android_release.apk ]; then
  unzip -o -q tools/dl/godot-3.6.2-templates.tpz templates/android_release.apk -d tools/dl
  mv tools/dl/templates/android_release.apk tools/dl/android_release.apk
  rmdir tools/dl/templates
fi
python3 tools/patch_godot3_so.py tools/dl/android_release.apk \
  app/src/main/jniLibs/arm64-v8a/libgodot3x_droid.so
python3 tools/patch_godot3_so.py tools/dl/android_release.apk \
  app/src/main/jniLibs/armeabi-v7a/libgodot3x_droid.so

echo "Done. Build with:"
echo "  ANDROID_HOME=<sdk> JAVA_HOME=<jdk17+> gradle assembleRelease"
