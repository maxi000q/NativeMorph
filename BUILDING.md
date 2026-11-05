# NativeMorph Engine — source package

Two layers live here:

1. `engine-apk/` — the Android app (Kotlin): PS3-style XMB library UI,
   SAF folder import, on-device import/optimizer via JNI, Godot 4.7.2
   runtime (official AAR) + Godot 3.6.2 runtime (relocated template),
   floating touch-control overlays, per-game profiles, GPU detection and
   adaptive profiles, camera compat injection, FPS limit + on-screen
   FPS/RAM/CPU/GPU readout, in-app music & video player (0.5x–8x speed).
   Run `./get-dependencies.sh` inside it first — it downloads the official
   Godot AAR + 3.6.2 export templates and regenerates the relocated 3.x
   runtime layer (`tools/relocate_godot3.py`).
   Build: `gradle assembleRelease` (needs Android SDK, NDK 29, JDK 17).

2. `native/` — the C++17 core shared by the CLI driver and the APK JNI:
   spec-accurate PCK v1/v2/v3/v4 reader/writer, ECFG (project.binary)
   decoder, mobile profile patcher, camera-compat scanner/injector,
   byte-exact repacker.

`scripts/` holds the verification battery: synthetic pack matrix, the
real-game import battery runner and the gameplay screenshot driver.

3. `Environment packs` — the Windows and Linux columns download their
machine files at first Start from this repo's latest release assets
(`NativeMorphWindowsEnv-vN.zip`, `NativeMorphLinuxEnv-vN.zip` and the
default `Windows7Lite-x86.qcow2` disk). Each pack zip carries a proot
runtime for Android arm64 plus a Debian rootfs tarball; the app unpacks
it into its private storage and boots it with proot. The packs are built
with the scripts in `/home/z/packs` on the build machine (apt download
of arm64 debs + repack), so the repo itself stays binary-free.

Licenses: app code is yours to use freely. Godot is MIT (Copyright Godot
Engine contributors). Material Symbols are Apache-2.0 (Google). The release
keystore ships at engine-apk/keystore/nativemorph.jks, so
`gradle assembleRelease` works out of the box and rebuilds install as
updates of this APK.

NOTE: `engine-apk/app/src/main/jniLibs/arm64-v8a/libgodot3x_droid.so` (the
relocated 3.6.2 runtime) is NOT shipped in this zip — run
`engine-apk/get-dependencies.sh` to regenerate it from the official 3.6.2
export templates.
