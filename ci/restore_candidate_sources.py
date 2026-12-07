#!/usr/bin/env python3
"""Restore large checked-in candidate sources from small verified gzip chunks."""
from pathlib import Path
import base64
import gzip
import hashlib

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    "app/src/main/assets/bitacorner-prototype.html": ("ui", 8, "8d32645058237a102e93c60bd11dc764a9a8e0bbeb3ac26bb4a019e49d00b2f7"),
    "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java": ("main_activity", 2, "a51f034c4b541c2d51ee815edac6507b3edb77763ea6133ab0e7b15c72415ba0"),
}


def restore(target: str, name: str, count: int, expected_sha256: str) -> None:
    parts = [ROOT / "ci/source_chunks" / f"{name}.part{i:02d}" for i in range(count)]
    if any(not part.is_file() for part in parts):
        raise SystemExit(f"Missing source chunk for {name}.")
    encoded = "".join(part.read_text(encoding="ascii").strip() for part in parts)
    try:
        data = gzip.decompress(base64.b64decode(encoded, validate=True))
    except Exception as error:
        raise SystemExit(f"Invalid compressed source for {name}: {type(error).__name__}")
    actual = hashlib.sha256(data).hexdigest()
    if actual != expected_sha256:
        raise SystemExit(f"Source integrity check failed for {name}.")
    output = ROOT / target
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    print(f"PASS: restored and verified {target}")


if __name__ == "__main__":
    for output, (name, count, digest) in SOURCES.items():
        if not digest:
            raise SystemExit("Source digest not configured.")
        restore(output, name, count, digest)
