import argparse
import hashlib
import json
from pathlib import Path
import shutil
import struct
import subprocess


ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "branding/earthgps-logo-pro.aseprite"
OUTPUT = ROOT / "branding/earthgps-logo.png"
ICON = ROOT / "common/src/main/resources/assets/earthgps/icon.png"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--aseprite", required=True, type=Path)
    args = parser.parse_args()
    source_bytes = SOURCE.read_bytes()
    magic, frames, width, height = struct.unpack_from("<HHHH", source_bytes, 4)
    if magic != 0xA5E0 or frames != 1 or width != height or 512 % width:
        raise ValueError("Expected a single-frame square Aseprite logo that scales exactly to 512 pixels")
    subprocess.run([str(args.aseprite), "--batch", str(SOURCE), "--scale", str(512 // width),
                    "--save-as", str(OUTPUT)], check=True)
    shutil.copyfile(OUTPUT, ICON)
    provenance = {
        "source": SOURCE.relative_to(ROOT).as_posix(),
        "source_sha256": hashlib.sha256(source_bytes).hexdigest(),
        "origin": "Original artwork by the EarthGPS author",
        "logical_size": [width, height],
        "export_size": [512, 512],
        "export_process": "Aseprite CLI integer scaling",
        "exports": [OUTPUT.relative_to(ROOT).as_posix(), ICON.relative_to(ROOT).as_posix()],
        "export_sha256": hashlib.sha256(OUTPUT.read_bytes()).hexdigest(),
    }
    (ROOT / "branding/logo-provenance.json").write_text(
        json.dumps(provenance, indent=2) + "\n", encoding="utf-8", newline="\n")
    print("Exported the final author-supplied logo to branding and shared mod resources")


if __name__ == "__main__":
    main()
