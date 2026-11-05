
import os
import struct
import sys
import zipfile

GATE_VA = 0x123bef0
EXPECT_WORD = 0x35090B40
NOP_WORD = 0xD503201F
EXPECT_SIZE = 71114944

SHT_PROGBITS = 1

def elf_text_off(elf):
    if elf[:4] != b"\x7fELF" or elf[4] != 2 or elf[5] != 1:
        raise SystemExit("not an ELF64 little-endian file")
    e_shoff = struct.unpack_from("<Q", elf, 0x28)[0]
    e_shentsize = struct.unpack_from("<H", elf, 0x3A)[0]
    e_shnum = struct.unpack_from("<H", elf, 0x3C)[0]
    e_shstrndx = struct.unpack_from("<H", elf, 0x3E)[0]

    def shdr(i):
        base = e_shoff + i * e_shentsize
        (name, typ, flags, addr, off, size) = struct.unpack_from(
            "<IIQQQQ", elf, base)
        return dict(name=name, typ=typ, addr=addr, off=off, size=size)

    strtab = shdr(e_shstrndx)
    names = elf[strtab["off"]:strtab["off"] + strtab["size"]]

    def zstr(table, off):
        end = table.find(b"\x00", off)
        return table[off:end].decode()

    text = None
    for i in range(e_shnum):
        s = shdr(i)
        if s["typ"] == SHT_PROGBITS and zstr(names, s["name"]) == ".text":
            text = s
            break
    if text is None:
        raise SystemExit("no .text section found")

    return text["off"] + (GATE_VA - text["addr"])

def patch_so(data):
    if len(data) != EXPECT_SIZE:
        raise SystemExit(
            f"unexpected .so size {len(data)} (expected {EXPECT_SIZE}); "
            "this is not the official 4.7.2-stable arm64 template binary")
    off = elf_text_off(data)
    word = struct.unpack_from("<I", data, off)[0]
    if word != EXPECT_WORD:
        raise SystemExit(
            f"instruction at 0x{off:x} is 0x{word:08x}, expected the "
            "analyzed cbnz — engine layout unknown, refusing to patch")
    out = bytearray(data)
    struct.pack_into("<I", out, off, NOP_WORD)
    print(f"  patched arm64 libgodot_android.so: "
          f"0x{word:08x} (cbnz w0, err) -> 0x{NOP_WORD:08x} (nop) @ 0x{off:x}")
    return bytes(out)

def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__ + "\nusage: patch_godot_lib.py <aar>")
    aar = sys.argv[1]
    zin = zipfile.ZipFile(aar, "r")
    entries = {i.filename: zin.read(i.filename) for i in zin.infolist()
               if not i.filename.endswith("/")}
    target = "jni/arm64-v8a/libgodot_android.so"
    if target not in entries:
        raise SystemExit(f"{target} not found inside the AAR")
    print(f"patching {aar} :: {target}")
    entries[target] = patch_so(entries[target])

    tmp = aar + ".tmp"
    with zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
        for name, blob in entries.items():
            zout.writestr(name, blob)
    os.replace(tmp, aar)

    back = zipfile.ZipFile(aar, "r").read(target)
    off = elf_text_off(back)
    got = struct.unpack_from("<I", back, off)[0]
    print(f"  verification: word now 0x{got:08x} "
          f"({'NOP ok' if got == NOP_WORD else 'FAILED'})")
    if got != NOP_WORD:
        raise SystemExit(1)
    print("done — the engine now accepts external --main-pack paths "
          "(same semantics as disable_path_overrides=no)")

if __name__ == "__main__":
    main()
