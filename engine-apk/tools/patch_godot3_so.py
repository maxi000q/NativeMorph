
import os
import sys
import zipfile

OLD_SLASH = b"org/godotengine/godot"
NEW_SLASH = b"org/nativemorph/god3x"
OLD_PKG = b"org.godotengine.godot"
NEW_PKG = b"org.nativemorph.god3x"
assert len(OLD_SLASH) == len(NEW_SLASH)
assert len(OLD_PKG) == len(NEW_PKG)

def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__ + "\nusage: patch_godot3_so.py <in> <out>")
    src, dst = sys.argv[1], sys.argv[2]

    if src.endswith(".apk"):
        zf = zipfile.ZipFile(src)
        if os.path.dirname(dst).endswith("armeabi-v7a"):
            data = bytearray(zf.read("lib/armeabi-v7a/libgodot_android.so"))
        else:
            data = bytearray(zf.read("lib/arm64-v8a/libgodot_android.so"))
    else:
        data = bytearray(open(src, "rb").read())

    slash = data.count(OLD_SLASH)
    dot = data.count(OLD_PKG)
    if slash == 0:
        raise SystemExit(
            "FATAL: no JNI class references found — not a Godot 3.x android "
            "engine library?")
    data = data.replace(OLD_SLASH, NEW_SLASH)
    data = data.replace(OLD_PKG, NEW_PKG)

    assert OLD_SLASH not in data
    assert OLD_PKG not in data

    os.makedirs(os.path.dirname(dst), exist_ok=True)
    with open(dst, "wb") as fh:
        fh.write(data)
    print(f"relocated 3.6.2 engine: {slash} slash-form + {dot} dot-form "
          f"references -> {dst} ({len(data)} bytes)")

if __name__ == "__main__":
    main()
