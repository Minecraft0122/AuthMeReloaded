"""Build the AuthMe cinematic font pack from an administrator-supplied PNG.

No third-party Python libraries are needed. pack_format must match the client.
"""
import argparse
import hashlib
import json
import struct
import zipfile
from pathlib import Path


def read_png(image):
    data = image.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        raise ValueError("Background must be a PNG image")
    width, pixel_height = struct.unpack(">II", data[16:24])
    if width == 0 or pixel_height == 0 or width > 4096 or pixel_height > 4096:
        raise ValueError("PNG dimensions must be between 1 and 4096 pixels")
    return data


def build_pack(image, output, pack_format, height=256, ascent=-16, alternate=None):
    images = [image] + ([alternate] if alternate else [])
    data = [read_png(path) for path in images]
    if pack_format <= 0 or not 1 <= height <= 256 or not -256 <= ascent <= height:
        raise ValueError("Require pack-format > 0, height in 1..256 and ascent in -256..height")
    font = {"providers": [
        {"type": "bitmap", "file": f"authme:ui/background-{index + 1:02}.png",
         "height": height, "ascent": ascent, "chars": [chr(0xe100 + index)]}
        for index in range(len(data))
    ]}
    advances = [int(struct.unpack(">II", png[16:24])[0] * height /
                    struct.unpack(">II", png[16:24])[1] + 0.5) + 1 for png in data]
    font["providers"].append({"type": "space", "advances": {chr(0xe102): -max(advances) / 2}})
    metadata = {"pack": {"pack_format": pack_format, "description": "AuthMe cinematic login background"}}
    with zipfile.ZipFile(output, "x", compression=zipfile.ZIP_DEFLATED) as pack:
        pack.writestr("pack.mcmeta", json.dumps(metadata, ensure_ascii=False))
        pack.writestr("assets/authme/font/cinematic.json", json.dumps(font, ensure_ascii=False))
        for index, png in enumerate(data):
            pack.writestr(f"assets/authme/textures/ui/background-{index + 1:02}.png", png)
    digest = hashlib.sha1(output.read_bytes()).hexdigest()
    output.with_suffix(output.suffix + ".sha1").write_text(digest + "\n", encoding="ascii")
    return digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--pack-format", type=int, required=True)
    parser.add_argument("--height", type=int, default=256)
    parser.add_argument("--ascent", type=int, default=-16)
    parser.add_argument("--alternate", type=Path, help="Second PNG, mapped to U+E101")
    args = parser.parse_args()
    digest = build_pack(args.image, args.output, args.pack_format, args.height, args.ascent, args.alternate)
    print(f"Created {args.output.resolve()}\nSHA-1: {digest}")


if __name__ == "__main__":
    main()
