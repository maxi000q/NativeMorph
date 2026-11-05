#!/usr/bin/env bash
set -euo pipefail

PROJ="${1:?project directory}"
OUT="${2:-$(basename "$PROJ")_mobile.apk}"
GODOT="${GODOT_BIN:-godot}"

cd "$PROJ"

if [ ! -f .nativemorph.keystore ]; then
  keytool -genkeypair -v -keystore .nativemorph.keystore \
    -alias nativemorph -keyalg RSA -keysize 4096 -validity 10000 \
    -storepass nativemorph -keypass nativemorph \
    -dname "CN=nativemorph, O=self"
fi

python3 - <<'PY'
import os
preset = "export_presets.cfg"
if not os.path.exists(preset):
    with open(preset, "w") as f:
        f.write('[preset.0]\nname="Android Mobile"\nplatform="Android"\n'
                'runnable=true\n'
                '[preset.0.options]\n'
                'gradle_build/use_gradle_build=false\n'
                'package/unique_name="com.nativemorph.export"\n'
                'graphics/32_bits_float=true\n')
PY

echo "[reexport] headless re-import"
"$GODOT" --headless --import --import-settings-source=false

echo "[reexport] export Android"
"$GODOT" --headless --export-release "Android Mobile" "$OUT" \
  --export-features mobile

echo "[reexport] done: $OUT"
