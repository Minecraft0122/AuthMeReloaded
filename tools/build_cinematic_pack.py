"""Build the AuthMe cinematic font pack from an administrator-supplied PNG.

No third-party Python libraries are needed. pack_format must match the client.
"""
import argparse
import hashlib
import json
import struct
import zipfile
from pathlib import Path


def build_pack(image, output, pack_format, height=256, ascent=128):
    data = image.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        raise ValueError("Background must be a PNG image")
    width, pixel_height = struct.unpack(">II", data[16:24])
    if width == 0 or pixel_height == 0 or width > 4096 or pixel_height > 4096:
        raise ValueError("PNG dimensions must be between 1 and 4096 pixels")
    if pack_format <= 0 or not 1 <= height <= 256 or not 0 <= ascent <= height:
        raise ValueError("Require pack-format > 0, height in 1..256 and ascent in 0..height")
    font = {"providers": [{"type": "bitmap", "file": "authme:ui/background.png",
                           "height": height, "ascent": ascent, "chars": ["\ue100"]}]}
    metadata = {"pack": {"pack_format": pack_format, "description": "AuthMe cinematic login background"}}
    with zipfile.ZipFile(output, "x", compression=zipfile.ZIP_DEFLATED) as pack:
        pack.writestr("pack.mcmeta", json.dumps(metadata, ensure_ascii=False))
        pack.writestr("assets/authme/font/cinematic.json", json.dumps(font, ensure_ascii=False))
        pack.writestr("assets/authme/textures/ui/background.png", data)
    digest = hashlib.sha1(output.read_bytes()).hexdigest()
    output.with_suffix(output.suffix + ".sha1").write_text(digest + "\n", encoding="ascii")
    return digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--pack-format", type=int, required=True)
    parser.add_argument("--height", type=int, default=256)
    parser.add_argument("--ascent", type=int, default=128)
    args = parser.parse_args()
    digest = build_pack(args.image, args.output, args.pack_format, args.height, args.ascent)
    print(f"Created {args.output.resolve()}\nSHA-1: {digest}")


if __name__ == "__main__":
    main()
