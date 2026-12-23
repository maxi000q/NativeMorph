#!/usr/bin/env python3
"""Per-ABI slimming for NativeMorph split APKs: each split drops the
other architecture's browser payload (kept as .tar.gz), then zipalign
and re-sign happen outside (tools/sign.sh)."""
import sys
import zipfile


def slim(src, dst, drop_prefix):
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(
        dst, "w", zipfile.ZIP_DEFLATED
    ) as zout:
        for info in zin.infolist():
            if info.filename in drop_prefix:
                continue
            data = zin.read(info.filename)
            new_info = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            new_info.compress_type = info.compress_type
            new_info.external_attr = info.external_attr
            new_info.create_system = info.create_system
            if info.flag_bits & 0x800:
                new_info.flag_bits |= 0x800
            zout.writestr(new_info, data, compress_type=info.compress_type)
        print(f"  rewrote {dst} without {list(drop_prefix)}")


def main():
    jobs = [
        ("app/build/outputs/apk/release/app-arm64-v8a-release.apk",
         "app/build/outputs/apk/release/slim-arm64-v8a.apk",
         ("assets/nm-extra-web-v7.webtaz", "assets/nm-extra-web-v7.tar")),
        ("app/build/outputs/apk/release/app-armeabi-v7a-release.apk",
         "app/build/outputs/apk/release/slim-armeabi-v7a.apk",
         ("assets/nm-extra-web-a64.webtaz", "assets/nm-extra-web-a64.tar")),
    ]
    for src, dst, drop in jobs:
        slim(src, dst, drop)
    print("done")


if __name__ == "__main__":
    sys.exit(main())
