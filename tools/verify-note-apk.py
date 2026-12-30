"""Compare two arm64 debug APKs without extracting private data or model files."""
from pathlib import Path
import argparse
import struct
from zipfile import ZipFile


def loaded_sections(binary):
    if binary[:6] != b"\x7fELF\x02\x01":
        raise ValueError("Expected little-endian ELF64")
    start, = struct.unpack_from("<Q", binary, 40)
    stride, count, names_index = struct.unpack_from("<HHH", binary, 58)

    def section(i):
        return struct.unpack_from("<IIQQQQ", binary, start + i * stride)

    strings = section(names_index)[4]
    entries = []
    for i in range(count):
        name, kind, flags, addr, offset, size = section(i)
        if flags & 2:  # SHF_ALLOC
            name = binary[strings + name:binary.index(b"\0", strings + name)]
            content = None if kind == 8 else binary[offset:offset + size]  # SHT_NOBITS
            entries.append((name, addr, size, flags, kind, content))
    return entries


def verify(before, after):
    with ZipFile(before) as old, ZipFile(after) as new:
        def files(z):
            return {n for n in z.namelist() if n.startswith(("lib/arm64-v8a/", "assets/ocr/"))}

        if files(old) != files(new):
            raise ValueError("Model or library inventory changed")
        saved = 0
        for name in sorted(files(old)):
            a, b = old.read(name), new.read(name)
            if a == b:
                continue
            if not name.endswith(".so") or loaded_sections(a) != loaded_sections(b):
                raise ValueError(f"Runtime content changed: {name}")
            saved += len(a) - len(b)
        print("Runtime sections and OCR assets match")
        print("Native bytes saved:", saved)
        print("APK bytes saved:", before.stat().st_size - after.stat().st_size)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    args = parser.parse_args()
    verify(args.before, args.after)